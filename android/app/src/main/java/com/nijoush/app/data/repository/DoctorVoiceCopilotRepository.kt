package com.nijoush.app.data.repository

import android.util.Base64
import com.nijoush.app.data.ai.OfflineVoiceCommandParser
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.remote.VertexAiExpressClient
import com.nijoush.app.domain.clinical.ClinicalSafetyEngine
import com.nijoush.app.domain.clinical.DoctorOrderItem
import com.nijoush.app.domain.clinical.DoctorVoiceAction
import com.nijoush.app.domain.clinical.DoctorVoiceIntentResponse
import com.nijoush.app.domain.clinical.HomeMedDecision
import com.nijoush.app.domain.clinical.OrderSafetyStatus
import com.nijoush.app.domain.clinical.VoiceActionType
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.SafetyRuleRecord
import com.nijoush.app.domain.repository.DrugReferenceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class CopilotExecutionResult(
    val transcript: String,
    val spokenReply: String,
    val updatedDraft: List<DoctorOrderItem>,
    val updatedHomeDecisions: Map<String, HomeMedDecision>,
    val safeAlternatives: List<DoctorOrderItem> = emptyList(),
    val usedOnlineAi: Boolean,
)

class DoctorVoiceCopilotRepository(
    private val drugRepo: DrugReferenceRepository,
    private val safetyEngine: ClinicalSafetyEngine,
    private val vertexClient: VertexAiExpressClient,
) {

    suspend fun parseAudioOnlineOrFallback(
        audioFile: File,
        zeroPhiContext: String,
    ): Pair<DoctorVoiceIntentResponse, Boolean> {
        val b64 = withContext(Dispatchers.IO) {
            Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
        }
        val resp = vertexClient.extractDoctorVoiceIntent(b64, zeroPhiContext)
        return resp to true
    }

    fun parseOfflineText(spokenText: String): DoctorVoiceIntentResponse =
        OfflineVoiceCommandParser.parse(spokenText)

    suspend fun executeIntent(
        intent: DoctorVoiceIntentResponse,
        currentDraft: List<DoctorOrderItem>,
        homeBaselineItems: List<MedicationItemEntity>,
        currentHomeDecisions: Map<String, HomeMedDecision>,
        patientDetails: PatientWithDetails?,
        safetyRules: List<SafetyRuleRecord>,
        usedOnlineAi: Boolean,
    ): CopilotExecutionResult {
        var draft = currentDraft.toMutableList()
        val homeDecisions = currentHomeDecisions.toMutableMap()
        val replyParts = mutableListOf<String>()
        val safeAlternatives = mutableListOf<DoctorOrderItem>()

        for (action in intent.actions) {
            when (action.type) {
                VoiceActionType.ADD_DRUG -> {
                    val query = action.brandQuery?.trim().orEmpty()
                    val resolved = if (query.isNotEmpty()) drugRepo.resolveBrandBestMatch(query) else null
                    if (resolved != null) {
                        val newItem = buildOrderItemFromDrug(
                            drug = resolved,
                            freq = action.frequencyCode ?: "1-0-0",
                            timing = action.timingInstruction,
                            durationDays = action.durationDays,
                            source = if (usedOnlineAi) CaptureSource.DOCTOR_VOICE_AI else CaptureSource.VOICE_NOTE,
                        )
                        draft.add(newItem)
                        draft = reEvaluateDraft(draft, homeBaselineItems, patientDetails, safetyRules).toMutableList()
                        val evaluated = draft.last()
                        replyParts += formatItemReply("Added", evaluated)
                    } else if (query.isNotEmpty()) {
                        replyParts += "Could not find $query in the 254k drug index."
                    }
                }

                VoiceActionType.REPLACE_DRUG -> {
                    val target = action.targetBrand?.trim().orEmpty()
                    val replacementQuery = action.newBrandQuery?.trim().orEmpty()
                    draft.removeAll { it.brandName.contains(target, ignoreCase = true) }
                    val resolved = if (replacementQuery.isNotEmpty()) drugRepo.resolveBrandBestMatch(replacementQuery) else null
                    if (resolved != null) {
                        val newItem = buildOrderItemFromDrug(
                            drug = resolved,
                            freq = action.frequencyCode ?: "1-0-0",
                            timing = action.timingInstruction,
                            durationDays = action.durationDays,
                            source = if (usedOnlineAi) CaptureSource.DOCTOR_VOICE_AI else CaptureSource.VOICE_NOTE,
                        )
                        draft.add(newItem)
                        draft = reEvaluateDraft(draft, homeBaselineItems, patientDetails, safetyRules).toMutableList()
                        replyParts += formatItemReply("Replaced with", draft.last())
                    } else {
                        draft = reEvaluateDraft(draft, homeBaselineItems, patientDetails, safetyRules).toMutableList()
                        replyParts += "Removed $target, but could not find $replacementQuery."
                    }
                }

                VoiceActionType.REMOVE_DRUG -> {
                    val target = action.targetBrand?.trim().orEmpty()
                    val removed = draft.removeAll { it.brandName.contains(target, ignoreCase = true) }
                    draft = reEvaluateDraft(draft, homeBaselineItems, patientDetails, safetyRules).toMutableList()
                    replyParts += if (removed) "Removed $target from order." else "$target was not in the draft order."
                }

                VoiceActionType.STOP_HOME_DRUG -> {
                    val target = action.targetBrand?.trim().orEmpty()
                    val homeHit = homeBaselineItems.firstOrNull { it.brandName.contains(target, ignoreCase = true) }
                    if (homeHit != null) {
                        homeDecisions[homeHit.itemId] = HomeMedDecision.STOP
                        replyParts += "Marked home ${homeHit.brandName} as stopped."
                    } else {
                        replyParts += "Could not find home medicine $target."
                    }
                }

                VoiceActionType.HOLD_DRUG -> {
                    val target = action.targetBrand?.trim().orEmpty()
                    val homeHit = homeBaselineItems.firstOrNull { it.brandName.contains(target, ignoreCase = true) }
                    if (homeHit != null) {
                        homeDecisions[homeHit.itemId] = HomeMedDecision.HOLD
                        replyParts += "Marked home ${homeHit.brandName} on hold."
                    }
                }

                VoiceActionType.RESTART_DRUG -> {
                    val target = (action.targetBrand ?: action.brandQuery)?.trim().orEmpty()
                    val homeHit = homeBaselineItems.firstOrNull { it.brandName.contains(target, ignoreCase = true) }
                    if (homeHit != null) {
                        homeDecisions[homeHit.itemId] = HomeMedDecision.CONTINUE
                        val salts = safetyEngine.parseSaltsJson(homeHit.saltsJson)
                        if (draft.none { it.brandName.equals(homeHit.brandName, ignoreCase = true) }) {
                            draft.add(
                                DoctorOrderItem(
                                    localId = UUID.randomUUID().toString(),
                                    refDrugId = homeHit.refDrugId,
                                    brandName = homeHit.brandName,
                                    salts = salts,
                                    doseText = homeHit.doseText,
                                    frequencyCode = action.frequencyCode ?: homeHit.frequencyCode,
                                    timingInstruction = action.timingInstruction ?: homeHit.timingInstruction,
                                    durationDays = action.durationDays,
                                    captureSource = CaptureSource.CARRIED_OVER,
                                ),
                            )
                            draft = reEvaluateDraft(draft, homeBaselineItems, patientDetails, safetyRules).toMutableList()
                        }
                        replyParts += "Restarted ${homeHit.brandName}."
                    } else {
                        val resolved = if (target.isNotEmpty()) drugRepo.resolveBrandBestMatch(target) else null
                        if (resolved != null) {
                            draft.add(
                                buildOrderItemFromDrug(
                                    resolved,
                                    action.frequencyCode ?: "1-0-0",
                                    action.timingInstruction,
                                    action.durationDays,
                                    CaptureSource.DOCTOR_VOICE_AI,
                                ),
                            )
                            draft = reEvaluateDraft(draft, homeBaselineItems, patientDetails, safetyRules).toMutableList()
                            replyParts += formatItemReply("Restarted", draft.last())
                        }
                    }
                }

                VoiceActionType.UPDATE_DOSE -> {
                    val target = action.targetBrand?.trim().orEmpty()
                    draft = draft.map { item ->
                        if (item.brandName.contains(target, ignoreCase = true)) {
                            item.copy(
                                frequencyCode = action.frequencyCode ?: item.frequencyCode,
                                timingInstruction = action.timingInstruction ?: item.timingInstruction,
                                durationDays = action.durationDays ?: item.durationDays,
                            )
                        } else {
                            item
                        }
                    }.toMutableList()
                    replyParts += "Updated schedule for $target."
                }

                VoiceActionType.ASK_ALTERNATIVE -> {
                    val candidateNames = intent.suggestedAlternatives.ifEmpty {
                        listOf("Azithromycin 500", "Cefixime 200", "Levofloxacin 500")
                    }
                    for (cand in candidateNames) {
                        val resolved = drugRepo.resolveBrandBestMatch(cand) ?: continue
                        val candidateItem = buildOrderItemFromDrug(
                            resolved,
                            "1-0-0",
                            null,
                            5,
                            CaptureSource.DOCTOR_VOICE_AI,
                        )
                        val checked = safetyEngine.evaluateOrderItem(
                            candidateItem,
                            draft,
                            homeBaselineItems,
                            patientDetails,
                            safetyRules,
                        )
                        if (checked.safetyStatus == OrderSafetyStatus.OK) {
                            safeAlternatives += checked
                        }
                    }
                    replyParts += if (safeAlternatives.isNotEmpty()) {
                        "Safe options for review: ${safeAlternatives.joinToString(", ") { it.brandName }}."
                    } else {
                        "No clear automated alternative found; please search manually."
                    }
                }
            }
        }

        val finalReply = replyParts.joinToString(" ").ifBlank {
            "No medicine command detected. Try saying Add or Replace."
        }
        return CopilotExecutionResult(
            transcript = intent.transcript,
            spokenReply = finalReply,
            updatedDraft = draft,
            updatedHomeDecisions = homeDecisions,
            safeAlternatives = safeAlternatives,
            usedOnlineAi = usedOnlineAi,
        )
    }

    suspend fun findSafeAlternatives(
        conflictingItem: DoctorOrderItem,
        currentDraft: List<DoctorOrderItem>,
        homeBaselineItems: List<MedicationItemEntity>,
        patientDetails: PatientWithDetails?,
        safetyRules: List<SafetyRuleRecord>,
    ): List<DoctorOrderItem> {
        val candidatePool = if (conflictingItem.salts.any { it.atcClass == "PENICILLIN" || it.canonicalSalt == "amoxicillin" }) {
            listOf("Azithral 500", "Azithromycin 500", "Doxycycline 100", "Clarithromycin 500")
        } else if (conflictingItem.salts.any { it.atcClass == "NSAID" }) {
            listOf("Dolo 650", "Paracetamol 500")
        } else {
            listOf("Azithromycin 500", "Dolo 650", "Pantoprazole 40")
        }
        val safeList = mutableListOf<DoctorOrderItem>()
        for (name in candidatePool) {
            val resolved = drugRepo.resolveBrandBestMatch(name) ?: continue
            val candidate = buildOrderItemFromDrug(
                drug = resolved,
                freq = conflictingItem.frequencyCode,
                timing = conflictingItem.timingInstruction,
                durationDays = conflictingItem.durationDays,
                source = CaptureSource.DOCTOR_VOICE_AI,
            )
            val evaluated = safetyEngine.evaluateOrderItem(
                candidate,
                currentDraft.filter { it.localId != conflictingItem.localId },
                homeBaselineItems,
                patientDetails,
                safetyRules,
            )
            if (evaluated.safetyStatus == OrderSafetyStatus.OK) {
                safeList += evaluated
            }
        }
        return safeList.distinctBy { it.brandName }.take(3)
    }

    fun reEvaluateDraft(
        draft: List<DoctorOrderItem>,
        homeBaselineItems: List<MedicationItemEntity>,
        patientDetails: PatientWithDetails?,
        safetyRules: List<SafetyRuleRecord>,
    ): List<DoctorOrderItem> = draft.map {
        safetyEngine.evaluateOrderItem(it, draft, homeBaselineItems, patientDetails, safetyRules)
    }

    fun buildOrderItemFromDrug(
        drug: DrugWithSalts,
        freq: String,
        timing: String?,
        durationDays: Int?,
        source: CaptureSource,
    ): DoctorOrderItem = DoctorOrderItem(
        localId = UUID.randomUUID().toString(),
        refDrugId = drug.drug.drugId,
        brandName = drug.drug.brandName,
        salts = drug.salts,
        doseText = drug.salts.joinToString(" + ") { it.displayStrength },
        frequencyCode = freq,
        timingInstruction = timing,
        durationDays = durationDays,
        captureSource = source,
        isCdscoBanned = drug.drug.isCdscoBanned,
        banNotificationRef = drug.drug.banNotificationRef,
    )

    private fun formatItemReply(verb: String, item: DoctorOrderItem): String = when (item.safetyStatus) {
        OrderSafetyStatus.NOT_OK -> {
            val reason = item.alerts.firstOrNull { it.severity == "CRITICAL" }?.clinicalSummary
                ?: "Critical clinical alert"
            "Not OK. $reason Say a replacement or tap Swap."
        }
        OrderSafetyStatus.SWAP_WARNING -> {
            val homeBrand = item.alerts.firstOrNull()?.matchedHomeBrand ?: "home medicine"
            "$verb ${item.brandName}. Overlaps home $homeBrand; auto-stop enabled."
        }
        OrderSafetyStatus.CAUTION -> {
            val note = item.alerts.firstOrNull()?.title ?: "Caution"
            "$verb ${item.brandName} with caution: $note."
        }
        OrderSafetyStatus.OK -> "$verb ${item.brandName}. All checks clear."
    }
}
