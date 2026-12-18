package com.nijoush.app.domain.clinical

import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.ProvenanceSource
import com.nijoush.app.domain.model.SafetyRuleRecord
import com.nijoush.app.domain.model.SaltSnapshot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * 100% deterministic 8-Point Clinical Verification Engine backed by nijoush_drugs.db and patients.db.
 * Modeled on NABH Medication Review & STOPP/START v3 criteria with explicit provenance tracking.
 */
class ClinicalVerificationEngine {

    private val json = Json { ignoreUnknownKeys = true }

    fun parseSaltsJson(saltsJson: String): List<SaltSnapshot> = runCatching {
        json.decodeFromString<List<SaltSnapshot>>(saltsJson).map { SaltNormalizer.normalizeSalt(it) }
    }.getOrDefault(emptyList())

    /**
     * Immediately audits all patient home medications on Doctor Mode open so pre-existing hazards
     * (e.g., Combiflam OTC in CKD + Aspirin, CDSCO bans, STOPP geriatric risks, HELD meds)
     * are surfaced right away.
     */
    fun runBaselineIntakeAudit(
        patientDetails: PatientWithDetails?,
        homeBaselineItems: List<MedicationItemEntity>,
        safetyRules: List<SafetyRuleRecord>,
    ): BaselineAuditResult {
        if (homeBaselineItems.isEmpty()) {
            return BaselineAuditResult(emptyList(), emptyList(), emptyList(), null)
        }

        val audited = homeBaselineItems.map { home ->
            val salts = parseSaltsJson(home.saltsJson)
            val peerHomes = homeBaselineItems.filter {
                it.itemId != home.itemId &&
                    it.clinicalStatus != MedicationClinicalStatus.STOPPED &&
                    it.clinicalStatus != MedicationClinicalStatus.HELD
            }
            val alerts = mutableListOf<ClinicalAlert>()

            // Check 1: Allergy on home item
            alerts += evaluateAllergyAlerts(salts, patientDetails)
            // Check 5: Organ (CKD, Hepatic, Pregnancy) on home item
            alerts += evaluateOrganRules(home.brandName, salts, patientDetails, safetyRules)
            // Check 4: DDI with peer home meds (only if this item is not already stopped)
            if (home.clinicalStatus != MedicationClinicalStatus.STOPPED) {
                alerts += evaluateDdiRules(
                    brandName = home.brandName,
                    salts = salts,
                    otherDrafts = emptyList(),
                    activeHomeMeds = peerHomes,
                    safetyRules = safetyRules,
                )
            }
            // Check 7: STOPP Geriatric Screening (age >= 65)
            alerts += evaluateStoppGeriatric(
                brandName = home.brandName,
                salts = salts,
                patientDetails = patientDetails,
                peerSaltsList = peerHomes.map { it.brandName to parseSaltsJson(it.saltsJson) },
            )
            // Check 8: Timing guidance mismatch (only if explicitly mismatched)
            evaluateTimingAlert(salts, home.timingInstruction)?.let { alerts += it }

            val distinctAlerts = alerts.distinctBy { "${it.conflictType}:${it.ruleOrSourceId}:${it.title}" }
            val defaultDecision = when {
                home.clinicalStatus == MedicationClinicalStatus.STOPPED -> HomeMedDecision.STOP
                home.clinicalStatus == MedicationClinicalStatus.HELD -> HomeMedDecision.HOLD
                else -> HomeMedDecision.UNDECIDED
            }
            HomeMedReviewItem(
                homeItem = home,
                salts = salts,
                alerts = distinctAlerts,
                isOmittedFromDraft = false,
                isAutoStoppedBySwap = false,
                decision = defaultDecision,
            )
        }

        val criticals = audited.filter { it.hasCriticalHazard }
        val held = audited.filter { it.homeItem.clinicalStatus == MedicationClinicalStatus.HELD }

        val banner = when {
            criticals.isNotEmpty() -> {
                val names = criticals.joinToString(", ") { it.homeItem.brandName }
                "${criticals.size} pre-existing home medication hazard(s): $names"
            }
            held.isNotEmpty() -> "${held.size} home medication(s) currently on HOLD require review"
            else -> null
        }
        return BaselineAuditResult(audited, criticals, held, banner)
    }

    fun evaluateOrderItem(
        item: DoctorOrderItem,
        allDraftItems: List<DoctorOrderItem>,
        homeBaselineItems: List<MedicationItemEntity>,
        patientDetails: PatientWithDetails?,
        safetyRules: List<SafetyRuleRecord>,
        stoppedHomeItemIds: Set<String> = emptySet(),
    ): DoctorOrderItem {
        // Check 2: Salt Normalization & Unit Math (mcg -> mg with leading zeros)
        val normSalts = item.salts.map { SaltNormalizer.normalizeSalt(it) }
        val alerts = mutableListOf<ClinicalAlert>()
        val matchedHomeSwapIds = mutableListOf<String>()

        // Check 1: Allergy & Cross-Reactivity
        alerts += evaluateAllergyAlerts(normSalts, patientDetails)

        // Check 6 (Part A): CDSCO Section 26A Banned FDC
        if (item.isCdscoBanned) {
            alerts += ClinicalAlert(
                alertId = "BAN_${UUID.randomUUID().toString().take(8)}",
                conflictType = ConflictType.CDSCO_BANNED,
                severity = "CRITICAL",
                provenanceSource = ProvenanceSource.CDSCO_BANNED_LIST,
                ruleOrSourceId = item.banNotificationRef ?: "CDSCO_26A",
                title = "CDSCO Section 26A Banned FDC",
                clinicalSummary = "${item.brandName} is prohibited under CDSCO Gazette ${item.banNotificationRef ?: "Section 26A"}.",
                recommendedAction = "Do not prescribe; remove immediately.",
            )
        }

        // Check 5: Organ & Patient Safety (CKD eGFR, Liver Disease, Pregnancy Teratogens)
        alerts += evaluateOrganRules(
            brandName = item.brandName,
            salts = normSalts,
            patientDetails = patientDetails,
            safetyRules = safetyRules,
        )

        // Check 3: Duplication, Brand Swaps & FDC Splits (run before DDI so auto-stopped home swaps don't self-conflict)
        val otherDrafts = allDraftItems.filter { it.localId != item.localId }
        val sameDraftDup = otherDrafts.firstOrNull {
            !it.brandName.equals(item.brandName, ignoreCase = true) &&
                SaltNormalizer.sameSaltSet(it.salts, normSalts)
        }
        if (sameDraftDup != null) {
            alerts += ClinicalAlert(
                alertId = "DUP_${UUID.randomUUID().toString().take(8)}",
                conflictType = ConflictType.BRAND_SWAP,
                severity = "CRITICAL",
                provenanceSource = ProvenanceSource.DETERMINISTIC_DIFF,
                ruleOrSourceId = "RULE_DRAFT_DUPLICATE",
                title = "Duplicate therapy in draft",
                clinicalSummary = "${item.brandName} has the same active salts as ${sameDraftDup.brandName} in this order.",
                recommendedAction = "Keep only one brand to prevent 2x dosing.",
            )
        }

        val itemSaltSet = normSalts.map { it.canonicalSalt }.toSet()
        for (home in homeBaselineItems) {
            val homeSalts = parseSaltsJson(home.saltsJson)
            val homeSaltSet = homeSalts.map { it.canonicalSalt }.toSet()
            if (homeSaltSet.isEmpty()) continue
            if (home.brandName.equals(item.brandName, ignoreCase = true)) continue

            when {
                // 1-to-1 Brand Swap (e.g., Pantocid-D vs Home Pan-D)
                homeSaltSet == itemSaltSet -> {
                    matchedHomeSwapIds += home.itemId
                    val strengthDiff = !normSalts.all { ns ->
                        val hs = homeSalts.firstOrNull { it.canonicalSalt == ns.canonicalSalt }
                        hs != null && SaltNormalizer.strengthMatches(ns, hs)
                    }
                    val note = if (strengthDiff) {
                        "Matches Home ${home.brandName} (${homeSalts.joinToString(" + ") { it.displayStrength }}) with different strength."
                    } else {
                        "Replaces Home ${home.brandName}. Auto-stop old strip to prevent 2x dosing."
                    }
                    alerts += ClinicalAlert(
                        alertId = "SWP_${UUID.randomUUID().toString().take(8)}",
                        conflictType = ConflictType.BRAND_SWAP,
                        severity = "MODERATE",
                        provenanceSource = ProvenanceSource.DETERMINISTIC_DIFF,
                        ruleOrSourceId = "RULE_BRAND_SWITCH_1TO1",
                        title = "Replaces Home ${home.brandName}",
                        clinicalSummary = note,
                        recommendedAction = "Auto-stop Home ${home.brandName}.",
                        matchedHomeItemId = home.itemId,
                        matchedHomeBrand = home.brandName,
                    )
                }

                // 1-to-2 FDC Split (e.g., Home Telma-AM -> Draft Tazloc-40 + Amlong-5)
                homeSaltSet.size > itemSaltSet.size && homeSaltSet.containsAll(itemSaltSet) -> {
                    matchedHomeSwapIds += home.itemId
                    val allDraftSalts = (otherDrafts.flatMap { it.salts } + normSalts)
                        .map { SaltNormalizer.canonicalizeSaltName(it.canonicalSalt) }
                        .toSet()
                    val fullSplitCovered = allDraftSalts.containsAll(homeSaltSet)
                    alerts += ClinicalAlert(
                        alertId = "SPL_${UUID.randomUUID().toString().take(8)}",
                        conflictType = ConflictType.FDC_SPLIT,
                        severity = "MODERATE",
                        provenanceSource = ProvenanceSource.DETERMINISTIC_DIFF,
                        ruleOrSourceId = "RULE_BRAND_SWITCH_FDC_SPLIT",
                        title = if (fullSplitCovered) "1-to-2 Split of Home ${home.brandName}" else "Partial Overlap with Home ${home.brandName}",
                        clinicalSummary = "Replaces Home ${home.brandName} (${homeSalts.joinToString(" + ") { it.saltName }}). Prevents 2x dosing.",
                        recommendedAction = "Auto-stop Home ${home.brandName}.",
                        matchedHomeItemId = home.itemId,
                        matchedHomeBrand = home.brandName,
                        isPartialSplit = !fullSplitCovered,
                    )
                }

                // 2-to-1 FDC Merge
                itemSaltSet.size > homeSaltSet.size && itemSaltSet.containsAll(homeSaltSet) -> {
                    matchedHomeSwapIds += home.itemId
                    alerts += ClinicalAlert(
                        alertId = "MRG_${UUID.randomUUID().toString().take(8)}",
                        conflictType = ConflictType.FDC_SPLIT,
                        severity = "MODERATE",
                        provenanceSource = ProvenanceSource.DETERMINISTIC_DIFF,
                        ruleOrSourceId = "RULE_BRAND_SWITCH_FDC_MERGE",
                        title = "Combines Home ${home.brandName}",
                        clinicalSummary = "${item.brandName} already contains ${home.brandName}'s active salt.",
                        recommendedAction = "Auto-stop Home ${home.brandName}.",
                        matchedHomeItemId = home.itemId,
                        matchedHomeBrand = home.brandName,
                    )
                }
            }
        }

        // Check 4: Tier-1 Drug-Drug Interactions & Therapeutic Class Duplication
        val effectiveStoppedHomeIds = if (item.autoStopHomeSwap) {
            stoppedHomeItemIds + matchedHomeSwapIds
        } else {
            stoppedHomeItemIds
        }
        val activeHomeMeds = homeBaselineItems.filter {
            it.itemId !in effectiveStoppedHomeIds && (
                it.clinicalStatus == MedicationClinicalStatus.ACTIVE ||
                    it.clinicalStatus == MedicationClinicalStatus.NEW ||
                    it.clinicalStatus == MedicationClinicalStatus.MODIFIED
                )
        }
        alerts += evaluateDdiRules(
            brandName = item.brandName,
            salts = normSalts,
            otherDrafts = otherDrafts,
            activeHomeMeds = activeHomeMeds,
            safetyRules = safetyRules,
        )

        // Check 6 (Part B): NABH Order Completeness
        if (item.frequencyCode.isBlank() || item.doseText.isBlank()) {
            alerts += ClinicalAlert(
                alertId = "INC_${UUID.randomUUID().toString().take(8)}",
                conflictType = ConflictType.INCOMPLETE_ORDER,
                severity = "MODERATE",
                provenanceSource = ProvenanceSource.DETERMINISTIC_DIFF,
                ruleOrSourceId = "NABH_ORDER_COMPLETENESS",
                title = "Incomplete Schedule",
                clinicalSummary = "${item.brandName} is missing frequency or dose specification.",
                recommendedAction = "Tap schedule pill to set frequency.",
            )
        }

        // Check 7: STOPP Geriatric Screening (Age >= 65)
        val peerPairs = buildList {
            otherDrafts.forEach { add(it.brandName to it.salts) }
            activeHomeMeds.forEach { add(it.brandName to parseSaltsJson(it.saltsJson)) }
        }
        alerts += evaluateStoppGeriatric(item.brandName, normSalts, patientDetails, peerPairs)

        // Check 8: Drug-Food & Timing Guidance
        val recommendedTiming = SaltNormalizer.recommendedTimingForSalts(normSalts)
        val resolvedTiming = item.timingInstruction ?: recommendedTiming
        evaluateTimingAlert(normSalts, item.timingInstruction)?.let { alerts += it }

        val dedupedAlerts = alerts.distinctBy { "${it.conflictType}:${it.ruleOrSourceId}:${it.matchedHomeItemId ?: it.title}" }
        val status = when {
            dedupedAlerts.any { it.severity == "CRITICAL" } -> OrderSafetyStatus.NOT_OK
            dedupedAlerts.any { it.conflictType == ConflictType.BRAND_SWAP || it.conflictType == ConflictType.FDC_SPLIT } -> OrderSafetyStatus.SWAP_WARNING
            dedupedAlerts.isNotEmpty() -> OrderSafetyStatus.CAUTION
            else -> OrderSafetyStatus.OK
        }

        return item.copy(
            salts = normSalts,
            timingInstruction = resolvedTiming,
            recommendedTiming = recommendedTiming,
            safetyStatus = status,
            alerts = dedupedAlerts,
            matchedHomeSwapIds = matchedHomeSwapIds.distinct(),
        )
    }

    fun computeReconciliationSummary(
        draftItems: List<DoctorOrderItem>,
        homeBaselineItems: List<MedicationItemEntity>,
        patientDetails: PatientWithDetails?,
        safetyRules: List<SafetyRuleRecord>,
        homeDecisions: Map<String, HomeMedDecision>,
    ): ReconciliationSummary {
        val stoppedHomeIds = homeDecisions
            .filterValues { it == HomeMedDecision.STOP || it == HomeMedDecision.HOLD }
            .keys

        val evaluatedDraft = draftItems.map {
            evaluateOrderItem(it, draftItems, homeBaselineItems, patientDetails, safetyRules, stoppedHomeIds)
        }

        val unresolvedCritical = evaluatedDraft.filter { item ->
            item.safetyStatus == OrderSafetyStatus.NOT_OK && item.overrideReason.isNullOrBlank()
        }

        val autoStoppedMap = mutableMapOf<String, MutableList<String>>()
        for (draft in evaluatedDraft) {
            if (draft.autoStopHomeSwap) {
                for (homeId in draft.matchedHomeSwapIds) {
                    autoStoppedMap.getOrPut(homeId) { mutableListOf() }.add(draft.brandName)
                }
            }
        }

        val draftSaltSet = evaluatedDraft
            .flatMap { it.salts }
            .map { SaltNormalizer.canonicalizeSaltName(it.canonicalSalt) }
            .toSet()

        val homeReviews = homeBaselineItems.map { home ->
            val homeSalts = parseSaltsJson(home.saltsJson)
            val homeSaltNames = homeSalts.map { it.canonicalSalt }.toSet()
            val swappedByList = autoStoppedMap[home.itemId]
            val isAutoStopped = !swappedByList.isNullOrEmpty()

            val peerActiveHomes = homeBaselineItems.filter {
                it.itemId != home.itemId &&
                    it.itemId !in stoppedHomeIds &&
                    !autoStoppedMap.containsKey(it.itemId) &&
                    it.clinicalStatus != MedicationClinicalStatus.STOPPED
            }
            val homeOrganAlerts = evaluateOrganRules(home.brandName, homeSalts, patientDetails, safetyRules)
            val homeDdiAlerts = evaluateDdiRules(
                brandName = home.brandName,
                salts = homeSalts,
                otherDrafts = evaluatedDraft,
                activeHomeMeds = peerActiveHomes,
                safetyRules = safetyRules,
            )
            val homeStoppAlerts = evaluateStoppGeriatric(
                brandName = home.brandName,
                salts = homeSalts,
                patientDetails = patientDetails,
                peerSaltsList = evaluatedDraft.map { it.brandName to it.salts } +
                    peerActiveHomes.map { it.brandName to parseSaltsJson(it.saltsJson) },
            )
            val allHomeAlerts = (homeOrganAlerts + homeDdiAlerts + homeStoppAlerts)
                .distinctBy { "${it.conflictType}:${it.ruleOrSourceId}" }

            val isSameInDraft = evaluatedDraft.any {
                it.brandName.equals(home.brandName, ignoreCase = true) ||
                    SaltNormalizer.sameSaltSet(it.salts, homeSalts)
            }
            val isCoveredByDraftSalts = homeSaltNames.isNotEmpty() && draftSaltSet.containsAll(homeSaltNames)
            val isOmitted = !isAutoStopped && !isSameInDraft && !isCoveredByDraftSalts

            val explicitDecision = homeDecisions[home.itemId] ?: when {
                isAutoStopped -> HomeMedDecision.STOP
                isSameInDraft -> HomeMedDecision.CONTINUE
                else -> HomeMedDecision.UNDECIDED
            }

            HomeMedReviewItem(
                homeItem = home,
                salts = homeSalts,
                alerts = allHomeAlerts,
                isOmittedFromDraft = isOmitted,
                isAutoStoppedBySwap = isAutoStopped,
                swappedByBrand = swappedByList?.joinToString(" + "),
                decision = explicitDecision,
            )
        }

        val pendingHomeDecisions = homeReviews.count {
            it.requiresClinicianDecision && it.decision == HomeMedDecision.UNDECIDED
        }

        val confirmedSwaps = homeReviews
            .filter { it.isAutoStoppedBySwap && it.swappedByBrand != null }
            .map { it.homeItem.brandName to it.swappedByBrand!! }

        val activeHomeConflicts = homeReviews.filter { hr ->
            hr.decision != HomeMedDecision.STOP &&
                !hr.isAutoStoppedBySwap &&
                hr.alerts.any { it.severity == "CRITICAL" }
        }

        val blockingReason = when {
            evaluatedDraft.isEmpty() -> "Add at least one medicine to the order"
            unresolvedCritical.isNotEmpty() -> "Resolve ${unresolvedCritical.size} critical hazard(s) before approving"
            activeHomeConflicts.isNotEmpty() -> "Stop hazardous home med: ${activeHomeConflicts.first().homeItem.brandName}"
            pendingHomeDecisions > 0 -> "Decide on $pendingHomeDecisions omitted/held home medicine(s)"
            else -> null
        }

        val eightPoints = buildEightPointChecks(evaluatedDraft, homeReviews, unresolvedCritical, pendingHomeDecisions, activeHomeConflicts)

        return ReconciliationSummary(
            evaluatedDraftItems = evaluatedDraft,
            unresolvedCriticalItems = unresolvedCritical,
            homeMedReviews = homeReviews,
            confirmedSwaps = confirmedSwaps,
            eightPointChecks = eightPoints,
            canApproveOrder = blockingReason == null,
            blockingReason = blockingReason,
        )
    }

    private fun buildEightPointChecks(
        draft: List<DoctorOrderItem>,
        homeReviews: List<HomeMedReviewItem>,
        unresolvedCritical: List<DoctorOrderItem>,
        pendingHomeDecisions: Int,
        activeHomeConflicts: List<HomeMedReviewItem>,
    ): List<EightPointCheckResult> {
        val allAlerts = draft.flatMap { it.alerts }
        val c1 = draft.none { d -> d.alerts.any { it.conflictType == ConflictType.ALLERGY_CONFLICT } && d.overrideReason.isNullOrBlank() }
        val c2 = draft.none { it.salts.any { s -> s.unit?.equals("mcg", ignoreCase = true) == true && (s.mgEquivalent == null || s.mgEquivalent >= 1.0) } }
        val c3 = draft.none { d -> d.alerts.any { (it.conflictType == ConflictType.BRAND_SWAP || it.conflictType == ConflictType.FDC_SPLIT) && !d.autoStopHomeSwap && d.overrideReason.isNullOrBlank() } }
        val c4 = unresolvedCritical.none { d -> d.alerts.any { it.conflictType == ConflictType.DDI || it.conflictType == ConflictType.THERAPEUTIC_DUPLICATION } } &&
            activeHomeConflicts.none { h -> h.alerts.any { it.conflictType == ConflictType.DDI } }
        val c5 = unresolvedCritical.none { d ->
            d.alerts.any { it.conflictType == ConflictType.CKD_RISK || it.conflictType == ConflictType.HEPATIC_RISK || it.conflictType == ConflictType.TERATOGEN_RISK }
        } && activeHomeConflicts.none { h -> h.alerts.any { it.conflictType == ConflictType.CKD_RISK || it.conflictType == ConflictType.HEPATIC_RISK || it.conflictType == ConflictType.TERATOGEN_RISK } }
        val c6 = draft.isNotEmpty() &&
            draft.none { it.isCdscoBanned } &&
            draft.none { d -> d.alerts.any { it.conflictType == ConflictType.INCOMPLETE_ORDER } }
        val c7 = pendingHomeDecisions == 0 &&
            unresolvedCritical.none { d -> d.alerts.any { it.conflictType == ConflictType.STOPP_GERIATRIC } } &&
            activeHomeConflicts.none { h -> h.alerts.any { it.conflictType == ConflictType.STOPP_GERIATRIC } }
        val c8 = allAlerts.none { it.conflictType == ConflictType.TIMING_GUIDANCE }

        return listOf(
            EightPointCheckResult(1, "Allergy & Class Cross-Reactivity", c1, if (c1) "Clear" else "Conflict present", ProvenanceSource.SQLITE_DRUG_DB),
            EightPointCheckResult(2, "Salt & mcg-to-mg Unit Math", c2, if (c2) "Normalized" else "Check mcg units", ProvenanceSource.SQLITE_DRUG_DB),
            EightPointCheckResult(3, "Duplicates, Swaps & FDC Splits", c3, if (c3) "Reconciled" else "Unlinked overlap", ProvenanceSource.DETERMINISTIC_DIFF),
            EightPointCheckResult(4, "Tier-1 Drug Interactions", c4, if (c4) "Clear" else "Interaction flagged", ProvenanceSource.TIER1_RULE),
            EightPointCheckResult(5, "Organ & Pregnancy Safety", c5, if (c5) "Clear" else "Organ/teratogen risk", ProvenanceSource.TIER1_RULE),
            EightPointCheckResult(6, "NABH Completeness & CDSCO Bans", c6, if (c6) "Complete" else "Banned or incomplete", ProvenanceSource.CDSCO_BANNED_LIST),
            EightPointCheckResult(7, "STOPP/START v3 Geriatric", c7, if (c7) "Reviewed" else "Omission or STOPP alert", ProvenanceSource.STOPP_START_V3),
            EightPointCheckResult(8, "Drug-Food & Timing Guidance", c8, if (c8) "Verified" else "Timing mismatch", ProvenanceSource.SQLITE_DRUG_DB),
        )
    }

    private fun evaluateAllergyAlerts(
        salts: List<SaltSnapshot>,
        patientDetails: PatientWithDetails?,
    ): List<ClinicalAlert> {
        if (patientDetails == null) return emptyList()
        val alerts = mutableListOf<ClinicalAlert>()
        for (allergy in patientDetails.allergies) {
            val keyword = allergy.substanceOrClass.trim().lowercase()
            val mappedClassSalts = SaltNormalizer.allergyClassMap[keyword].orEmpty()
            val hitSalt = salts.firstOrNull { s ->
                val c = s.canonicalSalt
                c == keyword ||
                    c.contains(keyword) ||
                    keyword.contains(c) ||
                    c in mappedClassSalts ||
                    (keyword == "penicillin" && s.atcClass == "PENICILLIN") ||
                    (keyword.startsWith("sulfa") && s.atcClass == "SULFONAMIDE") ||
                    (keyword.startsWith("cephalosporin") && s.atcClass == "CEPHALOSPORIN") ||
                    (keyword.startsWith("nsaid") && s.atcClass == "NSAID")
            }
            if (hitSalt != null) {
                alerts += ClinicalAlert(
                    alertId = "ALL_${UUID.randomUUID().toString().take(8)}",
                    conflictType = ConflictType.ALLERGY_CONFLICT,
                    severity = "CRITICAL",
                    provenanceSource = ProvenanceSource.SQLITE_DRUG_DB,
                    ruleOrSourceId = "ALLERGY_${keyword.uppercase()}",
                    title = "${allergy.substanceOrClass} Allergy Conflict",
                    clinicalSummary = "Contains ${hitSalt.saltName}, conflicting with documented ${allergy.substanceOrClass} allergy.",
                    recommendedAction = "Remove or swap to a non-cross-reactive alternative.",
                )
            }
        }
        return alerts
    }

    private fun evaluateOrganRules(
        brandName: String,
        salts: List<SaltSnapshot>,
        patientDetails: PatientWithDetails?,
        safetyRules: List<SafetyRuleRecord>,
    ): List<ClinicalAlert> {
        if (patientDetails == null) return emptyList()
        val p = patientDetails.patient
        val classes = SaltNormalizer.effectiveClasses(salts)
        val saltNames = salts.map { it.canonicalSalt }.toSet()
        val alerts = mutableListOf<ClinicalAlert>()

        for (rule in safetyRules) {
            val trig = runCatching { json.parseToJsonElement(rule.triggerJson).jsonObject }.getOrNull() ?: continue
            val matchType = trig["match_type"]?.jsonPrimitive?.content ?: continue
            if (matchType != "CONDITION_CLASS_PAIR" && matchType != "CONDITION_SALT_PAIR") continue

            val cond = trig["patient_condition"]?.jsonPrimitive?.content?.lowercase()
            val egfrThreshold = trig["egfr_threshold"]?.jsonPrimitive?.doubleOrNull
            val trigA = trig["trigger_a"]?.jsonArray?.map { it.jsonPrimitive.content.lowercase() }.orEmpty()

            val saltHit = trigA.any { t -> t in saltNames || t.uppercase() in classes }
            if (!saltHit) continue

            val patientMatchesCondition = when (cond) {
                "ckd", "ckd_stage_4" -> (p.egfrValue != null && (egfrThreshold == null || p.egfrValue < egfrThreshold)) ||
                    (cond == "ckd" && patientDetails.conditions.any { it.conditionCodeOrName.contains("ckd", ignoreCase = true) })
                "liver_disease", "hepatic" -> p.hasLiverDisease
                "pregnant", "pregnancy" -> p.isPregnant
                else -> cond != null && patientDetails.conditions.any {
                    it.conditionCodeOrName.contains(cond, ignoreCase = true)
                }
            }
            if (patientMatchesCondition) {
                val cType = when (cond) {
                    "liver_disease", "hepatic" -> ConflictType.HEPATIC_RISK
                    "pregnant", "pregnancy" -> ConflictType.TERATOGEN_RISK
                    else -> ConflictType.CKD_RISK
                }
                alerts += ClinicalAlert(
                    alertId = "ORG_${rule.ruleId}_${UUID.randomUUID().toString().take(6)}",
                    conflictType = cType,
                    severity = rule.severity,
                    provenanceSource = ProvenanceSource.TIER1_RULE,
                    ruleOrSourceId = rule.ruleId,
                    title = if (cond?.startsWith("ckd") == true) "CKD Risk (${p.egfrValue?.let { "eGFR ${it.toInt()}" } ?: "Renal"})" else rule.title,
                    clinicalSummary = "$brandName: ${rule.clinicalRationale}",
                    recommendedAction = rule.recommendedAction,
                )
            }
        }

        // Built-in deterministic CKD guards
        if (alerts.none { it.conflictType == ConflictType.CKD_RISK } && p.egfrValue != null) {
            if (p.egfrValue < 60.0 && "NSAID" in classes) {
                alerts += ClinicalAlert(
                    alertId = "ORG_CKD_NSAID",
                    conflictType = ConflictType.CKD_RISK,
                    severity = "CRITICAL",
                    provenanceSource = ProvenanceSource.TIER1_RULE,
                    ruleOrSourceId = "TIER1_CKD_NSAID_NEPHROTOXICITY",
                    title = "CKD Risk (eGFR ${p.egfrValue.toInt()})",
                    clinicalSummary = "Avoid: CKD eGFR ${p.egfrValue.toInt()} acute kidney injury risk ($brandName contains NSAID).",
                    recommendedAction = "Stop systemic NSAID.",
                )
            }
            if (p.egfrValue < 30.0 && "metformin" in saltNames) {
                alerts += ClinicalAlert(
                    alertId = "ORG_CKD_METFORMIN",
                    conflictType = ConflictType.CKD_RISK,
                    severity = "CRITICAL",
                    provenanceSource = ProvenanceSource.TIER1_RULE,
                    ruleOrSourceId = "TIER1_CKD_STAGE4_METFORMIN_LACTIC_ACIDOSIS",
                    title = "Severe CKD Contraindication (eGFR ${p.egfrValue.toInt()})",
                    clinicalSummary = "Metformin contraindicated at eGFR ${p.egfrValue.toInt()} mL/min (lactic acidosis risk).",
                    recommendedAction = "Hold Metformin and switch to renal-safe diabetes therapy.",
                )
            }
        }

        // Built-in Hepatic guard
        if (p.hasLiverDisease && alerts.none { it.conflictType == ConflictType.HEPATIC_RISK }) {
            val hit = saltNames.firstOrNull { it in SaltNormalizer.hepaticCautionSalts }
            if (hit != null) {
                val isCritical = hit in setOf("nimesulide", "methotrexate", "valproate")
                alerts += ClinicalAlert(
                    alertId = "HEP_${hit.uppercase()}",
                    conflictType = ConflictType.HEPATIC_RISK,
                    severity = if (isCritical) "CRITICAL" else "MODERATE",
                    provenanceSource = ProvenanceSource.TIER1_RULE,
                    ruleOrSourceId = "TIER1_HEPATIC_CAUTION",
                    title = "Hepatic Impairment Precaution",
                    clinicalSummary = "$brandName ($hit) requires dose cap or avoidance in active liver disease.",
                    recommendedAction = if (isCritical) "Avoid in liver disease." else "Monitor LFTs & limit cumulative daily dose.",
                )
            }
        }

        // Built-in Pregnancy Teratogen guard
        if (p.isPregnant && alerts.none { it.conflictType == ConflictType.TERATOGEN_RISK }) {
            val hit = saltNames.firstOrNull { it in SaltNormalizer.pregnancyContraindicatedSalts }
            if (hit != null) {
                alerts += ClinicalAlert(
                    alertId = "PREG_${hit.uppercase()}",
                    conflictType = ConflictType.TERATOGEN_RISK,
                    severity = "CRITICAL",
                    provenanceSource = ProvenanceSource.TIER1_RULE,
                    ruleOrSourceId = "TIER1_PREGNANCY_CONTRAINDICATION",
                    title = "Pregnancy Risk ($hit)",
                    clinicalSummary = "$brandName contains $hit, contraindicated/high-risk in pregnancy.",
                    recommendedAction = "Remove immediately and select pregnancy-safe alternative.",
                )
            }
        }

        return alerts
    }

    private fun evaluateDdiRules(
        brandName: String,
        salts: List<SaltSnapshot>,
        otherDrafts: List<DoctorOrderItem>,
        activeHomeMeds: List<MedicationItemEntity>,
        safetyRules: List<SafetyRuleRecord>,
    ): List<ClinicalAlert> {
        val classesA = SaltNormalizer.effectiveClasses(salts)
        val saltsA = salts.map { it.canonicalSalt }.toSet()

        val peerMedPairs = buildList {
            otherDrafts.forEach { add(it.brandName to it.salts) }
            activeHomeMeds.forEach { add(it.brandName to parseSaltsJson(it.saltsJson)) }
        }

        val alerts = mutableListOf<ClinicalAlert>()
        for ((peerBrand, peerSalts) in peerMedPairs) {
            if (peerBrand.equals(brandName, ignoreCase = true)) continue
            val classesB = SaltNormalizer.effectiveClasses(peerSalts)
            val saltsB = peerSalts.map { it.canonicalSalt }.toSet()

            for (rule in safetyRules) {
                val trig = runCatching { json.parseToJsonElement(rule.triggerJson).jsonObject }.getOrNull() ?: continue
                val matchType = trig["match_type"]?.jsonPrimitive?.content ?: continue
                val trigA = trig["trigger_a"]?.jsonArray?.map { it.jsonPrimitive.content.lowercase() }.orEmpty()
                val trigB = trig["trigger_b"]?.jsonArray?.map { it.jsonPrimitive.content.lowercase() }.orEmpty()

                val hit = when (matchType) {
                    "CLASS_PAIR", "SALT_PAIR" -> {
                        val ab = trigA.any { it in saltsA || it.uppercase() in classesA } &&
                            trigB.any { it in saltsB || it.uppercase() in classesB }
                        val ba = trigB.any { it in saltsA || it.uppercase() in classesA } &&
                            trigA.any { it in saltsB || it.uppercase() in classesB }
                        ab || ba
                    }
                    "SAME_CLASS_DUPLICATION" -> {
                        trigA.any { cls ->
                            val up = cls.uppercase()
                            up in classesA && up in classesB && saltsA != saltsB
                        }
                    }
                    else -> false
                }
                if (hit) {
                    val isDup = matchType == "SAME_CLASS_DUPLICATION"
                    alerts += ClinicalAlert(
                        alertId = "DDI_${rule.ruleId}_${UUID.randomUUID().toString().take(6)}",
                        conflictType = if (isDup) ConflictType.THERAPEUTIC_DUPLICATION else ConflictType.DDI,
                        severity = rule.severity,
                        provenanceSource = ProvenanceSource.TIER1_RULE,
                        ruleOrSourceId = rule.ruleId,
                        title = if (isDup) "Same-Class Duplication ($peerBrand)" else "Interaction with $peerBrand",
                        clinicalSummary = "$brandName + $peerBrand: ${rule.clinicalRationale}",
                        recommendedAction = rule.recommendedAction,
                    )
                }
            }

            if (alerts.none { it.ruleOrSourceId == "TIER1_NSAID_ANTIPLATELET_GI_BLEED" }) {
                val nsaidAntiplatelet = ("NSAID" in classesA && "ANTIPLATELET" in classesB) ||
                    ("ANTIPLATELET" in classesA && "NSAID" in classesB)
                if (nsaidAntiplatelet) {
                    alerts += ClinicalAlert(
                        alertId = "DDI_NSAID_AP",
                        conflictType = ConflictType.DDI,
                        severity = "CRITICAL",
                        provenanceSource = ProvenanceSource.TIER1_RULE,
                        ruleOrSourceId = "TIER1_NSAID_ANTIPLATELET_GI_BLEED",
                        title = "GI Bleed Risk ($brandName + $peerBrand)",
                        clinicalSummary = "NSAID + Antiplatelet increases GI bleed risk and antagonizes Aspirin.",
                        recommendedAction = "Stop OTC NSAID.",
                    )
                }
            }

            // Built-in Same-Class therapeutic duplication fallbacks
            val dupClasses = listOf("NSAID" to "CRITICAL", "PPI" to "MODERATE", "STATIN" to "MODERATE", "ARB" to "CRITICAL")
            for ((cls, sev) in dupClasses) {
                if (cls in classesA && cls in classesB && saltsA != saltsB &&
                    alerts.none { it.conflictType == ConflictType.THERAPEUTIC_DUPLICATION }
                ) {
                    alerts += ClinicalAlert(
                        alertId = "DUP_${cls}_${UUID.randomUUID().toString().take(6)}",
                        conflictType = ConflictType.THERAPEUTIC_DUPLICATION,
                        severity = sev,
                        provenanceSource = ProvenanceSource.TIER1_RULE,
                        ruleOrSourceId = "TIER1_DUAL_${cls}_DUPLICATION",
                        title = "Duplicate $cls Class ($peerBrand)",
                        clinicalSummary = "$brandName and $peerBrand belong to the same $cls therapeutic class.",
                        recommendedAction = "Retain a single $cls agent.",
                    )
                }
            }
        }
        return alerts
    }

    private fun evaluateStoppGeriatric(
        brandName: String,
        salts: List<SaltSnapshot>,
        patientDetails: PatientWithDetails?,
        peerSaltsList: List<Pair<String, List<SaltSnapshot>>>,
    ): List<ClinicalAlert> {
        val p = patientDetails?.patient ?: return emptyList()
        if (p.ageYears < 65) return emptyList()

        val classes = SaltNormalizer.effectiveClasses(salts)
        val allPeerClasses = peerSaltsList.flatMap { SaltNormalizer.effectiveClasses(it.second) }.toSet()
        val alerts = mutableListOf<ClinicalAlert>()

        // STOPP E4 / A10 / H: NSAIDs with eGFR < 60 or concurrent antiplatelet without PPI
        if ("NSAID" in classes) {
            val hasAntiplatelet = "ANTIPLATELET" in allPeerClasses
            val hasPpi = "PPI" in allPeerClasses
            if ((p.egfrValue != null && p.egfrValue < 60.0) || (hasAntiplatelet && !hasPpi)) {
                alerts += ClinicalAlert(
                    alertId = "STOPP_NSAID_${UUID.randomUUID().toString().take(6)}",
                    conflictType = ConflictType.STOPP_GERIATRIC,
                    severity = "CRITICAL",
                    provenanceSource = ProvenanceSource.STOPP_START_V3,
                    ruleOrSourceId = "STOPP_V3_H2_E4",
                    title = "STOPP v3 Geriatric Hazard (Age ${p.ageYears})",
                    clinicalSummary = "$brandName (NSAID) in older adult with ${if (hasAntiplatelet) "antiplatelet bleed risk" else "renal impairment"}.",
                    recommendedAction = "Stop systemic NSAID per STOPP v3.",
                )
            }
        }

        // STOPP D5 / K1: Benzodiazepines / Sedatives in age >= 65
        if ("SEDATIVE" in classes) {
            alerts += ClinicalAlert(
                alertId = "STOPP_SED_${UUID.randomUUID().toString().take(6)}",
                conflictType = ConflictType.STOPP_GERIATRIC,
                severity = "MODERATE",
                provenanceSource = ProvenanceSource.STOPP_START_V3,
                ruleOrSourceId = "STOPP_V3_K1_SEDATIVE",
                title = "STOPP v3 Sedative Fall Risk (Age ${p.ageYears})",
                clinicalSummary = "$brandName increases falls, confusion, and fracture risk in adults >= 65 yrs.",
                recommendedAction = "Review necessity and taper if chronic.",
            )
        }

        // STOPP D8 / K3: First-gen Anticholinergics in age >= 65
        if ("ANTICHOLINERGIC" in classes) {
            alerts += ClinicalAlert(
                alertId = "STOPP_ACH_${UUID.randomUUID().toString().take(6)}",
                conflictType = ConflictType.STOPP_GERIATRIC,
                severity = "MODERATE",
                provenanceSource = ProvenanceSource.STOPP_START_V3,
                ruleOrSourceId = "STOPP_V3_K3_ANTICHOLINERGIC",
                title = "STOPP v3 Anticholinergic Risk (Age ${p.ageYears})",
                clinicalSummary = "$brandName carries delirium, urinary retention, and fall risk in older adults.",
                recommendedAction = "Consider non-sedating alternative.",
            )
        }

        return alerts
    }

    private fun evaluateTimingAlert(
        salts: List<SaltSnapshot>,
        explicitTiming: String?,
    ): ClinicalAlert? {
        if (explicitTiming.isNullOrBlank()) return null
        val recommended = SaltNormalizer.recommendedTimingForSalts(salts) ?: return null
        if (recommended.equals(explicitTiming.trim(), ignoreCase = true)) return null

        val names = salts.map { it.canonicalSalt }
        if ("levothyroxine" in names && !explicitTiming.contains("Empty", ignoreCase = true)) {
            return ClinicalAlert(
                alertId = "TIM_${UUID.randomUUID().toString().take(6)}",
                conflictType = ConflictType.TIMING_GUIDANCE,
                severity = "MODERATE",
                provenanceSource = ProvenanceSource.SQLITE_DRUG_DB,
                ruleOrSourceId = "TIMING_LEVOTHYROXINE_EMPTY_STOMACH",
                title = "Timing Guidance",
                clinicalSummary = "Levothyroxine must be taken Empty Stomach (food impairs absorption).",
                recommendedAction = "Switch timing to Empty Stomach.",
            )
        }
        if (("PPI" in SaltNormalizer.effectiveClasses(salts) || "domperidone" in names) &&
            explicitTiming.contains("After", ignoreCase = true)
        ) {
            return ClinicalAlert(
                alertId = "TIM_${UUID.randomUUID().toString().take(6)}",
                conflictType = ConflictType.TIMING_GUIDANCE,
                severity = "MODERATE",
                provenanceSource = ProvenanceSource.SQLITE_DRUG_DB,
                ruleOrSourceId = "TIMING_PPI_BEFORE_FOOD",
                title = "Timing Guidance",
                clinicalSummary = "PPI/Domperidone works best 30 min Before Food.",
                recommendedAction = "Switch timing to Before Food.",
            )
        }
        return null
    }
}
