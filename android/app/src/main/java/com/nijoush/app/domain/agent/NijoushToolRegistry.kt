package com.nijoush.app.domain.agent

import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.domain.clinical.ClinicalVerificationEngine
import com.nijoush.app.domain.clinical.DoctorOrderItem
import com.nijoush.app.domain.clinical.HomeMedDecision
import com.nijoush.app.domain.clinical.OrderSafetyStatus
import com.nijoush.app.domain.clinical.ReconciliationSummary
import com.nijoush.app.domain.clinical.SaltNormalizer
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.SafetyRuleRecord
import com.nijoush.app.domain.repository.DrugReferenceRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Unified 7-tool clinical registry shared identically by BOTH Online Vertex AI and Offline LiteRT-LM / Rule Engine.
 * Never persists directly to Room (enforced by GuardrailSupervisor).
 */
class NijoushToolRegistry(
    private val drugRepo: DrugReferenceRepository,
    private val verificationEngine: ClinicalVerificationEngine,
) {
    private val mutex = Mutex()

    private var patientDetails: PatientWithDetails? = null
    private var homeBaselineItems: List<MedicationItemEntity> = emptyList()
    private var safetyRules: List<SafetyRuleRecord> = emptyList()
    private var draftItems: MutableList<DoctorOrderItem> = mutableListOf()
    private var homeDecisions: MutableMap<String, HomeMedDecision> = mutableMapOf()
    private var latestAlternatives: MutableList<DoctorOrderItem> = mutableListOf()
    private val traces = mutableListOf<ToolCallTrace>()

    suspend fun syncContext(
        patientDetails: PatientWithDetails?,
        homeBaselineItems: List<MedicationItemEntity>,
        safetyRules: List<SafetyRuleRecord>,
        currentDraft: List<DoctorOrderItem>,
        currentHomeDecisions: Map<String, HomeMedDecision>,
    ) = mutex.withLock {
        this.patientDetails = patientDetails
        this.homeBaselineItems = homeBaselineItems
        this.safetyRules = safetyRules
        this.draftItems = currentDraft.toMutableList()
        this.homeDecisions = currentHomeDecisions.toMutableMap()
        this.latestAlternatives.clear()
        this.traces.clear()
    }

    suspend fun snapshotState(): Triple<List<DoctorOrderItem>, Map<String, HomeMedDecision>, List<ToolCallTrace>> =
        mutex.withLock {
            Triple(draftItems.toList(), homeDecisions.toMap(), traces.toList())
        }

    suspend fun snapshotAlternatives(): List<DoctorOrderItem> = mutex.withLock {
        latestAlternatives.toList()
    }

    // Tool 1: get_patient_brief
    suspend fun getPatientBrief(): String = mutex.withLock {
        val audit = verificationEngine.runBaselineIntakeAudit(patientDetails, homeBaselineItems, safetyRules)
        val brief = buildJsonObject {
            put("age_years", patientDetails?.patient?.ageYears ?: 0)
            put("sex", patientDetails?.patient?.sex ?: "U")
            put("egfr", patientDetails?.patient?.egfrValue?.toInt()?.toString() ?: "normal")
            put("has_liver_disease", patientDetails?.patient?.hasLiverDisease == true)
            put("is_pregnant", patientDetails?.patient?.isPregnant == true)
            put(
                "allergies",
                buildJsonArray {
                    patientDetails?.allergies?.forEach { add(JsonPrimitive(it.substanceOrClass)) }
                },
            )
            put(
                "home_meds",
                buildJsonArray {
                    audit.auditedHomeItems.forEach { hr ->
                        add(
                            buildJsonObject {
                                put("brand", hr.homeItem.brandName)
                                put("salts", hr.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" })
                                put("status", hr.homeItem.clinicalStatus.name)
                                put("hazard_flag", hr.alerts.firstOrNull()?.clinicalSummary ?: "none")
                            },
                        )
                    }
                },
            )
            put("baseline_banner", audit.summaryBanner ?: "No pre-existing baseline hazards")
        }.toString()
        traces += ToolCallTrace("get_patient_brief", "{}", audit.summaryBanner ?: "Loaded brief")
        brief
    }

    // Tool 2: evaluate_and_add_drug
    suspend fun evaluateAndAddDrug(
        brandQuery: String,
        frequency: String? = null,
        timing: String? = null,
        durationDays: Int? = null,
    ): String = mutex.withLock {
        val resolved = drugRepo.resolveBrandBestMatch(brandQuery)
        if (resolved == null) {
            val out = buildJsonObject {
                put("matched", false)
                put("query", brandQuery)
                put("verdict", "UNMATCHED_IN_DB")
                put("message", "Could not find '$brandQuery' in the 254,012-drug Indian reference database.")
            }.toString()
            traces += ToolCallTrace("evaluate_and_add_drug", brandQuery, "Unmatched in 254k DB")
            return@withLock out
        }

        val item = buildOrderItemFromDrug(
            drug = resolved,
            freq = frequency?.ifBlank { null } ?: "1-0-0",
            timing = timing?.ifBlank { null },
            durationDays = durationDays,
            source = CaptureSource.DOCTOR_VOICE_AI,
        )
        draftItems.removeAll { it.brandName.equals(item.brandName, ignoreCase = true) }
        draftItems.add(item)
        reEvaluateLocked()

        val evaluated = draftItems.first { it.localId == item.localId }
        val verdictText = formatShortVerdict("Added", evaluated)
        traces += ToolCallTrace("evaluate_and_add_drug", evaluated.brandName, evaluated.safetyStatus.name)
        itemToJson(evaluated, verdictText).toString()
    }

    // Tool 3: replace_drug
    suspend fun replaceDrug(
        oldBrand: String,
        newBrandQuery: String,
        frequency: String? = null,
        timing: String? = null,
        durationDays: Int? = null,
    ): String = mutex.withLock {
        val existingIdx = draftItems.indexOfFirst { it.brandName.contains(oldBrand, ignoreCase = true) }
        val prevFreq = if (existingIdx >= 0) draftItems[existingIdx].frequencyCode else "1-0-0"
        val prevTiming = if (existingIdx >= 0) draftItems[existingIdx].timingInstruction else null
        val prevDur = if (existingIdx >= 0) draftItems[existingIdx].durationDays else null
        if (existingIdx >= 0) {
            draftItems.removeAt(existingIdx)
        } else {
            homeBaselineItems.firstOrNull { it.brandName.contains(oldBrand, ignoreCase = true) }?.let {
                homeDecisions[it.itemId] = HomeMedDecision.STOP
            }
        }

        val resolved = drugRepo.resolveBrandBestMatch(newBrandQuery)
        if (resolved == null) {
            reEvaluateLocked()
            val out = buildJsonObject {
                put("matched", false)
                put("old_brand", oldBrand)
                put("new_query", newBrandQuery)
                put("message", "Removed $oldBrand, but could not find '$newBrandQuery' in the 254,012-drug DB.")
            }.toString()
            traces += ToolCallTrace("replace_drug", "$oldBrand -> $newBrandQuery", "Unmatched replacement")
            return@withLock out
        }

        val item = buildOrderItemFromDrug(
            drug = resolved,
            freq = frequency?.ifBlank { null } ?: prevFreq,
            timing = timing?.ifBlank { null } ?: prevTiming,
            durationDays = durationDays ?: prevDur,
            source = CaptureSource.DOCTOR_VOICE_AI,
        )
        draftItems.add(item)
        reEvaluateLocked()
        val evaluated = draftItems.first { it.localId == item.localId }
        val verdictText = formatShortVerdict("Replaced $oldBrand with", evaluated)
        traces += ToolCallTrace("replace_drug", "$oldBrand -> ${evaluated.brandName}", evaluated.safetyStatus.name)
        itemToJson(evaluated, verdictText).toString()
    }

    // Tool 4: set_home_med_status
    suspend fun setHomeMedStatus(
        brandQuery: String,
        action: String,
        reason: String? = null,
    ): String = mutex.withLock {
        val normalizedAction = when (action.trim().uppercase()) {
            "STOP", "DISCONTINUE" -> HomeMedDecision.STOP
            "HOLD", "PAUSE" -> HomeMedDecision.HOLD
            "CONTINUE", "RESTART", "KEEP" -> HomeMedDecision.CONTINUE
            else -> HomeMedDecision.STOP
        }
        val homeHit = homeBaselineItems.firstOrNull {
            it.brandName.contains(brandQuery.trim(), ignoreCase = true)
        } ?: return@withLock buildJsonObject {
            put("found", false)
            put("message", "Could not find '$brandQuery' in home medications.")
        }.toString()

        homeDecisions[homeHit.itemId] = normalizedAction
        if (normalizedAction == HomeMedDecision.CONTINUE &&
            draftItems.none { it.brandName.equals(homeHit.brandName, ignoreCase = true) }
        ) {
            val salts = verificationEngine.parseSaltsJson(homeHit.saltsJson)
            draftItems.add(
                DoctorOrderItem(
                    localId = UUID.randomUUID().toString(),
                    refDrugId = homeHit.refDrugId,
                    brandName = homeHit.brandName,
                    salts = salts,
                    doseText = homeHit.doseText,
                    frequencyCode = homeHit.frequencyCode,
                    timingInstruction = homeHit.timingInstruction,
                    captureSource = CaptureSource.CARRIED_OVER,
                ),
            )
        } else if (normalizedAction != HomeMedDecision.CONTINUE) {
            draftItems.removeAll { it.brandName.equals(homeHit.brandName, ignoreCase = true) }
        }
        reEvaluateLocked()

        val msg = "${normalizedAction.name.lowercase().replaceFirstChar { it.uppercase() }}ed ${homeHit.brandName}."
        traces += ToolCallTrace("set_home_med_status", "${homeHit.brandName}:${normalizedAction.name}", msg)
        buildJsonObject {
            put("found", true)
            put("brand", homeHit.brandName)
            put("action", normalizedAction.name)
            put("reason", reason ?: "")
            put("message", msg)
        }.toString()
    }

    // Tool 5: get_safe_alternatives
    suspend fun getSafeAlternatives(conflictingBrand: String): String = mutex.withLock {
        val targetItem = draftItems.firstOrNull { it.brandName.contains(conflictingBrand, ignoreCase = true) }
            ?: homeBaselineItems.firstOrNull { it.brandName.contains(conflictingBrand, ignoreCase = true) }?.let { home ->
                DoctorOrderItem(
                    localId = "tmp",
                    refDrugId = home.refDrugId,
                    brandName = home.brandName,
                    salts = verificationEngine.parseSaltsJson(home.saltsJson),
                    doseText = home.doseText,
                    frequencyCode = home.frequencyCode,
                )
            }

        val candidates = if (targetItem != null) {
            buildAlternativeQueries(targetItem)
        } else {
            listOf("Azithral 500", "Dolo 650", "Pantocid 40")
        }

        val safeList = mutableListOf<DoctorOrderItem>()
        for (q in candidates) {
            val drug = drugRepo.resolveBrandBestMatch(q) ?: continue
            val candidateItem = buildOrderItemFromDrug(
                drug = drug,
                freq = targetItem?.frequencyCode ?: "1-0-0",
                timing = targetItem?.timingInstruction,
                durationDays = targetItem?.durationDays ?: 5,
                source = CaptureSource.DOCTOR_VOICE_AI,
            )
            val evaluated = verificationEngine.evaluateOrderItem(
                item = candidateItem,
                allDraftItems = draftItems.filterNot { it.brandName.contains(conflictingBrand, ignoreCase = true) },
                homeBaselineItems = homeBaselineItems,
                patientDetails = patientDetails,
                safetyRules = safetyRules,
            )
            if (evaluated.safetyStatus == OrderSafetyStatus.OK) {
                safeList += evaluated
            }
            if (safeList.size >= 3) break
        }
        latestAlternatives.clear()
        latestAlternatives.addAll(safeList)

        val names = safeList.joinToString(", ") { it.brandName }
        traces += ToolCallTrace("get_safe_alternatives", conflictingBrand, names.ifBlank { "No auto-alternatives" })
        buildJsonObject {
            put("for_brand", conflictingBrand)
            put(
                "safe_options",
                buildJsonArray {
                    safeList.forEach {
                        add(
                            buildJsonObject {
                                put("brand", it.brandName)
                                put("salts", it.salts.joinToString(" + ") { s -> "${s.saltName} ${s.displayStrength}" })
                                put("timing", it.timingInstruction ?: "As advised")
                            },
                        )
                    }
                },
            )
        }.toString()
    }

    // Tool 6b: build_natural_patient_summary
    suspend fun buildNaturalPatientSummary(): String = mutex.withLock {
        val p = patientDetails?.patient
        val audit = verificationEngine.runBaselineIntakeAudit(patientDetails, homeBaselineItems, safetyRules)
        val sexWord = when (p?.sex?.uppercase()) {
            "M" -> "male"
            "F" -> "female"
            else -> "patient"
        }
        val riskParts = mutableListOf<String>()
        val allergies = patientDetails?.allergies?.map { it.substanceOrClass }.orEmpty()
        if (allergies.isNotEmpty()) {
            riskParts += "${allergies.joinToString(" and ")} allergy"
        }
        p?.egfrValue?.let { egfr ->
            riskParts += "kidney impairment at eGFR ${egfr.toInt()}"
        }
        if (p?.hasLiverDisease == true) riskParts += "liver disease"
        if (p?.isPregnant == true) riskParts += "pregnancy"

        val riskClause = if (riskParts.isNotEmpty()) {
            " with ${riskParts.joinToString(", ")}"
        } else {
            " with no documented allergies or organ flags"
        }

        val homePart = if (homeBaselineItems.isEmpty()) {
            "No home medications are recorded yet."
        } else {
            val names = homeBaselineItems.joinToString(", ") { it.brandName }
            val topHazard = audit.criticalHazards.firstOrNull()
            if (topHazard != null) {
                val reason = topHazard.alerts.firstOrNull()?.title ?: "a safety conflict"
                "At home they take $names, and ${topHazard.homeItem.brandName} should be stopped due to $reason."
            } else {
                "At home they take $names with no critical baseline flags."
            }
        }

        val draftPart = if (draftItems.isNotEmpty()) {
            " You currently have ${draftItems.size} medicine${if (draftItems.size == 1) "" else "s"} in your draft."
        } else ""

        traces += ToolCallTrace("summarize_patient", "{}", "Natural clinician summary")
        "This is a ${p?.ageYears ?: "adult"}-year-old $sexWord$riskClause. $homePart$draftPart"
    }

    // Tool 6: answer_regimen_question
    suspend fun answerRegimenQuestion(questionTopic: String): String = mutex.withLock {
        val q = questionTopic.trim()
        val lower = q.lowercase()
        val qTokens = lower.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }

        val draftMatches = draftItems.filter { d ->
            d.brandName.contains(q, ignoreCase = true) ||
                qTokens.any { tok ->
                    d.brandName.contains(tok, ignoreCase = true) ||
                        d.salts.any { s -> s.saltName.contains(tok, ignoreCase = true) }
                }
        }
        val homeMatches = homeBaselineItems.filter { h ->
            h.brandName.contains(q, ignoreCase = true) ||
                qTokens.any { tok ->
                    h.brandName.contains(tok, ignoreCase = true) ||
                        h.saltsJson.contains(tok, ignoreCase = true)
                }
        }

        val audit = verificationEngine.runBaselineIntakeAudit(patientDetails, homeBaselineItems, safetyRules)
        val asksSummaryOrRisk = listOf(
            "home", "current", "taking", "med", "allerg", "egfr", "kidney", "renal",
            "liver", "preg", "hazard", "risk", "problem", "stop", "summary", "patient",
        ).any { lower.contains(it) }

        val dbHit = if (draftMatches.isEmpty() && homeMatches.isEmpty() && !asksSummaryOrRisk && q.length >= 3) {
            drugRepo.resolveBrandBestMatch(q)
        } else null

        val answer = buildString {
            draftMatches.forEach { d ->
                val saltStr = d.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" }
                val timingStr = d.timingInstruction ?: d.recommendedTiming ?: "standard schedule"
                append("${d.brandName} ($saltStr) in draft: ${d.frequencyCode.ifBlank { "Set dose" }}, $timingStr. ")
                d.alerts.firstOrNull()?.let { append("Alert: ${it.clinicalSummary} ") }
            }
            homeMatches.forEach { h ->
                val salts = verificationEngine.parseSaltsJson(h.saltsJson)
                val saltStr = salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" }
                val timing = SaltNormalizer.recommendedTimingForSalts(salts) ?: h.timingInstruction ?: "standard schedule"
                val hazard = audit.auditedHomeItems.firstOrNull { it.homeItem.itemId == h.itemId }?.alerts?.firstOrNull()?.clinicalSummary
                append("Home ${h.brandName} ($saltStr): take $timing. ")
                if (hazard != null) append("Hazard: $hazard ")
            }
            dbHit?.let { db ->
                val norm = db.salts.map { SaltNormalizer.normalizeSalt(it) }
                val saltStr = norm.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" }
                val timing = SaltNormalizer.recommendedTimingForSalts(norm)
                append("${db.drug.brandName} contains $saltStr.")
                if (timing != null) append(" Recommended timing: $timing.")
                if (db.drug.isCdscoBanned) append(" Warning: CDSCO Section 26A Banned FDC.")
            }
            if (isEmpty()) {
                val p = patientDetails?.patient
                val allergyList = patientDetails?.allergies?.joinToString(", ") { it.substanceOrClass }?.ifBlank { "no allergies" } ?: "no allergies"
                val renalNote = p?.egfrValue?.let { "CKD eGFR ${it.toInt()}" } ?: "normal renal function"
                val homeNames = homeBaselineItems.joinToString(", ") { it.brandName }.ifBlank { "none" }
                val hazardLine = audit.criticalHazards.firstOrNull()?.let { h ->
                    " Hazard on ${h.homeItem.brandName}: ${h.alerts.firstOrNull()?.title}."
                } ?: ""
                append("${p?.ageYears ?: "?"}y with $allergyList ($renalNote). Home meds: $homeNames.$hazardLine Draft has ${draftItems.size} item(s).")
            }
        }.trim()

        traces += ToolCallTrace("answer_regimen_question", q.take(32), "DB-verified answer")
        buildJsonObject {
            put("topic", q)
            put("verified_facts", answer)
        }.toString()
    }

    // Tool 7: run_final_audit
    suspend fun runFinalAudit(): ReconciliationSummary = mutex.withLock {
        val summary = computeSummaryLocked()
        traces += ToolCallTrace("run_final_audit", "{}", summary.blockingReason ?: "8/8 Clinical Checks Passed")
        summary
    }

    fun buildOrderItemFromDrug(
        drug: DrugWithSalts,
        freq: String,
        timing: String?,
        durationDays: Int?,
        source: CaptureSource,
    ): DoctorOrderItem {
        val normSalts = drug.salts.map { SaltNormalizer.normalizeSalt(it) }
        val autoTiming = timing ?: SaltNormalizer.recommendedTimingForSalts(normSalts)
        return DoctorOrderItem(
            localId = UUID.randomUUID().toString(),
            refDrugId = drug.drug.drugId,
            brandName = drug.drug.brandName,
            salts = normSalts,
            doseText = normSalts.joinToString(" + ") { it.displayStrength },
            frequencyCode = freq,
            timingInstruction = autoTiming,
            durationDays = durationDays,
            captureSource = source,
            isCdscoBanned = drug.drug.isCdscoBanned,
            banNotificationRef = drug.drug.banNotificationRef,
            recommendedTiming = SaltNormalizer.recommendedTimingForSalts(normSalts),
        )
    }

    private fun reEvaluateLocked() {
        val summary = computeSummaryLocked()
        draftItems = summary.evaluatedDraftItems.toMutableList()
    }

    private fun computeSummaryLocked(): ReconciliationSummary =
        verificationEngine.computeReconciliationSummary(
            draftItems = draftItems,
            homeBaselineItems = homeBaselineItems,
            patientDetails = patientDetails,
            safetyRules = safetyRules,
            homeDecisions = homeDecisions,
        )

    private fun formatShortVerdict(verb: String, item: DoctorOrderItem): String = when (item.safetyStatus) {
        OrderSafetyStatus.NOT_OK -> {
            val top = item.alerts.firstOrNull { it.severity == "CRITICAL" }
            "Hold on—${item.brandName} has a critical risk: ${top?.title ?: "unsafe"}. ${top?.recommendedAction ?: ""}"
        }
        OrderSafetyStatus.SWAP_WARNING -> {
            val homeBrand = item.alerts.firstOrNull()?.matchedHomeBrand ?: "the home strip"
            "$verb ${item.brandName}. It overlaps home $homeBrand, so I've linked auto-stop."
        }
        OrderSafetyStatus.CAUTION -> {
            val note = item.alerts.firstOrNull()?.clinicalSummary ?: "review note"
            "$verb ${item.brandName}, with a quick note: $note"
        }
        OrderSafetyStatus.OK -> {
            val timingPart = item.timingInstruction?.let { " ($it)" } ?: ""
            "$verb ${item.brandName}$timingPart. All 8 checks clear."
        }
    }

    private fun buildAlternativeQueries(item: DoctorOrderItem): List<String> {
        val classes = SaltNormalizer.effectiveClasses(item.salts)
        return when {
            "PENICILLIN" in classes || "CEPHALOSPORIN" in classes ->
                listOf("Azithral 500", "Ciplox 500", "Doxy 100")
            "NSAID" in classes ->
                listOf("Dolo 650", "Calpol 500", "Ultracet")
            "SULFONYLUREA" in classes || "BIGUANIDE" in classes ->
                listOf("Januvia 100", "Trajenta 5", "Glynase 5")
            "ARB" in classes || "ACEI" in classes ->
                listOf("Amlong 5", "Cilacar 10", "Concor 5")
            else -> listOf("Dolo 650", "Azithral 500", "Pantocid 40")
        }
    }

    private fun itemToJson(item: DoctorOrderItem, spokenHint: String): JsonObject = buildJsonObject {
        put("matched", true)
        put("brand", item.brandName)
        put("salts", item.salts.joinToString(" + ") { "${it.saltName} ${it.displayStrength}" })
        put("safety_status", item.safetyStatus.name)
        put("timing", item.timingInstruction ?: "as ordered")
        put(
            "alerts",
            buildJsonArray {
                item.alerts.forEach { a ->
                    add(
                        buildJsonObject {
                            put("type", a.conflictType.name)
                            put("severity", a.severity)
                            put("title", a.title)
                            put("summary", a.clinicalSummary)
                            put("provenance", a.provenanceSource.name)
                        },
                    )
                }
            },
        )
        put("spoken_hint", spokenHint)
    }

    companion object {
        fun buildVertexToolDeclarations(): JsonArray = buildJsonArray {
            add(toolDecl("get_patient_brief", "Fetch anonymized clinical brief: age, allergies, eGFR, organ flags, home meds and baseline hazard flags.", emptyMap(), emptyList()))
            add(
                toolDecl(
                    "evaluate_and_add_drug",
                    "Look up an Indian medicine brand in nijoush_drugs.db, add it to the draft order, and run all 8 deterministic clinical checks.",
                    mapOf(
                        "brand_query" to ("string" to "Indian brand or salt name, e.g. 'Azithral 500', 'Tazloc-40', 'Augmentin 625'"),
                        "frequency" to ("string" to "Normalized frequency: '1-0-0', '1-0-1', '1-1-1', '0-0-1', 'SOS'"),
                        "timing" to ("string" to "'Empty Stomach', 'Before Food', 'After Food', or null"),
                        "duration_days" to ("integer" to "Course duration in days"),
                    ),
                    listOf("brand_query"),
                ),
            )
            add(
                toolDecl(
                    "replace_drug",
                    "Replace an existing draft or home drug with a new brand and run 8-point checks.",
                    mapOf(
                        "old_brand" to ("string" to "Existing brand to replace"),
                        "new_brand_query" to ("string" to "New replacement brand or salt"),
                        "frequency" to ("string" to "Normalized frequency if specified"),
                        "timing" to ("string" to "Timing instruction if specified"),
                        "duration_days" to ("integer" to "Duration in days if specified"),
                    ),
                    listOf("old_brand", "new_brand_query"),
                ),
            )
            add(
                toolDecl(
                    "set_home_med_status",
                    "Set status on an existing home medication: CONTINUE, HOLD, or STOP.",
                    mapOf(
                        "brand_query" to ("string" to "Home medication brand name"),
                        "action" to ("string" to "One of CONTINUE, HOLD, STOP"),
                        "reason" to ("string" to "Optional brief clinical reason"),
                    ),
                    listOf("brand_query", "action"),
                ),
            )
            add(
                toolDecl(
                    "get_safe_alternatives",
                    "Find 2-3 patient-safe Indian brand alternatives verified by the 8-point engine for a conflicting drug.",
                    mapOf("conflicting_brand" to ("string" to "Brand that had a safety conflict")),
                    listOf("conflicting_brand"),
                ),
            )
            add(
                toolDecl(
                    "answer_regimen_question",
                    "Retrieve verified salts, mcg-to-mg conversions, DDIs, or food timing from nijoush_drugs.db.",
                    mapOf("question_topic" to ("string" to "Drug name or clinical question topic")),
                    listOf("question_topic"),
                ),
            )
            add(toolDecl("run_final_audit", "Run all 8 verification checks across draft and home meds before doctor sign-off.", emptyMap(), emptyList()))
        }

        private fun toolDecl(
            name: String,
            description: String,
            props: Map<String, Pair<String, String>>,
            required: List<String>,
        ): JsonObject = buildJsonObject {
            put("name", name)
            put("description", description)
            put(
                "parameters",
                buildJsonObject {
                    put("type", "OBJECT")
                    put(
                        "properties",
                        buildJsonObject {
                            props.forEach { (k, pair) ->
                                put(
                                    k,
                                    buildJsonObject {
                                        put("type", pair.first.uppercase())
                                        put("description", pair.second)
                                    },
                                )
                            }
                        },
                    )
                    if (required.isNotEmpty()) {
                        put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
                    }
                },
            )
        }
    }
}
