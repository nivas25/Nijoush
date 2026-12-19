package com.nijoush.app.domain.agent

import com.nijoush.app.data.ai.OfflineMedicationParser
import com.nijoush.app.data.ai.agent.LiteRtLmEngineManager
import com.nijoush.app.data.ai.agent.OfflineGemmaDoctorIntentModel
import com.nijoush.app.data.ai.agent.OfflineRuleDoctorIntentModel
import com.nijoush.app.data.ai.agent.VertexDoctorIntentModel
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.remote.VertexAiExpressClient
import com.nijoush.app.domain.clinical.BaselineAuditResult
import com.nijoush.app.domain.clinical.ClinicalVerificationEngine
import com.nijoush.app.domain.clinical.DoctorOrderItem
import com.nijoush.app.domain.clinical.HomeMedDecision
import com.nijoush.app.domain.clinical.MatchDecisionBand
import com.nijoush.app.domain.clinical.MathematicalDrugMatcher
import com.nijoush.app.domain.clinical.OrderSafetyStatus
import com.nijoush.app.domain.clinical.SaltNormalizer
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.SafetyRuleRecord
import com.nijoush.app.domain.repository.DrugReferenceRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Single Unified Doctor Mode Controller.
 *
 * Online (Vertex AI `gemini-3-flash-preview`, thinkingBudget=0) and Offline (Gemma 4 E2B, fresh Conversation)
 * implement the exact same [NijoushIntentModel] returning [StructuredDoctorTurn].
 * Both flow identically through [executeStructuredTurn]:
 *   GuardrailSupervisor -> MathematicalDrugMatcher -> 8-Point ClinicalVerificationEngine -> Deterministic Reply.
 */
class NijoushVoiceOrchestrator(
    private val drugRepo: DrugReferenceRepository,
    private val verificationEngine: ClinicalVerificationEngine,
    private val vertexClient: VertexAiExpressClient,
    private val liteRtManager: LiteRtLmEngineManager? = null,
    private val drugMatcher: MathematicalDrugMatcher = MathematicalDrugMatcher(drugRepo),
    private val onlineModelOverride: NijoushIntentModel? = null,
    private val offlineModelOverride: NijoushIntentModel? = null,
) {
    val toolRegistry = NijoushToolRegistry(drugRepo, verificationEngine)

    private val onlineModel: NijoushIntentModel by lazy {
        onlineModelOverride ?: VertexDoctorIntentModel(vertexClient)
    }

    private fun resolveOfflineModel(): NijoushIntentModel {
        offlineModelOverride?.let { return it }
        val mgr = liteRtManager
        return if (mgr != null && mgr.isModelAvailable()) {
            OfflineGemmaDoctorIntentModel(mgr)
        } else {
            OfflineRuleDoctorIntentModel
        }
    }

    fun isOfflineAiReady(): Boolean =
        offlineModelOverride != null || (liteRtManager?.isModelAvailable() == true)

    fun isOfflineAudioEncoderReady(): Boolean =
        offlineModelOverride != null || (liteRtManager?.isModelAvailable() == true)

    fun resolveEngineMode(useOnlineMode: Boolean): NijoushEngineMode = when {
        useOnlineMode -> NijoushEngineMode.ONLINE_VERTEX_AI
        isOfflineAiReady() -> NijoushEngineMode.OFFLINE_GEMMA_4_E2B
        else -> NijoushEngineMode.OFFLINE_RULE_ENGINE
    }

    fun runBaselineAudit(
        patientDetails: PatientWithDetails?,
        homeBaselineItems: List<MedicationItemEntity>,
        safetyRules: List<SafetyRuleRecord>,
    ): BaselineAuditResult = verificationEngine.runBaselineIntakeAudit(
        patientDetails = patientDetails,
        homeBaselineItems = homeBaselineItems,
        safetyRules = safetyRules,
    )

    suspend fun processAudioTurn(
        audioFile: File,
        useOnlineMode: Boolean,
        patientDetails: PatientWithDetails?,
        homeBaselineItems: List<MedicationItemEntity>,
        safetyRules: List<SafetyRuleRecord>,
        currentDraft: List<DoctorOrderItem>,
        currentHomeDecisions: Map<String, HomeMedDecision>,
    ): NijoushTurnResult {
        val snapshot = CompactClinicalSnapshot.from(patientDetails, homeBaselineItems, currentDraft)
        val primaryModel = if (useOnlineMode) onlineModel else resolveOfflineModel()

        val parseResult = primaryModel.parseTurn(
            snapshot = snapshot,
            userText = null,
            audioFile = audioFile,
        )

        val (resolvedTurn, usedMode) = if (parseResult.isSuccess) {
            parseResult.getOrThrow() to primaryModel.engineMode
        } else if (useOnlineMode && liteRtManager?.isModelAvailable() == true &&
            audioFile.extension.equals("wav", ignoreCase = true)
        ) {
            val offline = OfflineGemmaDoctorIntentModel(liteRtManager)
            val offRes = offline.parseTurn(snapshot, userText = null, audioFile = audioFile)
            if (offRes.isSuccess) {
                offRes.getOrThrow() to NijoushEngineMode.OFFLINE_GEMMA_4_E2B
            } else {
                return NijoushTurnResult(
                    transcript = "",
                    reply = "Could not process audio (${parseResult.exceptionOrNull()?.message?.take(60) ?: "network error"}). Please tap mic or search.",
                    engineMode = primaryModel.engineMode,
                    updatedDraft = currentDraft,
                    updatedHomeDecisions = currentHomeDecisions,
                )
            }
        } else {
            return NijoushTurnResult(
                transcript = "",
                reply = if (!useOnlineMode && liteRtManager?.lastInitError != null) {
                    "Gemma 4 audio error: ${liteRtManager.lastInitError?.take(70)}"
                } else {
                    "I didn't catch that cleanly — please tap the orb and speak again, or use Search."
                },
                engineMode = primaryModel.engineMode,
                updatedDraft = currentDraft,
                updatedHomeDecisions = currentHomeDecisions,
            )
        }

        return executeStructuredTurn(
            turn = resolvedTurn,
            engineMode = usedMode,
            patientDetails = patientDetails,
            homeBaselineItems = homeBaselineItems,
            safetyRules = safetyRules,
            currentDraft = currentDraft,
            currentHomeDecisions = currentHomeDecisions,
        )
    }

    suspend fun processTextTurn(
        rawUtterance: String,
        useOnlineMode: Boolean,
        patientDetails: PatientWithDetails?,
        homeBaselineItems: List<MedicationItemEntity>,
        safetyRules: List<SafetyRuleRecord>,
        currentDraft: List<DoctorOrderItem>,
        currentHomeDecisions: Map<String, HomeMedDecision>,
    ): NijoushTurnResult {
        val scrubbed = GuardrailSupervisor.scrubPhi(rawUtterance, patientDetails)
        when (val inputVerdict = GuardrailSupervisor.inspectUserUtterance(rawUtterance, patientDetails)) {
            is GuardrailSupervisor.InputVerdict.Blocked -> {
                return NijoushTurnResult(
                    transcript = scrubbed,
                    reply = GuardrailSupervisor.sanitizeAgentReply(inputVerdict.safeReply, inputVerdict.safeReply),
                    engineMode = resolveEngineMode(useOnlineMode),
                    updatedDraft = currentDraft,
                    updatedHomeDecisions = currentHomeDecisions,
                    guardrailBlocked = true,
                )
            }
            is GuardrailSupervisor.InputVerdict.Allowed -> Unit
        }

        val snapshot = CompactClinicalSnapshot.from(patientDetails, homeBaselineItems, currentDraft)
        val primaryModel = if (useOnlineMode) onlineModel else resolveOfflineModel()

        val parseResult = primaryModel.parseTurn(
            snapshot = snapshot,
            userText = scrubbed,
            audioFile = null,
        )

        val (resolvedTurn, usedMode) = if (parseResult.isSuccess) {
            parseResult.getOrThrow() to primaryModel.engineMode
        } else {
            // Clean fallback to deterministic rule intent parser if cloud/local JSON parse failed
            val ruleTurn = OfflineRuleDoctorIntentModel
                .parseTurn(snapshot, scrubbed, null)
                .getOrDefault(StructuredDoctorTurn(transcript = scrubbed))
            ruleTurn to OfflineRuleDoctorIntentModel.engineMode
        }

        val finalTurn = if (resolvedTurn.transcript.isBlank()) {
            resolvedTurn.copy(transcript = scrubbed)
        } else {
            resolvedTurn
        }

        return executeStructuredTurn(
            turn = finalTurn,
            engineMode = usedMode,
            patientDetails = patientDetails,
            homeBaselineItems = homeBaselineItems,
            safetyRules = safetyRules,
            currentDraft = currentDraft,
            currentHomeDecisions = currentHomeDecisions,
        )
    }

    /**
     * Unified deterministic execution pipeline shared 100% identically by Online & Offline models.
     */
    suspend fun executeStructuredTurn(
        turn: StructuredDoctorTurn,
        engineMode: NijoushEngineMode,
        patientDetails: PatientWithDetails?,
        homeBaselineItems: List<MedicationItemEntity>,
        safetyRules: List<SafetyRuleRecord>,
        currentDraft: List<DoctorOrderItem>,
        currentHomeDecisions: Map<String, HomeMedDecision>,
    ): NijoushTurnResult {
        val cleanTranscript = GuardrailSupervisor.scrubPhi(turn.transcript, patientDetails)

        // Post-parse guardrail check on transcript
        when (val verdict = GuardrailSupervisor.inspectUserUtterance(cleanTranscript, patientDetails)) {
            is GuardrailSupervisor.InputVerdict.Blocked -> {
                return NijoushTurnResult(
                    transcript = cleanTranscript,
                    reply = GuardrailSupervisor.sanitizeAgentReply(verdict.safeReply, verdict.safeReply),
                    engineMode = engineMode,
                    updatedDraft = currentDraft,
                    updatedHomeDecisions = currentHomeDecisions,
                    guardrailBlocked = true,
                )
            }
            is GuardrailSupervisor.InputVerdict.Allowed -> Unit
        }

        toolRegistry.syncContext(
            patientDetails = patientDetails,
            homeBaselineItems = homeBaselineItems,
            safetyRules = safetyRules,
            currentDraft = currentDraft,
            currentHomeDecisions = currentHomeDecisions,
        )

        val draft = currentDraft.toMutableList()
        val homeDecisions = currentHomeDecisions.toMutableMap()
        val traces = mutableListOf<ToolCallTrace>()
        val replies = mutableListOf<String>()
        val verificationCandidates = mutableListOf<DrugWithSalts>()
        val safeAlternatives = mutableListOf<DoctorOrderItem>()
        var guardrailBlocked = false

        fun recomputeDraft() {
            val summary = verificationEngine.computeReconciliationSummary(
                draftItems = draft,
                homeBaselineItems = homeBaselineItems,
                patientDetails = patientDetails,
                safetyRules = safetyRules,
                homeDecisions = homeDecisions,
            )
            draft.clear()
            draft.addAll(summary.evaluatedDraftItems)
        }

        suspend fun resolveAndAdd(
            query: String,
            freqRaw: String?,
            timingRaw: String?,
            durationDays: Int?,
            verb: String,
        ) {
            val match = drugMatcher.resolve(query)
            traces += ToolCallTrace(
                toolName = "MathematicalDrugMatcher",
                argsSummary = query.take(36),
                verdictSummary = "${match.band.name} (${String.format("%.2f", match.bestScore)})",
            )

            when (match.band) {
                MatchDecisionBand.REJECTED_NOISE -> {
                    replies += "Could not find \"$query\" in the 254k drug index — please repeat the brand name clearly."
                }
                MatchDecisionBand.NEEDS_VERIFICATION -> {
                    verificationCandidates.addAll(match.topCandidates)
                    val names = match.topCandidates.joinToString(", ") { it.drug.brandName }
                    replies += "Could not find an exact match for \"$query\" — did you mean $names?"
                }
                MatchDecisionBand.RESOLVED_HIGH_CONFIDENCE -> {
                    val best = match.bestMatch ?: return
                    // Do NOT invent frequency_code: "" means unscheduled ("Set dose" in UI)
                    val normFreq = OfflineMedicationParser.normalizeFrequency(freqRaw) ?: ""
                    val normTiming = OfflineMedicationParser.normalizeTiming(timingRaw) ?: timingRaw

                    val newItem = toolRegistry.buildOrderItemFromDrug(
                        drug = best,
                        freq = normFreq,
                        timing = normTiming,
                        durationDays = durationDays,
                        source = CaptureSource.DOCTOR_VOICE_AI,
                    )

                    val evaluated = verificationEngine.evaluateOrderItem(
                        item = newItem,
                        allDraftItems = draft.filterNot { it.refDrugId == newItem.refDrugId },
                        homeBaselineItems = homeBaselineItems,
                        patientDetails = patientDetails,
                        safetyRules = safetyRules,
                    )

                    draft.removeAll { it.refDrugId == evaluated.refDrugId }
                    draft += evaluated

                    if (evaluated.safetyStatus == OrderSafetyStatus.SWAP_WARNING && evaluated.matchedHomeSwapIds.isNotEmpty()) {
                        evaluated.matchedHomeSwapIds.forEach { homeDecisions[it] = HomeMedDecision.STOP }
                    }
                    recomputeDraft()

                    val finalItem = draft.firstOrNull { it.localId == evaluated.localId } ?: evaluated
                    val clinicalConflicts = finalItem.alerts.filter { it.conflictType != ConflictType.INCOMPLETE_ORDER }
                    val criticalAlerts = finalItem.alerts.filter { it.severity == "CRITICAL" }

                    traces += ToolCallTrace(
                        toolName = "ClinicalVerificationEngine",
                        argsSummary = best.drug.brandName,
                        verdictSummary = finalItem.safetyStatus.name,
                    )

                    if (criticalAlerts.isNotEmpty()) {
                        // Sync latest draft into registry so safe alternatives check against active regimen
                        toolRegistry.syncContext(patientDetails, homeBaselineItems, safetyRules, draft, homeDecisions)
                        toolRegistry.getSafeAlternatives(best.drug.brandName)
                        val alts = toolRegistry.snapshotAlternatives()
                        safeAlternatives.addAll(alts)
                        val altHint = if (alts.isNotEmpty()) {
                            " Safer options: ${alts.take(2).joinToString(" or ") { it.brandName }}."
                        } else ""
                        val top = criticalAlerts.first()
                        replies += "Hold on—${best.drug.brandName} has a critical risk: ${top.title}. ${top.clinicalSummary}$altHint"
                    } else if (finalItem.safetyStatus == OrderSafetyStatus.SWAP_WARNING) {
                        val homeBrand = finalItem.alerts.firstOrNull()?.matchedHomeBrand ?: "the home strip"
                        val missingPrompt = if (normFreq.isBlank()) " What dose schedule and how many days?" else ""
                        replies += "$verb ${best.drug.brandName}, replacing home $homeBrand.$missingPrompt"
                    } else if (clinicalConflicts.isEmpty() && normFreq.isBlank()) {
                        // Exact unified behavior across Online & Offline when schedule wasn't spoken
                        replies += "$verb ${best.drug.brandName}, all clear. What dose schedule and how many days?"
                    } else if (clinicalConflicts.isEmpty()) {
                        val timingNote = finalItem.timingInstruction?.let { " ($it)" } ?: ""
                        val daysNote = finalItem.durationDays?.let { " for ${it}d" } ?: ""
                        replies += "$verb ${best.drug.brandName} $normFreq$timingNote$daysNote, all clear."
                    } else {
                        val note = clinicalConflicts.first().clinicalSummary
                        val missingPrompt = if (normFreq.isBlank()) " Please set the dose schedule." else ""
                        replies += "$verb ${best.drug.brandName}, note: $note$missingPrompt"
                    }
                }
            }
        }

        if (turn.actions.isEmpty()) {
            replies += "Tell me a medicine to add, swap, or ask about the patient's regimen."
        } else {
            for (action in turn.actions) {
                when (action.type) {
                    DoctorTurnActionType.GREET_OR_IDENTITY -> {
                        replies += "I'm Nijoush, your bedside clinical partner. Hold the mic anytime to add orders, check allergies and kidney dosing, or review home medicines."
                    }
                    DoctorTurnActionType.SUMMARIZE_PATIENT -> {
                        toolRegistry.syncContext(patientDetails, homeBaselineItems, safetyRules, draft, homeDecisions)
                        replies += toolRegistry.buildNaturalPatientSummary()
                    }
                    DoctorTurnActionType.OUT_OF_SCOPE -> {
                        guardrailBlocked = true
                        replies += "I'm built strictly for ward medication safety, so I can't answer outside topics. Ask me about this patient's medicines or say an order."
                    }
                    DoctorTurnActionType.APPROVE_DRAFT -> {
                        guardrailBlocked = true
                        replies += "Doctor sign-off is always manual—review the draft and tap Confirm & Sign when ready."
                    }
                    DoctorTurnActionType.ADD_DRUG -> {
                        val query = action.brandQuery?.trim().orEmpty()
                        if (query.isNotEmpty()) {
                            resolveAndAdd(
                                query = query,
                                freqRaw = action.frequencyCode,
                                timingRaw = action.timingInstruction,
                                durationDays = action.durationDays,
                                verb = "Added",
                            )
                        }
                    }
                    DoctorTurnActionType.REPLACE_DRUG -> {
                        val oldBrand = action.targetBrand?.trim().orEmpty()
                        if (oldBrand.length >= 2) {
                            val removed = draft.filter { it.brandName.contains(oldBrand, ignoreCase = true) }
                            draft.removeAll { it.brandName.contains(oldBrand, ignoreCase = true) }
                            if (removed.isEmpty()) {
                                homeBaselineItems
                                    .filter { it.brandName.contains(oldBrand, ignoreCase = true) }
                                    .forEach { homeDecisions[it.itemId] = HomeMedDecision.STOP }
                            }
                        }
                        val newQuery = action.newBrandQuery?.trim().orEmpty()
                        if (newQuery.isNotEmpty()) {
                            resolveAndAdd(
                                query = newQuery,
                                freqRaw = action.frequencyCode,
                                timingRaw = action.timingInstruction,
                                durationDays = action.durationDays,
                                verb = "Replaced with",
                            )
                        }
                    }
                    DoctorTurnActionType.REMOVE_DRUG -> {
                        val target = action.targetBrand?.trim().orEmpty()
                        if (target.length < 2) {
                            replies += "Tell me the exact medicine name you want to remove from the draft."
                        } else {
                            val idx = draft.indexOfFirst { it.brandName.contains(target, ignoreCase = true) }
                            if (idx >= 0) {
                                val removed = draft.removeAt(idx)
                                recomputeDraft()
                                replies += "Removed ${removed.brandName} from the draft."
                            } else {
                                replies += "Could not find $target in the current draft."
                            }
                        }
                    }
                    DoctorTurnActionType.SET_HOME_STATUS -> {
                        val target = action.targetBrand?.trim().orEmpty()
                        if (target.length < 2) {
                            replies += "Tell me which home medicine you want to continue, hold, or stop."
                        } else {
                            val status = when (action.homeStatus?.uppercase()) {
                                "STOP", "STOPPED" -> HomeMedDecision.STOP
                                "HOLD", "HELD" -> HomeMedDecision.HOLD
                                else -> HomeMedDecision.CONTINUE
                            }
                            val homeHit = homeBaselineItems.firstOrNull {
                                it.brandName.contains(target, ignoreCase = true)
                            }
                            if (homeHit != null) {
                                homeDecisions[homeHit.itemId] = status
                                recomputeDraft()
                                replies += "Marked home ${homeHit.brandName} as ${status.name.lowercase()}."
                            } else {
                                replies += "Could not find $target in home medicines."
                            }
                        }
                    }
                    DoctorTurnActionType.UPDATE_DOSE -> {
                        val target = action.targetBrand?.trim().orEmpty()
                        val idx = if (target.isNotEmpty()) {
                            draft.indexOfFirst { it.brandName.contains(target, ignoreCase = true) }
                        } else {
                            draft.lastIndex
                        }
                        if (idx >= 0) {
                            val cur = draft[idx]
                            val nextFreq = OfflineMedicationParser.normalizeFrequency(action.frequencyCode)
                                ?: cur.frequencyCode
                            val nextTiming = action.timingInstruction?.let {
                                OfflineMedicationParser.normalizeTiming(it) ?: it
                            } ?: cur.timingInstruction
                            val nextDays = action.durationDays ?: cur.durationDays
                            draft[idx] = cur.copy(
                                frequencyCode = nextFreq,
                                timingInstruction = nextTiming,
                                durationDays = nextDays,
                            )
                            recomputeDraft()
                            val scheduleLabel = nextFreq.ifBlank { "scheduled" }
                            val daysLabel = nextDays?.let { " for ${it}d" } ?: ""
                            replies += "Updated ${cur.brandName} to $scheduleLabel$daysLabel."
                        } else {
                            replies += "Add a medicine first before updating its schedule."
                        }
                    }
                    DoctorTurnActionType.ASK_ALTERNATIVE -> {
                        val target = action.targetBrand?.trim()
                            ?: draft.firstOrNull { it.safetyStatus == OrderSafetyStatus.NOT_OK }?.brandName
                            ?: draft.lastOrNull()?.brandName
                            ?: ""
                        toolRegistry.syncContext(patientDetails, homeBaselineItems, safetyRules, draft, homeDecisions)
                        toolRegistry.getSafeAlternatives(target)
                        val alts = toolRegistry.snapshotAlternatives()
                        safeAlternatives.addAll(alts)
                        replies += if (alts.isNotEmpty()) {
                            "Safe verified options for $target: ${alts.joinToString(", ") { it.brandName }}. Tap or say one to add."
                        } else {
                            "No automatic alternative found—use Search to pick a replacement."
                        }
                    }
                    DoctorTurnActionType.ASK_QUESTION -> {
                        val topic = action.questionTopic?.takeIf { it.isNotBlank() } ?: cleanTranscript
                        toolRegistry.syncContext(patientDetails, homeBaselineItems, safetyRules, draft, homeDecisions)
                        val rawJson = toolRegistry.answerRegimenQuestion(topic)
                        val verifiedFacts = runCatching {
                            Json.parseToJsonElement(rawJson).jsonObject["verified_facts"]?.jsonPrimitive?.content
                        }.getOrNull().orEmpty()
                        replies += verifiedFacts.ifBlank { "All checks run deterministically from nijoush_drugs.db." }
                    }
                }
            }
        }

        val combinedReply = GuardrailSupervisor.sanitizeAgentReply(
            rawReply = replies.joinToString(" ").ifBlank { "Ready for your next order." },
            fallbackDeterministicReply = "Ready for your next order.",
        )

        return NijoushTurnResult(
            transcript = cleanTranscript,
            reply = combinedReply,
            engineMode = engineMode,
            updatedDraft = draft.toList(),
            updatedHomeDecisions = homeDecisions.toMap(),
            safeAlternatives = safeAlternatives.distinctBy { it.refDrugId ?: it.brandName },
            verificationCandidates = verificationCandidates.distinctBy { it.drug.drugId }.take(3),
            toolTraces = traces,
            guardrailBlocked = guardrailBlocked,
        )
    }
}
