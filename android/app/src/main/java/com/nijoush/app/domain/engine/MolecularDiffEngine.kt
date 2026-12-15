package com.nijoush.app.domain.engine

import kotlin.math.round

/**
 * Deterministic Indian Brand-to-Salt Decomposition + Molecular Diff Engine (SPEC.md §3.3).
 *
 * 100% parity with `poc/nijoush_diff_engine.py`:
 * - Longitudinal Transition Scope (`HOME` vs `DISCHARGE`) evaluates exact-cover
 *   `BRAND_SWITCH_EQUIVALENCE` (1-to-1, 1-to-N FDC-split, N-to-1 FDC-merge) ->
 *   `MATCHED` -> `DOSE_MODIFIED` -> `OMITTED` -> `NEWLY_ADDED`.
 * - Step-up regimens (e.g., `Telma-AM` -> `Telma-AMH`) are NOT falsely bridged as
 *   `BRAND_SWITCH_EQUIVALENCE`; shared salts emit `MATCHED` and added salts emit `NEWLY_ADDED`.
 * - Active Regimen Scope (`DISCHARGE ∪ VOICE`) evaluates `DUPLICATE_THERAPY`,
 *   `BANNED_FDC_ALERT` (including `DrugCatalogEntry.isBannedFdc` fallback), and Tier-1 rules.
 * - `VOICE`-only medications NEVER trigger `OMITTED`.
 * - `diffFindings` are sorted deterministically (`CRITICAL` -> `MODERATE` -> `INFO`, then `findingId`).
 */
class MolecularDiffEngine(
    private val catalogLookup: DrugCatalogLookup,
    private val safetyRules: Tier1SafetyRuleSet
) {
    private val verifier = ProvenanceFactVerifier(catalogLookup, safetyRules)

    private data class SaltSig(
        val canonicalSalt: String,
        val roundedMg: Double?,
        val unitIfNonMass: String?,
        val displayIfNonMass: String?
    ) : Comparable<SaltSig> {
        override fun compareTo(other: SaltSig): Int {
            val c = canonicalSalt.compareTo(other.canonicalSalt)
            if (c != 0) return c
            val mg1 = roundedMg ?: Double.NEGATIVE_INFINITY
            val mg2 = other.roundedMg ?: Double.NEGATIVE_INFINITY
            val m = mg1.compareTo(mg2)
            if (m != 0) return m
            val u = (unitIfNonMass ?: "").compareTo(other.unitIfNonMass ?: "")
            if (u != 0) return u
            return (displayIfNonMass ?: "").compareTo(other.displayIfNonMass ?: "")
        }
    }

    private data class SaltSlot(
        val item: ResolvedMedItem,
        val index: Int,
        val salt: SaltComponent
    ) {
        val canonicalSalt: String = BrandSaltCanonicalizer.canonicalizeSalt(
            salt.canonicalSalt.ifBlank { salt.saltName }
        )
    }

    private data class ItemSaltRef(
        val item: ResolvedMedItem,
        val captured: CapturedMedItem,
        val salt: SaltComponent
    ) {
        val canonicalSalt: String = BrandSaltCanonicalizer.canonicalizeSalt(
            salt.canonicalSalt.ifBlank { salt.saltName }
        )
    }

    fun reconcile(request: ReconciliationRequest): ReconciliationResult {
        val catalogEntriesByItem = mutableMapOf<String, DrugCatalogEntry>()
        val resolvedItems = request.capturedItems.map { captured ->
            val (resolved, entry) = resolveItem(captured)
            if (entry != null) {
                catalogEntriesByItem[captured.itemId] = entry
            }
            resolved
        }
        val capturedById = request.capturedItems.associateBy { it.itemId }

        val findings = mutableListOf<DiffFinding>()
        var findingSeq = 1
        fun nextId(prefix: String): String = "${prefix}_${findingSeq++.toString().padStart(3, '0')}"

        // 1. Emit UNRESOLVED_BRAND findings (never hallucinate salts)
        for (item in resolvedItems) {
            if (item.resolutionMethod == ResolutionMethod.UNRESOLVED) {
                findings.add(
                    DiffFinding(
                        findingId = nextId("UNRES"),
                        findingType = FindingType.UNRESOLVED_BRAND,
                        severity = Severity.MODERATE,
                        uiColorToken = UiColorToken.MINERAL_AMBER,
                        title = "Unresolved Brand: ${item.brandQuery}",
                        clinicalDetail = "Brand '${item.brandQuery}' (${item.bucket.name}) was not found in the offline drug catalog. No salts were inferred.",
                        involvedItemIds = listOf(item.itemId),
                        involvedSalts = emptyList(),
                        recommendedAction = "Verify strip/prescription label manually or map to generic salt before NABH sign-off.",
                        provenance = item.provenance
                    )
                )
            }
        }

        // 2. Longitudinal Transition Scope (HOME vs DISCHARGE)
        evaluateHomeVsDischarge(resolvedItems, findings, ::nextId)

        // 3. Active Regimen Scope (DISCHARGE ∪ VOICE)
        val activeItems = resolvedItems.filter {
            (it.bucket == Bucket.DISCHARGE || it.bucket == Bucket.VOICE) && it.salts.isNotEmpty()
        }
        val activeSaltRefs = activeItems.flatMap { item ->
            val cap = capturedById.getValue(item.itemId)
            item.salts.map { salt -> ItemSaltRef(item, cap, salt) }
        }

        // 3a. Intra-regimen DUPLICATE_THERAPY
        evaluateDuplicateTherapy(activeItems, findings, ::nextId)

        // 3b. BANNED_FDC_ALERT (checks both banned_fdcs table and DrugCatalogEntry.isBannedFdc)
        evaluateBannedFdcs(activeItems, catalogEntriesByItem, findings, ::nextId)

        // 3c. Tier-1 clinical safety rules
        evaluateSafetyRules(
            rules = safetyRules.rules,
            patientContext = request.patientContext,
            activeSaltRefs = activeSaltRefs,
            findings = findings,
            nextId = ::nextId
        )

        // Deterministic sort: CRITICAL -> MODERATE -> INFO, then findingId
        findings.sortWith(compareBy({ severityRank(it.severity) }, { it.findingId }))

        val criticalCount = findings.count { it.severity == Severity.CRITICAL }
        val moderateCount = findings.count { it.severity == Severity.MODERATE }
        val infoCount = findings.count { it.severity == Severity.INFO }
        val matchedCount = findings.count { it.findingType == FindingType.MATCHED }
        val omittedCount = findings.count { it.findingType == FindingType.OMITTED }
        val newlyAddedCount = findings.count { it.findingType == FindingType.NEWLY_ADDED }
        val brandSwitchCount = findings.count { it.findingType == FindingType.BRAND_SWITCH_EQUIVALENCE }
        val needsNurseCount = resolvedItems.count { it.requiresNurseConfirmation }
        val unresolvedCount = resolvedItems.count { it.resolutionMethod == ResolutionMethod.UNRESOLVED }

        val summary = SummaryCounts(
            critical = criticalCount,
            moderate = moderateCount,
            info = infoCount,
            matched = matchedCount,
            omitted = omittedCount,
            newlyAdded = newlyAddedCount,
            brandSwitchOverlaps = brandSwitchCount,
            needsNurseConfirmation = needsNurseCount,
            unresolvedBrands = unresolvedCount
        )

        val nabhReady = (needsNurseCount == 0) && (unresolvedCount == 0)

        return ReconciliationResult(
            schemaVersion = "1.0.0",
            dbVersion = catalogLookup.getDbVersion(),
            patientContext = request.patientContext,
            resolvedItems = resolvedItems,
            diffFindings = findings,
            summaryCounts = summary,
            nabhReady = nabhReady
        )
    }

    private fun evaluateHomeVsDischarge(
        resolvedItems: List<ResolvedMedItem>,
        findings: MutableList<DiffFinding>,
        nextId: (String) -> String
    ) {
        val homeItems = resolvedItems.filter { it.bucket == Bucket.HOME && it.salts.isNotEmpty() }
        val discItems = resolvedItems.filter { it.bucket == Bucket.DISCHARGE && it.salts.isNotEmpty() }

        val bridgedHomeIds = mutableSetOf<String>()
        val bridgedDiscIds = mutableSetOf<String>()

        // 1a. 1-to-1 Brand Switch Equivalence (exact salt+strength set match across differing brands)
        for (h in homeItems) {
            if (h.itemId in bridgedHomeIds) continue
            val hSigs = h.salts.map { saltSignature(it) }.sorted()
            val hNorm = BrandSaltCanonicalizer.normalizeBrand(h.matchedBrand ?: h.brandQuery)

            for (d in discItems) {
                if (d.itemId in bridgedDiscIds) continue
                val dNorm = BrandSaltCanonicalizer.normalizeBrand(d.matchedBrand ?: d.brandQuery)
                if (hNorm == dNorm) continue
                val dSigs = d.salts.map { saltSignature(it) }.sorted()
                if (hSigs == dSigs) {
                    bridgedHomeIds.add(h.itemId)
                    bridgedDiscIds.add(d.itemId)
                    val homeLabel = h.matchedBrand ?: h.brandQuery
                    val discLabel = d.matchedBrand ?: d.brandQuery
                    val saltDesc = h.salts.joinToString(", ") { "${it.saltName} ${it.displayStrength}" }
                    findings.add(
                        DiffFinding(
                            findingId = nextId("BSW"),
                            findingType = FindingType.BRAND_SWITCH_EQUIVALENCE,
                            severity = Severity.CRITICAL,
                            uiColorToken = UiColorToken.MINERAL_AMBER,
                            title = "Brand switch equivalence: $homeLabel -> $discLabel",
                            clinicalDetail = "Home brand '$homeLabel' and Discharge brand '$discLabel' contain identical active molecules ($saltDesc). Taking both causes silent 2x therapeutic duplication.",
                            involvedItemIds = listOf(h.itemId, d.itemId),
                            involvedSalts = h.salts.map { BrandSaltCanonicalizer.canonicalizeSalt(it.canonicalSalt) }.distinct().sorted(),
                            recommendedAction = "Counsel patient/family to STOP Home '$homeLabel' when starting Discharge '$discLabel'.",
                            provenance = ProvenanceRecord(
                                verified = true,
                                sourceType = SourceType.DETERMINISTIC_DIFF,
                                sourceId = "RULE_BRAND_SWITCH_1TO1",
                                evidenceText = "Exact molecular & strength equivalence ($saltDesc) between $homeLabel and $discLabel."
                            )
                        )
                    )
                    break
                }
            }
        }

        // 1b. 1-to-N FDC-split Brand Switch Equivalence (exact cover required; step-up regimens excluded)
        for (h in homeItems) {
            if (h.itemId in bridgedHomeIds || h.salts.size < 2) continue
            val hNorm = BrandSaltCanonicalizer.normalizeBrand(h.matchedBrand ?: h.brandQuery)
            val hSigs = h.salts.map { saltSignature(it) }.sorted()

            val cands = discItems.filter { d ->
                d.itemId !in bridgedDiscIds &&
                    BrandSaltCanonicalizer.normalizeBrand(d.matchedBrand ?: d.brandQuery) != hNorm &&
                    d.salts.all { s -> saltSignature(s) in hSigs }
            }
            val cover = findExactCover(hSigs, cands)
            if (cover != null && cover.size >= 2) {
                bridgedHomeIds.add(h.itemId)
                cover.forEach { bridgedDiscIds.add(it.itemId) }
                val homeLabel = h.matchedBrand ?: h.brandQuery
                val discNames = cover.joinToString(" + ") { it.matchedBrand ?: it.brandQuery }
                val saltDesc = h.salts.joinToString(", ") { "${it.saltName} ${it.displayStrength}" }
                findings.add(
                    DiffFinding(
                        findingId = nextId("BSW"),
                        findingType = FindingType.BRAND_SWITCH_EQUIVALENCE,
                        severity = Severity.CRITICAL,
                        uiColorToken = UiColorToken.MINERAL_AMBER,
                        title = "FDC split equivalence: $homeLabel -> $discNames",
                        clinicalDetail = "Home FDC '$homeLabel' is molecularly identical to Discharge split regimen '$discNames' ($saltDesc). Continuing Home '$homeLabel' alongside Discharge tablets causes silent 2x therapeutic duplication.",
                        involvedItemIds = listOf(h.itemId) + cover.map { it.itemId },
                        involvedSalts = h.salts.map { BrandSaltCanonicalizer.canonicalizeSalt(it.canonicalSalt) }.distinct().sorted(),
                        recommendedAction = "Instruct patient/nurse to DISCONTINUE Home '$homeLabel' immediately when administering '$discNames'.",
                        provenance = ProvenanceRecord(
                            verified = true,
                            sourceType = SourceType.DETERMINISTIC_DIFF,
                            sourceId = "RULE_BRAND_SWITCH_FDC_SPLIT",
                            evidenceText = "Exact 1-to-${cover.size} salt & strength decomposition ($saltDesc) between $homeLabel and $discNames."
                        )
                    )
                )
            }
        }

        // 1c. N-to-1 FDC-merge Brand Switch Equivalence (e.g. Tazloc-40 + Amlong-5 -> Telma-AM)
        for (d in discItems) {
            if (d.itemId in bridgedDiscIds || d.salts.size < 2) continue
            val dNorm = BrandSaltCanonicalizer.normalizeBrand(d.matchedBrand ?: d.brandQuery)
            val dSigs = d.salts.map { saltSignature(it) }.sorted()

            val cands = homeItems.filter { h ->
                h.itemId !in bridgedHomeIds &&
                    BrandSaltCanonicalizer.normalizeBrand(h.matchedBrand ?: h.brandQuery) != dNorm &&
                    h.salts.all { s -> saltSignature(s) in dSigs }
            }
            val cover = findExactCover(dSigs, cands)
            if (cover != null && cover.size >= 2) {
                bridgedDiscIds.add(d.itemId)
                cover.forEach { bridgedHomeIds.add(it.itemId) }
                val discLabel = d.matchedBrand ?: d.brandQuery
                val homeNames = cover.joinToString(" + ") { it.matchedBrand ?: it.brandQuery }
                val saltDesc = d.salts.joinToString(", ") { "${it.saltName} ${it.displayStrength}" }
                findings.add(
                    DiffFinding(
                        findingId = nextId("BSW"),
                        findingType = FindingType.BRAND_SWITCH_EQUIVALENCE,
                        severity = Severity.CRITICAL,
                        uiColorToken = UiColorToken.MINERAL_AMBER,
                        title = "FDC merge equivalence: $homeNames -> $discLabel",
                        clinicalDetail = "Home single-agent regimen '$homeNames' is consolidated into Discharge FDC '$discLabel' ($saltDesc). Continuing Home tablets causes 2x duplication.",
                        involvedItemIds = cover.map { it.itemId } + d.itemId,
                        involvedSalts = d.salts.map { BrandSaltCanonicalizer.canonicalizeSalt(it.canonicalSalt) }.distinct().sorted(),
                        recommendedAction = "Instruct patient/nurse to DISCONTINUE Home '$homeNames' and take only Discharge '$discLabel'.",
                        provenance = ProvenanceRecord(
                            verified = true,
                            sourceType = SourceType.DETERMINISTIC_DIFF,
                            sourceId = "RULE_BRAND_SWITCH_FDC_MERGE",
                            evidenceText = "Exact ${cover.size}-to-1 salt & strength merge ($saltDesc) into $discLabel."
                        )
                    )
                )
            }
        }

        val homeSlots = homeItems
            .filter { it.itemId !in bridgedHomeIds }
            .flatMap { h -> h.salts.mapIndexed { idx, s -> SaltSlot(h, idx, s) } }
        val discSlots = discItems
            .filter { it.itemId !in bridgedDiscIds }
            .flatMap { d -> d.salts.mapIndexed { idx, s -> SaltSlot(d, idx, s) } }

        val usedHomeSlots = mutableSetOf<Pair<String, Int>>()
        val usedDiscSlots = mutableSetOf<Pair<String, Int>>()

        // 2a. Whole-item MATCHED (same brand/salt+strength set)
        for (h in homeItems) {
            if (h.itemId in bridgedHomeIds) continue
            if ((h.salts.indices).any { (h.itemId to it) in usedHomeSlots }) continue
            val hSigs = h.salts.map { saltSignature(it) }.sorted()
            val hNorm = BrandSaltCanonicalizer.normalizeBrand(h.matchedBrand ?: h.brandQuery)

            val matchD = discItems
                .sortedByDescending { d -> BrandSaltCanonicalizer.normalizeBrand(d.matchedBrand ?: d.brandQuery) == hNorm }
                .firstOrNull { d ->
                    d.itemId !in bridgedDiscIds &&
                        (d.salts.indices).none { (d.itemId to it) in usedDiscSlots } &&
                        d.salts.map { saltSignature(it) }.sorted() == hSigs
                }

            if (matchD != null) {
                h.salts.indices.forEach { usedHomeSlots.add(h.itemId to it) }
                matchD.salts.indices.forEach { usedDiscSlots.add(matchD.itemId to it) }
                val label = h.matchedBrand ?: h.brandQuery
                val dLabel = matchD.matchedBrand ?: matchD.brandQuery
                val saltDesc = h.salts.joinToString(", ") { "${it.saltName} ${it.displayStrength}" }
                findings.add(
                    DiffFinding(
                        findingId = nextId("MAT"),
                        findingType = FindingType.MATCHED,
                        severity = Severity.INFO,
                        uiColorToken = UiColorToken.OPALESCENT_AQUA,
                        title = "Matched chronic therapy: $label",
                        clinicalDetail = "Home '$label' is continued unchanged at Discharge as '$dLabel' ($saltDesc).",
                        involvedItemIds = listOf(h.itemId, matchD.itemId),
                        involvedSalts = h.salts.map { BrandSaltCanonicalizer.canonicalizeSalt(it.canonicalSalt) }.distinct().sorted(),
                        recommendedAction = "Continue as prescribed on discharge summary.",
                        provenance = ProvenanceRecord(
                            verified = true,
                            sourceType = SourceType.DETERMINISTIC_DIFF,
                            sourceId = "RULE_EXACT_MATCH",
                            evidenceText = "Identical brand and salt strengths ($saltDesc)."
                        )
                    )
                )
            }
        }

        // 2b. Remaining salt-level MATCHED (e.g., shared salts in step-up Telma-AM -> Telma-AMH)
        for (hs in homeSlots) {
            if ((hs.item.itemId to hs.index) in usedHomeSlots) continue
            val matchD = discSlots.firstOrNull { ds ->
                (ds.item.itemId to ds.index) !in usedDiscSlots &&
                    BrandSaltCanonicalizer.saltsEquivalent(hs.salt, ds.salt)
            }
            if (matchD != null) {
                usedHomeSlots.add(hs.item.itemId to hs.index)
                usedDiscSlots.add(matchD.item.itemId to matchD.index)
                findings.add(
                    DiffFinding(
                        findingId = nextId("MAT"),
                        findingType = FindingType.MATCHED,
                        severity = Severity.INFO,
                        uiColorToken = UiColorToken.OPALESCENT_AQUA,
                        title = "Matched molecule: ${hs.salt.saltName} (${hs.salt.displayStrength})",
                        clinicalDetail = "${hs.salt.saltName} ${hs.salt.displayStrength} in Home '${hs.item.matchedBrand ?: hs.item.brandQuery}' matches Discharge '${matchD.item.matchedBrand ?: matchD.item.brandQuery}'.",
                        involvedItemIds = listOf(hs.item.itemId, matchD.item.itemId),
                        involvedSalts = listOf(hs.canonicalSalt),
                        recommendedAction = "Continue molecule at reconciled dose.",
                        provenance = ProvenanceRecord(
                            verified = true,
                            sourceType = SourceType.DETERMINISTIC_DIFF,
                            sourceId = "RULE_SALT_MATCH",
                            evidenceText = "Matched ${hs.canonicalSalt} ${hs.salt.displayStrength}."
                        )
                    )
                )
            }
        }

        // 3. DOSE_MODIFIED (same canonical_salt, different strength)
        for (hs in homeSlots) {
            if ((hs.item.itemId to hs.index) in usedHomeSlots) continue
            val matchD = discSlots.firstOrNull { ds ->
                (ds.item.itemId to ds.index) !in usedDiscSlots &&
                    ds.canonicalSalt == hs.canonicalSalt
            }
            if (matchD != null) {
                usedHomeSlots.add(hs.item.itemId to hs.index)
                usedDiscSlots.add(matchD.item.itemId to matchD.index)
                findings.add(
                    DiffFinding(
                        findingId = nextId("MOD"),
                        findingType = FindingType.DOSE_MODIFIED,
                        severity = Severity.MODERATE,
                        uiColorToken = UiColorToken.MINERAL_AMBER,
                        title = "Dose modified: ${hs.salt.saltName} (${hs.salt.displayStrength} -> ${matchD.salt.displayStrength})",
                        clinicalDetail = "Home '${hs.item.matchedBrand ?: hs.item.brandQuery}' (${hs.salt.saltName} ${hs.salt.displayStrength}) changed to Discharge '${matchD.item.matchedBrand ?: matchD.item.brandQuery}' (${matchD.salt.saltName} ${matchD.salt.displayStrength}).",
                        involvedItemIds = listOf(hs.item.itemId, matchD.item.itemId),
                        involvedSalts = listOf(hs.canonicalSalt),
                        recommendedAction = "Confirm intentional dose titration with prescribing doctor and counsel patient.",
                        provenance = ProvenanceRecord(
                            verified = true,
                            sourceType = SourceType.DETERMINISTIC_DIFF,
                            sourceId = "RULE_DOSE_MODIFIED",
                            evidenceText = "${hs.canonicalSalt} strength changed from ${hs.salt.displayStrength} to ${matchD.salt.displayStrength}."
                        )
                    )
                )
            }
        }

        // 4. OMITTED (remaining HOME salts absent from DISCHARGE; VOICE never triggers OMITTED)
        val omittedByItem = linkedMapOf<String, Pair<ResolvedMedItem, MutableList<SaltComponent>>>()
        for (hs in homeSlots) {
            if ((hs.item.itemId to hs.index) in usedHomeSlots) continue
            val pair = omittedByItem.getOrPut(hs.item.itemId) { hs.item to mutableListOf() }
            pair.second.add(hs.salt)
        }
        for ((_, pair) in omittedByItem) {
            val (h, salts) = pair
            val label = h.matchedBrand ?: h.brandQuery
            val saltDesc = salts.joinToString(", ") { "${it.saltName} ${it.displayStrength}" }
            findings.add(
                DiffFinding(
                    findingId = nextId("OMIT"),
                    findingType = FindingType.OMITTED,
                    severity = Severity.MODERATE,
                    uiColorToken = UiColorToken.MINERAL_AMBER,
                    title = "Chronic home medication omitted: $label",
                    clinicalDetail = "Home chronic medication '$label' ($saltDesc) is missing from the Discharge medication list.",
                    involvedItemIds = listOf(h.itemId),
                    involvedSalts = salts.map { BrandSaltCanonicalizer.canonicalizeSalt(it.canonicalSalt) }.distinct().sorted(),
                    recommendedAction = "Verify with resident doctor whether '$label' was intentionally held or unintentionally omitted at discharge.",
                    provenance = ProvenanceRecord(
                        verified = true,
                        sourceType = SourceType.DETERMINISTIC_DIFF,
                        sourceId = "RULE_OMITTED_HOME_MED",
                        evidenceText = "HOME salt(s) [$saltDesc] absent from DISCHARGE bucket."
                    )
                )
            )
        }

        // 5. NEWLY_ADDED (remaining DISCHARGE salts absent from HOME and not bridged)
        val addedByItem = linkedMapOf<String, Pair<ResolvedMedItem, MutableList<SaltComponent>>>()
        for (ds in discSlots) {
            if ((ds.item.itemId to ds.index) in usedDiscSlots) continue
            val pair = addedByItem.getOrPut(ds.item.itemId) { ds.item to mutableListOf() }
            pair.second.add(ds.salt)
        }
        for ((_, pair) in addedByItem) {
            val (d, salts) = pair
            val label = d.matchedBrand ?: d.brandQuery
            val saltDesc = salts.joinToString(", ") { "${it.saltName} ${it.displayStrength}" }
            findings.add(
                DiffFinding(
                    findingId = nextId("NEW"),
                    findingType = FindingType.NEWLY_ADDED,
                    severity = Severity.INFO,
                    uiColorToken = UiColorToken.OPALESCENT_AQUA,
                    title = "Newly added at discharge: $label",
                    clinicalDetail = "Discharge medication '$label' ($saltDesc) is newly initiated (not present in Home chronic regimen).",
                    involvedItemIds = listOf(d.itemId),
                    involvedSalts = salts.map { BrandSaltCanonicalizer.canonicalizeSalt(it.canonicalSalt) }.distinct().sorted(),
                    recommendedAction = "Confirm indication, duration, and check safety/allergy flags below.",
                    provenance = ProvenanceRecord(
                        verified = true,
                        sourceType = SourceType.DETERMINISTIC_DIFF,
                        sourceId = "RULE_NEWLY_ADDED",
                        evidenceText = "DISCHARGE salt(s) [$saltDesc] absent from HOME bucket."
                    )
                )
            )
        }
    }

    private fun findExactCover(
        targetSigs: List<SaltSig>,
        candidates: List<ResolvedMedItem>
    ): List<ResolvedMedItem>? {
        fun backtrack(
            idx: Int,
            remaining: List<SaltSig>,
            chosen: List<ResolvedMedItem>
        ): List<ResolvedMedItem>? {
            if (remaining.isEmpty()) return chosen
            if (idx >= candidates.size) return null

            val cand = candidates[idx]
            val candSigs = cand.salts.map { saltSignature(it) }
            val nextRem = remaining.toMutableList()
            var fits = true
            for (cs in candSigs) {
                val pos = nextRem.indexOf(cs)
                if (pos >= 0) {
                    nextRem.removeAt(pos)
                } else {
                    fits = false
                    break
                }
            }
            if (fits) {
                val found = backtrack(idx + 1, nextRem, chosen + cand)
                if (found != null) return found
            }
            return backtrack(idx + 1, remaining, chosen)
        }
        return backtrack(0, targetSigs, emptyList())
    }

    private fun evaluateDuplicateTherapy(
        activeItems: List<ResolvedMedItem>,
        findings: MutableList<DiffFinding>,
        nextId: (String) -> String
    ) {
        val saltOccurrences = linkedMapOf<String, MutableList<ResolvedMedItem>>()
        for (item in activeItems) {
            val seenInItem = mutableSetOf<String>()
            for (s in item.salts) {
                val canonical = BrandSaltCanonicalizer.canonicalizeSalt(s.canonicalSalt.ifBlank { s.saltName })
                if (seenInItem.add(canonical)) {
                    saltOccurrences.getOrPut(canonical) { mutableListOf() }.add(item)
                }
            }
        }
        for ((saltKey, items) in saltOccurrences.toSortedMap()) {
            if (items.size >= 2) {
                val brands = items.joinToString(", ") { "${it.matchedBrand ?: it.brandQuery} (${it.bucket.name})" }
                findings.add(
                    DiffFinding(
                        findingId = nextId("DUP"),
                        findingType = FindingType.DUPLICATE_THERAPY,
                        severity = Severity.CRITICAL,
                        uiColorToken = UiColorToken.ROSE_CRIMSON,
                        title = "Duplicate active ingredient: ${saltKey.replaceFirstChar { it.uppercase() }}",
                        clinicalDetail = "Active molecule '$saltKey' appears ${items.size} times across active regimen ($brands), risking additive toxicity or overdose.",
                        involvedItemIds = items.map { it.itemId },
                        involvedSalts = listOf(saltKey),
                        recommendedAction = "Eliminate duplicate brand/FDC containing the same active salt.",
                        provenance = ProvenanceRecord(
                            verified = true,
                            sourceType = SourceType.DETERMINISTIC_DIFF,
                            sourceId = "RULE_INTRA_REGIMEN_DUPLICATE",
                            evidenceText = "$saltKey detected in ${items.size} active items: $brands."
                        )
                    )
                )
            }
        }
    }

    private fun evaluateBannedFdcs(
        activeItems: List<ResolvedMedItem>,
        catalogEntriesByItem: Map<String, DrugCatalogEntry>,
        findings: MutableList<DiffFinding>,
        nextId: (String) -> String
    ) {
        for (item in activeItems) {
            val verifiedBan = verifier.verifyBannedFdcClaim(item.salts)
            val catalogEntry = catalogEntriesByItem[item.itemId]
            val flaggedInDrugsTable = catalogEntry?.isBannedFdc == true

            if ((verifiedBan.provenance.verified && verifiedBan.matchedBan != null) || flaggedInDrugsTable) {
                val ban = verifiedBan.matchedBan
                val notif = ban?.gazetteNotification ?: catalogEntry?.banNotificationRef ?: "CDSCO Section 26A"
                val reason = ban?.reason ?: "Prohibited irrational FDC under Section 26A of Drugs and Cosmetics Act 1940"
                val sourceUrl = ban?.sourceUrl ?: "https://cdsco.gov.in/opencms"
                val provenance = if (verifiedBan.provenance.verified) {
                    verifiedBan.provenance
                } else {
                    ProvenanceRecord(
                        verified = true,
                        sourceType = SourceType.CDSCO_BANNED_LIST,
                        sourceId = notif,
                        evidenceText = "CDSCO Gazette $notif: $reason ($sourceUrl)"
                    )
                }
                findings.add(
                    DiffFinding(
                        findingId = nextId("BAN"),
                        findingType = FindingType.BANNED_FDC_ALERT,
                        severity = Severity.CRITICAL,
                        uiColorToken = UiColorToken.ROSE_CRIMSON,
                        title = "CDSCO Section 26A Prohibited FDC: ${item.matchedBrand ?: item.brandQuery}",
                        clinicalDetail = "'${item.matchedBrand ?: item.brandQuery}' (${item.bucket.name}) matches CDSCO prohibited FDC notification $notif: $reason.",
                        involvedItemIds = listOf(item.itemId),
                        involvedSalts = item.salts.map { BrandSaltCanonicalizer.canonicalizeSalt(it.canonicalSalt) }.distinct().sorted(),
                        recommendedAction = "Discontinue prohibited FDC immediately and replace with rational single-agent or approved therapy.",
                        provenance = provenance
                    )
                )
            }
        }
    }

    private fun resolveItem(captured: CapturedMedItem): Pair<ResolvedMedItem, DrugCatalogEntry?> {
        val lookup = catalogLookup.resolveBrand(captured.brandQuery)
        val requiresConfirm = (captured.ocrConfidence < 0.90) && !captured.nurseConfirmed
        val entry = lookup.entry
        return if (entry == null || lookup.method == ResolutionMethod.UNRESOLVED) {
            ResolvedMedItem(
                itemId = captured.itemId,
                bucket = captured.bucket,
                brandQuery = captured.brandQuery,
                matchedBrand = null,
                dbDrugId = null,
                resolutionMethod = ResolutionMethod.UNRESOLVED,
                salts = emptyList(),
                requiresNurseConfirmation = requiresConfirm,
                ocrConfidence = captured.ocrConfidence,
                provenance = ProvenanceRecord(
                    verified = false,
                    sourceType = SourceType.UNVERIFIED_BLOCKED,
                    sourceId = "UNRESOLVED",
                    evidenceText = "Brand '${captured.brandQuery}' not resolved in offline SQLite DB."
                )
            ) to null
        } else {
            ResolvedMedItem(
                itemId = captured.itemId,
                bucket = captured.bucket,
                brandQuery = captured.brandQuery,
                matchedBrand = entry.brandName,
                dbDrugId = entry.id,
                resolutionMethod = lookup.method,
                salts = entry.salts,
                requiresNurseConfirmation = requiresConfirm,
                ocrConfidence = captured.ocrConfidence,
                provenance = ProvenanceRecord(
                    verified = true,
                    sourceType = SourceType.SQLITE_DRUG_DB,
                    sourceId = "drugs:${entry.id}",
                    evidenceText = "${entry.brandName} -> ${entry.saltsDisplay}"
                )
            ) to entry
        }
    }

    private fun evaluateSafetyRules(
        rules: List<Tier1SafetyRule>,
        patientContext: PatientContext,
        activeSaltRefs: List<ItemSaltRef>,
        findings: MutableList<DiffFinding>,
        nextId: (String) -> String
    ) {
        fun matchesTrigger(ref: ItemSaltRef, triggers: List<String>): Boolean {
            if (triggers.isEmpty()) return false
            val atc = ref.salt.atcClass.trim().uppercase()
            val salt = ref.canonicalSalt.lowercase()
            return triggers.any { t ->
                val norm = t.trim()
                norm.equals(atc, ignoreCase = true) ||
                    BrandSaltCanonicalizer.canonicalizeSalt(norm) == salt
            }
        }

        // BUG-03 fix: filter blank/empty strings so "" never triggers false-positive matches
        val normalizedAllergies = patientContext.allergies.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val normalizedConditions = patientContext.conditions.map { it.trim().lowercase() }.filter { it.isNotEmpty() }

        for (rule in rules) {
            val provenance = ProvenanceRecord(
                verified = true,
                sourceType = SourceType.TIER1_RULE,
                sourceId = rule.ruleId,
                evidenceText = "${rule.provenanceSource} (${rule.provenanceUrl})"
            )
            val colorToken = when (rule.severity) {
                Severity.CRITICAL -> UiColorToken.ROSE_CRIMSON
                Severity.MODERATE -> UiColorToken.MINERAL_AMBER
                Severity.INFO -> UiColorToken.OPALESCENT_AQUA
            }

            when (rule.matchType) {
                RuleMatchType.CLASS_PAIR -> {
                    val hitsA = activeSaltRefs.filter { matchesTrigger(it, rule.triggerA) }
                    val hitsB = activeSaltRefs.filter { matchesTrigger(it, rule.triggerB) }
                    if (hitsA.isNotEmpty() && hitsB.isNotEmpty()) {
                        val validPairs = hitsA.any { a ->
                            hitsB.any { b -> a.item.itemId != b.item.itemId || a.canonicalSalt != b.canonicalSalt }
                        }
                        if (validPairs) {
                            val combined = hitsA + hitsB
                            findings.add(
                                DiffFinding(
                                    findingId = nextId("INT"),
                                    findingType = FindingType.SAFETY_INTERACTION,
                                    severity = rule.severity,
                                    uiColorToken = colorToken,
                                    title = "Interaction Alert: ${rule.triggerA.joinToString("/")} + ${rule.triggerB.joinToString("/")}",
                                    clinicalDetail = rule.clinicalRationale,
                                    involvedItemIds = combined.map { it.item.itemId }.distinct(),
                                    involvedSalts = combined.map { it.canonicalSalt }.distinct().sorted(),
                                    recommendedAction = rule.recommendedAction,
                                    provenance = provenance
                                )
                            )
                        }
                    }
                }

                RuleMatchType.ALLERGY_KEYWORD -> {
                    val keyword = rule.allergyKeyword?.trim()?.lowercase().orEmpty()
                    val hasAllergy = keyword.isNotBlank() && normalizedAllergies.any { al ->
                        al.contains(keyword) ||
                            (al.length >= 4 && Regex("\\b${Regex.escape(al)}\\b").containsMatchIn(keyword))
                    }
                    if (hasAllergy) {
                        val hits = activeSaltRefs.filter { matchesTrigger(it, rule.triggerA) }
                        if (hits.isNotEmpty()) {
                            findings.add(
                                DiffFinding(
                                    findingId = nextId("ALG"),
                                    findingType = FindingType.ALLERGY_CONFLICT,
                                    severity = Severity.CRITICAL,
                                    uiColorToken = UiColorToken.ROSE_CRIMSON,
                                    title = "Allergy Conflict (${rule.allergyKeyword}): ${hits.map { it.item.matchedBrand ?: it.item.brandQuery }.distinct().joinToString(", ")}",
                                    clinicalDetail = rule.clinicalRationale,
                                    involvedItemIds = hits.map { it.item.itemId }.distinct(),
                                    involvedSalts = hits.map { it.canonicalSalt }.distinct().sorted(),
                                    recommendedAction = rule.recommendedAction,
                                    provenance = provenance
                                )
                            )
                        }
                    }
                }

                RuleMatchType.MAX_DAILY_DOSE -> {
                    val limitMg = rule.maxDailyMg ?: continue
                    val matchingRefs = activeSaltRefs.filter {
                        matchesTrigger(it, rule.triggerA) && it.salt.strengthMg != null
                    }
                    if (matchingRefs.isNotEmpty()) {
                        val totalDailyMg = matchingRefs.sumOf { ref ->
                            val singleMg = ref.salt.strengthMg ?: 0.0
                            val freq = ref.captured.frequencyPerDay ?: 1.0
                            singleMg * freq
                        }
                        if (totalDailyMg > limitMg) {
                            findings.add(
                                DiffFinding(
                                    findingId = nextId("MAX"),
                                    findingType = FindingType.SAFETY_INTERACTION,
                                    severity = rule.severity,
                                    uiColorToken = colorToken,
                                    title = "Max Daily Dose Exceeded (${totalDailyMg.toInt()} mg > ${limitMg.toInt()} mg)",
                                    clinicalDetail = "${rule.clinicalRationale} Calculated cumulative exposure: ${"%.1f".format(totalDailyMg)} mg/day.",
                                    involvedItemIds = matchingRefs.map { it.item.itemId }.distinct(),
                                    involvedSalts = matchingRefs.map { it.canonicalSalt }.distinct().sorted(),
                                    recommendedAction = rule.recommendedAction,
                                    provenance = provenance
                                )
                            )
                        }
                    }
                }

                RuleMatchType.SAME_CLASS_DUPLICATION -> {
                    for (atcTarget in rule.triggerA) {
                        val occurrences = activeSaltRefs.filter {
                            it.salt.atcClass.equals(atcTarget.trim(), ignoreCase = true)
                        }
                        val distinctSalts = occurrences.map { it.canonicalSalt }.distinct().sorted()
                        if (distinctSalts.size >= 2) {
                            findings.add(
                                DiffFinding(
                                    findingId = nextId("SCD"),
                                    findingType = FindingType.SAME_CLASS_DUPLICATION,
                                    severity = rule.severity,
                                    uiColorToken = colorToken,
                                    title = "Same-Class Duplication ($atcTarget): ${distinctSalts.joinToString(" + ")}",
                                    clinicalDetail = rule.clinicalRationale,
                                    involvedItemIds = occurrences.map { it.item.itemId }.distinct(),
                                    involvedSalts = distinctSalts,
                                    recommendedAction = rule.recommendedAction,
                                    provenance = provenance
                                )
                            )
                        }
                    }
                }

                RuleMatchType.CONDITION_CLASS_PAIR -> {
                    val condKeyword = rule.patientCondition?.trim()?.lowercase().orEmpty()
                    // BUG-03 fix: only check if patient condition contains the rule keyword (not reverse partial match)
                    val conditionMatched = condKeyword.isNotBlank() && normalizedConditions.any { c ->
                        c == condKeyword || Regex("\\b${Regex.escape(condKeyword)}\\b").containsMatchIn(c) || c.contains(condKeyword)
                    }
                    val egfrMatched = rule.egfrThreshold != null &&
                        patientContext.egfrMlMin != null &&
                        patientContext.egfrMlMin < rule.egfrThreshold

                    if (conditionMatched || egfrMatched) {
                        val hits = activeSaltRefs.filter { matchesTrigger(it, rule.triggerA) }
                        if (hits.isNotEmpty()) {
                            findings.add(
                                DiffFinding(
                                    findingId = nextId("COND"),
                                    findingType = FindingType.SAFETY_INTERACTION,
                                    severity = rule.severity,
                                    uiColorToken = colorToken,
                                    title = "Condition Risk (${rule.patientCondition ?: "eGFR"}): ${hits.map { it.salt.saltName }.distinct().joinToString(", ")}",
                                    clinicalDetail = rule.clinicalRationale,
                                    involvedItemIds = hits.map { it.item.itemId }.distinct(),
                                    involvedSalts = hits.map { it.canonicalSalt }.distinct().sorted(),
                                    recommendedAction = rule.recommendedAction,
                                    provenance = provenance
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private fun saltSignature(s: SaltComponent): SaltSig {
        val canonical = BrandSaltCanonicalizer.canonicalizeSalt(s.canonicalSalt.ifBlank { s.saltName })
        return if (s.strengthMg != null) {
            SaltSig(canonical, round(s.strengthMg * 10000.0) / 10000.0, null, null)
        } else {
            SaltSig(
                canonical,
                null,
                s.unit.trim().lowercase(),
                s.displayStrength.trim().lowercase().replace(Regex("\\s+"), " ")
            )
        }
    }

    private fun severityRank(severity: Severity): Int = when (severity) {
        Severity.CRITICAL -> 0
        Severity.MODERATE -> 1
        Severity.INFO -> 2
    }
}
