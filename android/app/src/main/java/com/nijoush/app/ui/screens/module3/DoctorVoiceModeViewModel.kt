package com.nijoush.app.ui.screens.module3

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nijoush.app.data.ai.DoctorSpeechPlayer
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.local.patient.entity.ReconciliationAuditLogEntity
import com.nijoush.app.data.remote.VertexAiExpressClient
import com.nijoush.app.data.repository.DoctorVoiceCopilotRepository
import com.nijoush.app.domain.agent.NijoushAgentState
import com.nijoush.app.domain.agent.NijoushEngineMode
import com.nijoush.app.domain.agent.NijoushVoiceOrchestrator
import com.nijoush.app.domain.clinical.BaselineAuditResult
import com.nijoush.app.domain.clinical.ClinicalVerificationEngine
import com.nijoush.app.domain.clinical.DoctorOrderItem
import com.nijoush.app.domain.clinical.HomeMedDecision
import com.nijoush.app.domain.clinical.OrderSafetyStatus
import com.nijoush.app.domain.clinical.ReconciliationSummary
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.DoctorDecision
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.ProvenanceSource
import com.nijoush.app.domain.model.SafetyRuleRecord
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.domain.repository.DrugReferenceRepository
import com.nijoush.app.domain.repository.PatientRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class DoctorVoiceUiState(
    val isLoading: Boolean = true,
    val patientDetails: PatientWithDetails? = null,
    val homeBaselineItems: List<MedicationItemEntity> = emptyList(),
    val baselineAudit: BaselineAuditResult? = null,
    val safetyRules: List<SafetyRuleRecord> = emptyList(),
    val nextVersionNumber: Int = 2,
    val isOnlineMode: Boolean = true,
    val isOfflineAiReady: Boolean = false,
    val activeEngineMode: NijoushEngineMode = NijoushEngineMode.OFFLINE_RULE_ENGINE,
    val agentState: NijoushAgentState = NijoushAgentState.IDLE,
    val isMuted: Boolean = false,
    val isListening: Boolean = false,
    val isAnalyzing: Boolean = false,
    val rmsAmplitude: Float = 0f,
    val liveTranscript: String? = null,
    val copilotStatusLine: String? = null,
    val showEphemeralCaption: Boolean = false,
    val draftItems: List<DoctorOrderItem> = emptyList(),
    val homeDecisions: Map<String, HomeMedDecision> = emptyMap(),
    val reconciliationSummary: ReconciliationSummary? = null,
    val showSearchSheet: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<DrugWithSalts> = emptyList(),
    val swapTargetItem: DoctorOrderItem? = null,
    val swapAlternatives: List<DoctorOrderItem> = emptyList(),
    val verificationCandidates: List<DrugWithSalts> = emptyList(),
    val showReviewSheet: Boolean = false,
    val isSaving: Boolean = false,
)

class DoctorVoiceModeViewModel(
    private val patientId: String,
    private val patientRepository: PatientRepository,
    private val drugRepo: DrugReferenceRepository,
    private val safetyEngine: ClinicalVerificationEngine,
    private val copilotRepo: DoctorVoiceCopilotRepository,
    private val speechPlayer: DoctorSpeechPlayer? = null,
    isCloudConfigured: Boolean = true,
    private val orchestrator: NijoushVoiceOrchestrator = NijoushVoiceOrchestrator(
        drugRepo = drugRepo,
        verificationEngine = safetyEngine,
        vertexClient = VertexAiExpressClient(if (isCloudConfigured) com.nijoush.app.BuildConfig.VERTEX_AI_API_KEY else ""),
        liteRtManager = null,
    ),
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DoctorVoiceUiState(
            isOnlineMode = isCloudConfigured,
            isOfflineAiReady = orchestrator.isOfflineAudioEncoderReady(),
            activeEngineMode = orchestrator.resolveEngineMode(isCloudConfigured),
        ),
    )
    val uiState: StateFlow<DoctorVoiceUiState> = _uiState.asStateFlow()

    private val _rmsAmplitude = MutableStateFlow(0f)
    val rmsAmplitudeFlow: StateFlow<Float> = _rmsAmplitude.asStateFlow()

    private val _liveUserWords = MutableStateFlow("")
    val liveUserWordsFlow: StateFlow<String> = _liveUserWords.asStateFlow()

    private val _liveNijoushWords = MutableStateFlow("")
    val liveNijoushWordsFlow: StateFlow<String> = _liveNijoushWords.asStateFlow()

    private var searchJob: Job? = null
    private var captionFadeJob: Job? = null
    private var userStreamJob: Job? = null
    private var nijoushFadeJob: Job? = null
    private val turnMutex = Mutex()
    private val pendingTurns = AtomicInteger(0)

    init {
        loadPatientContext()
    }

    private fun loadPatientContext() {
        viewModelScope.launch {
            val details = patientRepository.getPatientWithDetails(patientId)
            val timeline = patientRepository.getPatientTimeline(patientId)
            val homeItems = timeline
                .firstOrNull { it.version.versionType == VersionType.HOME_BASELINE }
                ?.items
                ?: timeline.firstOrNull()?.items
                ?: emptyList()
            val rules = runCatching { drugRepo.getTier1SafetyRules() }.getOrDefault(emptyList())
            val nextVer = (timeline.maxOfOrNull { it.version.versionNumber } ?: 1) + 1

            val audit = orchestrator.runBaselineAudit(details, homeItems, rules)
            val initialDecisions = buildMap {
                audit.auditedHomeItems.forEach { hr ->
                    if (hr.decision != HomeMedDecision.UNDECIDED) {
                        put(hr.homeItem.itemId, hr.decision)
                    }
                }
            }
            val openingLine = audit.summaryBanner

            _uiState.update {
                it.copy(
                    isLoading = false,
                    patientDetails = details,
                    homeBaselineItems = homeItems,
                    baselineAudit = audit,
                    safetyRules = rules,
                    nextVersionNumber = nextVer,
                    homeDecisions = initialDecisions,
                    copilotStatusLine = openingLine,
                    showEphemeralCaption = openingLine != null,
                )
            }
            recomputeSummary()
            if (openingLine != null) {
                scheduleCaptionFade()
            }
        }
    }

    fun toggleOnlineMode() {
        val nextOnline = !_uiState.value.isOnlineMode
        val mode = orchestrator.resolveEngineMode(nextOnline)
        _uiState.update {
            it.copy(
                isOnlineMode = nextOnline,
                isOfflineAiReady = orchestrator.isOfflineAudioEncoderReady(),
                activeEngineMode = mode,
            )
        }
    }

    fun toggleMute() {
        val nextMute = !_uiState.value.isMuted
        if (nextMute) speechPlayer?.stop()
        _uiState.update { it.copy(isMuted = nextMute) }
    }

    fun setListeningState(listening: Boolean, rms: Float = 0f, partialText: String? = null) {
        if (listening) {
            captionFadeJob?.cancel()
            nijoushFadeJob?.cancel()
            userStreamJob?.cancel()
            speechPlayer?.stop()
            _liveNijoushWords.value = ""
        }
        _rmsAmplitude.value = rms
        if (!partialText.isNullOrBlank()) {
            _liveUserWords.value = partialText
        } else if (!listening) {
            scheduleUserWordsFade()
        }
        _uiState.update {
            it.copy(
                isListening = listening,
                agentState = if (listening) NijoushAgentState.LISTENING else NijoushAgentState.IDLE,
                liveTranscript = partialText ?: it.liveTranscript,
                showEphemeralCaption = listening || !partialText.isNullOrBlank(),
            )
        }
        if (!listening && !partialText.isNullOrBlank()) {
            scheduleCaptionFade()
        }
    }

    fun updateRms(rms: Float) {
        _rmsAmplitude.value = rms
    }

    fun processAudioRecording(audioFile: File) {
        captionFadeJob?.cancel()
        pendingTurns.incrementAndGet()
        _rmsAmplitude.value = 0f
        _uiState.update {
            it.copy(
                isListening = false,
                isAnalyzing = true,
                agentState = NijoushAgentState.PROCESSING,
                showEphemeralCaption = true,
            )
        }
        viewModelScope.launch {
            try {
                var replyToSpeak: String? = null
                var preferOnline = false
                turnMutex.withLock {
                    val state = _uiState.value
                    val turnResult = orchestrator.processAudioTurn(
                        audioFile = audioFile,
                        useOnlineMode = state.isOnlineMode,
                        patientDetails = state.patientDetails,
                        homeBaselineItems = state.homeBaselineItems,
                        safetyRules = state.safetyRules,
                        currentDraft = state.draftItems,
                        currentHomeDecisions = state.homeDecisions,
                    )

                    _uiState.update {
                        it.copy(
                            agentState = NijoushAgentState.SPEAKING,
                            isOfflineAiReady = orchestrator.isOfflineAudioEncoderReady(),
                            activeEngineMode = turnResult.engineMode,
                            liveTranscript = turnResult.transcript,
                            copilotStatusLine = turnResult.reply,
                            showEphemeralCaption = true,
                            draftItems = turnResult.updatedDraft,
                            homeDecisions = turnResult.updatedHomeDecisions,
                            swapAlternatives = turnResult.safeAlternatives.ifEmpty { it.swapAlternatives },
                            verificationCandidates = turnResult.verificationCandidates,
                        )
                    }
                    recomputeSummary()
                    replyToSpeak = turnResult.reply
                    preferOnline = turnResult.engineMode == NijoushEngineMode.ONLINE_VERTEX_AI
                    if (turnResult.transcript.isNotBlank()) {
                        streamUserWordsThenFade(turnResult.transcript)
                    }
                }
                replyToSpeak?.let { reply ->
                    speakWithWordStream(reply, preferOnline)
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(copilotStatusLine = "Unable to process order: ${t.message?.take(60) ?: "unknown error"}")
                }
            } finally {
                val stillRunning = pendingTurns.decrementAndGet() > 0
                _uiState.update {
                    it.copy(
                        isAnalyzing = stillRunning,
                        agentState = if (stillRunning) NijoushAgentState.PROCESSING else NijoushAgentState.IDLE,
                    )
                }
                if (!stillRunning) scheduleCaptionFade()
            }
        }
    }

    fun processSpokenText(spokenText: String, usedOnline: Boolean = _uiState.value.isOnlineMode) {
        if (spokenText.isBlank()) return
        captionFadeJob?.cancel()
        pendingTurns.incrementAndGet()
        _rmsAmplitude.value = 0f
        _uiState.update {
            it.copy(
                isListening = false,
                isAnalyzing = true,
                agentState = NijoushAgentState.PROCESSING,
                liveTranscript = spokenText,
                showEphemeralCaption = true,
            )
        }
        viewModelScope.launch {
            try {
                var replyToSpeak: String? = null
                var preferOnline = false
                turnMutex.withLock {
                    val state = _uiState.value
                    val turnResult = orchestrator.processTextTurn(
                        rawUtterance = spokenText,
                        useOnlineMode = usedOnline,
                        patientDetails = state.patientDetails,
                        homeBaselineItems = state.homeBaselineItems,
                        safetyRules = state.safetyRules,
                        currentDraft = state.draftItems,
                        currentHomeDecisions = state.homeDecisions,
                    )

                    _uiState.update {
                        it.copy(
                            agentState = NijoushAgentState.SPEAKING,
                            isOfflineAiReady = orchestrator.isOfflineAudioEncoderReady(),
                            activeEngineMode = turnResult.engineMode,
                            liveTranscript = turnResult.transcript,
                            copilotStatusLine = turnResult.reply,
                            showEphemeralCaption = true,
                            draftItems = turnResult.updatedDraft,
                            homeDecisions = turnResult.updatedHomeDecisions,
                            swapAlternatives = turnResult.safeAlternatives.ifEmpty { it.swapAlternatives },
                            verificationCandidates = turnResult.verificationCandidates,
                        )
                    }
                    recomputeSummary()
                    replyToSpeak = turnResult.reply
                    preferOnline = turnResult.engineMode == NijoushEngineMode.ONLINE_VERTEX_AI
                    if (turnResult.transcript.isNotBlank()) {
                        streamUserWordsThenFade(turnResult.transcript)
                    }
                }
                replyToSpeak?.let { reply ->
                    speakWithWordStream(reply, preferOnline)
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(copilotStatusLine = "Unable to process order: ${t.message?.take(60) ?: "unknown error"}")
                }
            } finally {
                val stillRunning = pendingTurns.decrementAndGet() > 0
                _uiState.update {
                    it.copy(
                        isAnalyzing = stillRunning,
                        agentState = if (stillRunning) NijoushAgentState.PROCESSING else NijoushAgentState.IDLE,
                    )
                }
                if (!stillRunning) scheduleCaptionFade()
            }
        }
    }

    fun addDrugManually(drug: DrugWithSalts, freq: String = "1-0-0") {
        val state = _uiState.value
        val item = copilotRepo.buildOrderItemFromDrug(drug, freq, null, null, CaptureSource.MANUAL_ENTRY)
        val newList = state.draftItems.filterNot { it.brandName.equals(item.brandName, ignoreCase = true) } + item
        val evaluated = copilotRepo.reEvaluateDraft(
            newList,
            state.homeBaselineItems,
            state.patientDetails,
            state.safetyRules,
        )
        val addedEval = evaluated.first { it.localId == item.localId }
        val statusMsg = when (addedEval.safetyStatus) {
            OrderSafetyStatus.NOT_OK -> addedEval.alerts.firstOrNull()?.clinicalSummary ?: "Not OK"
            OrderSafetyStatus.SWAP_WARNING -> addedEval.alerts.firstOrNull()?.title ?: "Overlaps home medicine"
            OrderSafetyStatus.CAUTION -> addedEval.alerts.firstOrNull()?.clinicalSummary ?: "Added with note"
            OrderSafetyStatus.OK -> "Added ${addedEval.brandName}. All 8 checks clear."
        }
        _uiState.update {
            it.copy(
                draftItems = evaluated,
                showSearchSheet = false,
                searchQuery = "",
                searchResults = emptyList(),
                verificationCandidates = emptyList(),
                liveTranscript = "Added ${addedEval.brandName}",
                copilotStatusLine = statusMsg,
                showEphemeralCaption = true,
            )
        }
        recomputeSummary()
        scheduleCaptionFade()
    }

    fun continueHomeMed(homeItem: MedicationItemEntity) {
        val state = _uiState.value
        val salts = safetyEngine.parseSaltsJson(homeItem.saltsJson)
        if (state.draftItems.any { it.brandName.equals(homeItem.brandName, ignoreCase = true) }) {
            setHomeDecision(homeItem.itemId, HomeMedDecision.CONTINUE)
            return
        }
        val carried = DoctorOrderItem(
            localId = UUID.randomUUID().toString(),
            refDrugId = homeItem.refDrugId,
            brandName = homeItem.brandName,
            salts = salts,
            doseText = homeItem.doseText,
            frequencyCode = homeItem.frequencyCode,
            timingInstruction = homeItem.timingInstruction,
            captureSource = CaptureSource.CARRIED_OVER,
        )
        val updated = copilotRepo.reEvaluateDraft(
            state.draftItems + carried,
            state.homeBaselineItems,
            state.patientDetails,
            state.safetyRules,
        )
        _uiState.update {
            it.copy(
                draftItems = updated,
                homeDecisions = it.homeDecisions + (homeItem.itemId to HomeMedDecision.CONTINUE),
                liveTranscript = null,
                copilotStatusLine = "Continuing ${homeItem.brandName}.",
                showEphemeralCaption = true,
            )
        }
        recomputeSummary()
        scheduleCaptionFade()
    }

    fun updateOrderSchedule(localId: String, freq: String, timing: String?, durationDays: Int?) {
        val updated = _uiState.value.draftItems.map {
            if (it.localId == localId) it.copy(frequencyCode = freq, timingInstruction = timing, durationDays = durationDays) else it
        }
        _uiState.update { it.copy(draftItems = updated) }
        recomputeSummary()
    }

    fun removeOrderItem(localId: String) {
        val state = _uiState.value
        val updated = copilotRepo.reEvaluateDraft(
            state.draftItems.filterNot { it.localId == localId },
            state.homeBaselineItems,
            state.patientDetails,
            state.safetyRules,
        )
        _uiState.update { it.copy(draftItems = updated) }
        recomputeSummary()
    }

    fun toggleAutoStopHomeSwap(localId: String) {
        val updated = _uiState.value.draftItems.map {
            if (it.localId == localId) it.copy(autoStopHomeSwap = !it.autoStopHomeSwap) else it
        }
        _uiState.update { it.copy(draftItems = updated) }
        recomputeSummary()
    }

    fun setOverrideReason(localId: String, reason: String) {
        val updated = _uiState.value.draftItems.map {
            if (it.localId == localId) it.copy(overrideReason = reason) else it
        }
        _uiState.update { it.copy(draftItems = updated) }
        recomputeSummary()
    }

    fun openSafeSwapSheet(item: DoctorOrderItem) {
        viewModelScope.launch {
            val state = _uiState.value
            val alts = copilotRepo.findSafeAlternatives(
                conflictingItem = item,
                currentDraft = state.draftItems,
                homeBaselineItems = state.homeBaselineItems,
                patientDetails = state.patientDetails,
                safetyRules = state.safetyRules,
            )
            _uiState.update { it.copy(swapTargetItem = item, swapAlternatives = alts) }
        }
    }

    fun closeSafeSwapSheet() {
        _uiState.update { it.copy(swapTargetItem = null, swapAlternatives = emptyList()) }
    }

    fun applySafeSwap(targetLocalId: String, replacement: DoctorOrderItem) {
        val state = _uiState.value
        val withoutTarget = state.draftItems.filterNot { it.localId == targetLocalId }
        val updated = copilotRepo.reEvaluateDraft(
            withoutTarget + replacement,
            state.homeBaselineItems,
            state.patientDetails,
            state.safetyRules,
        )
        _uiState.update {
            it.copy(
                draftItems = updated,
                swapTargetItem = null,
                swapAlternatives = emptyList(),
                liveTranscript = null,
                copilotStatusLine = "Swapped to ${replacement.brandName}. All 8 checks clear.",
                showEphemeralCaption = true,
            )
        }
        recomputeSummary()
        scheduleCaptionFade()
    }

    fun setHomeDecision(homeItemId: String, decision: HomeMedDecision) {
        if (decision == HomeMedDecision.CONTINUE) {
            val homeItem = _uiState.value.homeBaselineItems.firstOrNull { it.itemId == homeItemId }
            if (homeItem != null) {
                continueHomeMed(homeItem)
                return
            }
        }
        val targetHome = _uiState.value.homeBaselineItems.firstOrNull { it.itemId == homeItemId }
        val filteredDraft = if (targetHome != null) {
            _uiState.value.draftItems.filterNot { it.brandName.equals(targetHome.brandName, ignoreCase = true) }
        } else {
            _uiState.value.draftItems
        }
        _uiState.update {
            it.copy(
                draftItems = filteredDraft,
                homeDecisions = it.homeDecisions + (homeItemId to decision),
            )
        }
        recomputeSummary()
    }

    fun openSearchSheet() {
        _uiState.update { it.copy(showSearchSheet = true) }
    }

    fun closeSearchSheet() {
        _uiState.update { it.copy(showSearchSheet = false, searchQuery = "", searchResults = emptyList()) }
    }

    fun onSearchQueryChange(q: String) {
        _uiState.update { it.copy(searchQuery = q) }
        searchJob?.cancel()
        val trimmed = q.trim()
        if (trimmed.length < 2) {
            _uiState.update { it.copy(searchResults = emptyList()) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(100L)
            val hits = drugRepo.searchBrandsWithSalts(trimmed, limit = 8)
            _uiState.update { it.copy(searchResults = hits) }
        }
    }

    fun openReviewSheet() {
        recomputeSummary()
        _uiState.update { it.copy(showReviewSheet = true) }
    }

    fun closeReviewSheet() {
        _uiState.update { it.copy(showReviewSheet = false) }
    }

    private fun scheduleCaptionFade(delayMs: Long = 3_600L) {
        captionFadeJob?.cancel()
        captionFadeJob = viewModelScope.launch {
            delay(delayMs)
            if (!_uiState.value.isListening && !_uiState.value.isAnalyzing) {
                _liveUserWords.value = ""
                _liveNijoushWords.value = ""
                _uiState.update { it.copy(showEphemeralCaption = false) }
            }
        }
    }

    private fun streamUserWordsThenFade(fullTranscript: String) {
        userStreamJob?.cancel()
        val words = fullTranscript.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) {
            _liveUserWords.value = ""
            return
        }
        userStreamJob = viewModelScope.launch {
            for (i in 1..words.size) {
                _liveUserWords.value = words.take(i).joinToString(" ")
                delay(45L)
            }
            delay(1_600L)
            if (!_uiState.value.isListening) {
                _liveUserWords.value = ""
            }
        }
    }

    private fun scheduleUserWordsFade(delayMs: Long = 1_600L) {
        userStreamJob?.cancel()
        userStreamJob = viewModelScope.launch {
            delay(delayMs)
            if (!_uiState.value.isListening) {
                _liveUserWords.value = ""
            }
        }
    }

    private fun speakWithWordStream(reply: String, preferOnline: Boolean) {
        nijoushFadeJob?.cancel()
        val words = reply.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return

        _liveNijoushWords.value = ""
        if (speechPlayer == null) {
            _liveNijoushWords.value = reply
            return
        }

        speechPlayer.speak(
            text = reply,
            preferOnlineTts = preferOnline,
            isMuted = _uiState.value.isMuted,
            onWordProgress = { frac ->
                val count = kotlin.math.ceil(frac * words.size).toInt().coerceIn(1, words.size)
                _liveNijoushWords.value = words.take(count).joinToString(" ")
            },
            onFinished = {
                _liveNijoushWords.value = reply
                nijoushFadeJob = viewModelScope.launch {
                    delay(1_400L)
                    if (!_uiState.value.isListening && !_uiState.value.isAnalyzing) {
                        _liveNijoushWords.value = ""
                        _liveUserWords.value = ""
                        _uiState.update { it.copy(showEphemeralCaption = false) }
                    }
                }
            },
        )
    }

    private fun recomputeSummary() {
        val state = _uiState.value
        val summary = safetyEngine.computeReconciliationSummary(
            draftItems = state.draftItems,
            homeBaselineItems = state.homeBaselineItems,
            patientDetails = state.patientDetails,
            safetyRules = state.safetyRules,
            homeDecisions = state.homeDecisions,
        )
        _uiState.update {
            it.copy(
                draftItems = summary.evaluatedDraftItems,
                reconciliationSummary = summary,
            )
        }
    }

    fun approveAndSaveOrder(
        clinicianName: String = "Resident Doctor",
        onSaved: () -> Unit,
    ) {
        val state = _uiState.value
        val summary = state.reconciliationSummary ?: return
        if (!summary.canApproveOrder || state.isSaving) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }

            val itemDrafts = buildList {
                summary.evaluatedDraftItems.forEach { d ->
                    add(
                        MedicationItemDraft(
                            refDrugId = d.refDrugId,
                            brandName = d.brandName,
                            salts = d.salts,
                            doseText = d.doseText,
                            frequencyCode = d.frequencyCode,
                            timingInstruction = d.timingInstruction,
                            durationDays = d.durationDays,
                            clinicalStatus = if (d.captureSource == CaptureSource.CARRIED_OVER) {
                                MedicationClinicalStatus.ACTIVE
                            } else {
                                MedicationClinicalStatus.NEW
                            },
                            captureSource = d.captureSource,
                            humanVerified = true,
                            changeReason = d.overrideReason,
                        ),
                    )
                }
                summary.homeMedReviews.forEach { hr ->
                    val status = when {
                        hr.isAutoStoppedBySwap || hr.decision == HomeMedDecision.STOP -> MedicationClinicalStatus.STOPPED
                        hr.decision == HomeMedDecision.HOLD -> MedicationClinicalStatus.HELD
                        else -> null
                    }
                    if (status != null) {
                        add(
                            MedicationItemDraft(
                                logicalDrugGroupId = hr.homeItem.logicalDrugGroupId,
                                refDrugId = hr.homeItem.refDrugId,
                                brandName = hr.homeItem.brandName,
                                salts = hr.salts,
                                doseText = hr.homeItem.doseText,
                                frequencyCode = hr.homeItem.frequencyCode,
                                timingInstruction = hr.homeItem.timingInstruction,
                                clinicalStatus = status,
                                captureSource = CaptureSource.CARRIED_OVER,
                                humanVerified = true,
                                changeReason = hr.swappedByBrand?.let { "Replaced by $it" }
                                    ?: hr.alerts.firstOrNull()?.title,
                            ),
                        )
                    }
                }
            }

            val savedVersion = patientRepository.commitNewMedicationVersion(
                patientId = patientId,
                versionType = VersionType.DOCTOR_VOICE_ORDER,
                status = VersionStatus.SIGNED_FINAL,
                createdByRole = ClinicianRole.DOCTOR,
                clinicianName = clinicianName,
                summaryNote = "Reconciled order (${summary.evaluatedDraftItems.size} active, 8/8 verified)",
                items = itemDrafts,
            )

            val now = System.currentTimeMillis()
            val auditLogs = buildList {
                summary.evaluatedDraftItems.forEach { item ->
                    item.alerts.forEach { alert ->
                        add(
                            ReconciliationAuditLogEntity(
                                auditId = UUID.randomUUID().toString(),
                                patientId = patientId,
                                versionId = savedVersion.versionId,
                                conflictType = alert.conflictType,
                                provenanceSource = alert.provenanceSource,
                                ruleOrSourceId = alert.ruleOrSourceId,
                                clinicalSummary = alert.clinicalSummary,
                                doctorDecision = when {
                                    !item.overrideReason.isNullOrBlank() -> DoctorDecision.OVERRIDDEN_WITH_REASON
                                    alert.conflictType == ConflictType.BRAND_SWAP || alert.conflictType == ConflictType.FDC_SPLIT -> DoctorDecision.SWAPPED
                                    else -> DoctorDecision.ACCEPTED_STOP
                                },
                                overrideReason = item.overrideReason,
                                decidedAt = now,
                            ),
                        )
                    }
                }
                summary.homeMedReviews.forEach { hr ->
                    if (hr.alerts.isNotEmpty() || hr.isOmittedFromDraft) {
                        val decision = when (hr.decision) {
                            HomeMedDecision.STOP -> DoctorDecision.ACCEPTED_STOP
                            HomeMedDecision.HOLD -> DoctorDecision.KEPT_HELD
                            HomeMedDecision.CONTINUE -> DoctorDecision.RESTARTED
                            HomeMedDecision.UNDECIDED -> DoctorDecision.KEPT_HELD
                        }
                        val firstAlert = hr.alerts.firstOrNull()
                        add(
                            ReconciliationAuditLogEntity(
                                auditId = UUID.randomUUID().toString(),
                                patientId = patientId,
                                versionId = savedVersion.versionId,
                                conflictType = firstAlert?.conflictType ?: ConflictType.OMITTED_HOME_MED,
                                provenanceSource = firstAlert?.provenanceSource ?: ProvenanceSource.SQLITE_DRUG_DB,
                                ruleOrSourceId = firstAlert?.ruleOrSourceId ?: "RULE_OMITTED_HOME_MED",
                                clinicalSummary = firstAlert?.clinicalSummary ?: "Home ${hr.homeItem.brandName} decision: ${hr.decision.name}",
                                doctorDecision = decision,
                                overrideReason = null,
                                decidedAt = now,
                            ),
                        )
                    }
                }
            }
            patientRepository.recordAuditLogs(auditLogs)

            _uiState.update { it.copy(isSaving = false, showReviewSheet = false) }
            onSaved()
        }
    }

    class Factory(
        private val patientId: String,
        private val patientRepository: PatientRepository,
        private val drugRepo: DrugReferenceRepository,
        private val safetyEngine: ClinicalVerificationEngine,
        private val copilotRepo: DoctorVoiceCopilotRepository,
        private val speechPlayer: DoctorSpeechPlayer?,
        private val isCloudConfigured: Boolean,
        private val orchestrator: NijoushVoiceOrchestrator,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DoctorVoiceModeViewModel(
                patientId = patientId,
                patientRepository = patientRepository,
                drugRepo = drugRepo,
                safetyEngine = safetyEngine,
                copilotRepo = copilotRepo,
                speechPlayer = speechPlayer,
                isCloudConfigured = isCloudConfigured,
                orchestrator = orchestrator,
            ) as T
    }
}
