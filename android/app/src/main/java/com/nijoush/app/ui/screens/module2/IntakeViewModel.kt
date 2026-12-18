package com.nijoush.app.ui.screens.module2

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nijoush.app.data.local.patient.entity.PatientEntity
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.DrugWithSalts
import com.nijoush.app.domain.model.ExtractionMode
import com.nijoush.app.domain.model.GroundedIntakeMedicine
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.domain.repository.DrugReferenceRepository
import com.nijoush.app.domain.repository.IntakeExtractionRepository
import com.nijoush.app.domain.repository.PatientRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class IntakeUiState(
    val patient: PatientEntity? = null,
    val isExtracting: Boolean = false,
    val isOnlineMode: Boolean = true,
    val extractionMode: ExtractionMode = ExtractionMode.VERTEX_AI,
    val fallbackNotice: String? = null,
    val voiceTranscript: String? = null,
    val voiceLanguage: String? = null,
    val medicines: List<GroundedIntakeMedicine> = emptyList(),
    val manualSearchQuery: String = "",
    val manualSearchResults: List<DrugWithSalts> = emptyList(),
    val verifyingMedicine: GroundedIntakeMedicine? = null,
    val verifySheetSearchResults: List<DrugWithSalts> = emptyList(),
    val isSaving: Boolean = false,
) {
    val unverifiedCount: Int
        get() = medicines.count { it.requiresVerification && !it.humanVerified }

    val canSaveBaseline: Boolean
        get() = medicines.isNotEmpty() && unverifiedCount == 0 && !isSaving
}

class IntakeViewModel(
    private val patientId: String,
    private val patientRepository: PatientRepository,
    private val drugRepo: DrugReferenceRepository,
    private val extractionRepo: IntakeExtractionRepository,
    private val isCloudConfigured: Boolean = true,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        IntakeUiState(
            isOnlineMode = isCloudConfigured,
            extractionMode = if (isCloudConfigured) ExtractionMode.VERTEX_AI else ExtractionMode.OFFLINE_GEMMA_4_E2B,
        ),
    )
    val uiState: StateFlow<IntakeUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            val details = patientRepository.getPatientWithDetails(patientId)
            _uiState.update { it.copy(patient = details?.patient) }
        }
    }

    fun toggleOnlineMode() {
        val nextOnline = !_uiState.value.isOnlineMode && isCloudConfigured
        _uiState.update {
            it.copy(
                isOnlineMode = nextOnline,
                extractionMode = if (nextOnline) ExtractionMode.VERTEX_AI else ExtractionMode.OFFLINE_GEMMA_4_E2B,
                fallbackNotice = null,
            )
        }
    }

    fun extractFromImages(uris: List<Uri>, source: CaptureSource) {
        if (uris.isEmpty()) return
        val preferOnline = _uiState.value.isOnlineMode
        viewModelScope.launch {
            _uiState.update { it.copy(isExtracting = true, fallbackNotice = null) }
            val result = extractionRepo.extractFromImageUris(uris, source, preferOnline = preferOnline)
            _uiState.update { state ->
                state.copy(
                    isExtracting = false,
                    extractionMode = result.mode,
                    fallbackNotice = when {
                        result.isRejected -> result.rejectionReason ?: "Image could not be verified — please retake cleanly."
                        result.mode == ExtractionMode.OFFLINE_FALLBACK ->
                            result.fallbackReason ?: "Offline · Basic OCR used"
                        else -> result.fallbackReason
                    },
                    medicines = state.medicines + result.medicines,
                )
            }
        }
    }

    fun extractFromAudioFile(audioFile: File, onNeedsOfflineSpeech: () -> Unit) {
        val preferOnline = _uiState.value.isOnlineMode
        viewModelScope.launch {
            _uiState.update { it.copy(isExtracting = true, fallbackNotice = null) }
            val result = extractionRepo.extractFromAudioFile(audioFile, preferOnline = preferOnline)
            if (result.mode == ExtractionMode.OFFLINE_FALLBACK && result.medicines.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        extractionMode = ExtractionMode.OFFLINE_FALLBACK,
                        fallbackNotice = result.fallbackReason ?: "Offline · Basic OCR (speak again)",
                    )
                }
                onNeedsOfflineSpeech()
            } else {
                _uiState.update { state ->
                    state.copy(
                        isExtracting = false,
                        extractionMode = result.mode,
                        voiceTranscript = result.transcript,
                        voiceLanguage = result.detectedLanguage,
                        fallbackNotice = result.fallbackReason,
                        medicines = state.medicines + result.medicines,
                    )
                }
            }
        }
    }

    fun extractFromOfflineSpeechText(transcript: String) {
        if (transcript.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isExtracting = true) }
            val result = extractionRepo.extractFromOfflineTranscript(transcript)
            _uiState.update { state ->
                state.copy(
                    isExtracting = false,
                    extractionMode = ExtractionMode.OFFLINE_FALLBACK,
                    voiceTranscript = result.transcript,
                    fallbackNotice = "Offline speech transcript parsed locally",
                    medicines = state.medicines + result.medicines,
                )
            }
        }
    }

    fun onManualSearchQueryChange(query: String) {
        _uiState.update { it.copy(manualSearchQuery = query) }
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _uiState.update { it.copy(manualSearchResults = emptyList()) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(120L)
            val hits = drugRepo.searchBrandsWithSalts(trimmed, limit = 8)
            _uiState.update { it.copy(manualSearchResults = hits) }
        }
    }

    fun addManualDrug(drug: DrugWithSalts) {
        viewModelScope.launch {
            val grounded = extractionRepo.groundManualBrandSelection(drug.drug.drugId) ?: return@launch
            _uiState.update { state ->
                state.copy(
                    medicines = state.medicines + grounded,
                    manualSearchQuery = "",
                    manualSearchResults = emptyList(),
                )
            }
        }
    }

    fun updateFrequency(localId: String, freq: String) {
        _uiState.update { state ->
            state.copy(
                medicines = state.medicines.map {
                    if (it.localId == localId) it.copy(frequencyCode = freq) else it
                },
            )
        }
    }

    fun updateTiming(localId: String, timing: String?) {
        _uiState.update { state ->
            state.copy(
                medicines = state.medicines.map {
                    if (it.localId == localId) it.copy(timingInstruction = timing) else it
                },
            )
        }
    }

    fun toggleTakingAsPrescribed(localId: String) {
        _uiState.update { state ->
            state.copy(
                medicines = state.medicines.map {
                    if (it.localId == localId) it.copy(takingAsPrescribed = !it.takingAsPrescribed) else it
                },
            )
        }
    }

    fun removeMedicine(localId: String) {
        _uiState.update { state ->
            state.copy(medicines = state.medicines.filterNot { it.localId == localId })
        }
    }

    fun openVerificationSheet(med: GroundedIntakeMedicine) {
        _uiState.update {
            it.copy(
                verifyingMedicine = med,
                verifySheetSearchResults = med.candidateMatches,
            )
        }
    }

    fun closeVerificationSheet() {
        _uiState.update { it.copy(verifyingMedicine = null, verifySheetSearchResults = emptyList()) }
    }

    fun searchInVerificationSheet(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _uiState.update {
                it.copy(verifySheetSearchResults = it.verifyingMedicine?.candidateMatches.orEmpty())
            }
            return
        }
        viewModelScope.launch {
            val hits = drugRepo.searchBrandsWithSalts(trimmed, limit = 6)
            _uiState.update { it.copy(verifySheetSearchResults = hits) }
        }
    }

    fun confirmMedicineVerification(localId: String, selectedDrug: DrugWithSalts?) {
        viewModelScope.launch {
            val banInfo = selectedDrug?.let { drugRepo.checkCdscoBan(it.salts.map { s -> s.canonicalSalt }) }
            val hasMcg = selectedDrug?.salts?.any {
                it.unit.equals("mcg", ignoreCase = true) || it.unit.equals("ug", ignoreCase = true)
            } == true

            _uiState.update { state ->
                val updated = state.medicines.map { med ->
                    if (med.localId != localId) {
                        med
                    } else if (selectedDrug != null) {
                        med.copy(
                            brandName = selectedDrug.drug.brandName,
                            refDrugId = selectedDrug.drug.drugId,
                            matchedBrandName = selectedDrug.drug.brandName,
                            salts = selectedDrug.salts,
                            isCdscoBanned = selectedDrug.drug.isCdscoBanned || banInfo != null,
                            banNotificationRef = selectedDrug.drug.banNotificationRef ?: banInfo?.gazetteRef,
                            hasMcgUnitCheck = hasMcg,
                            humanVerified = true,
                        )
                    } else {
                        med.copy(humanVerified = true)
                    }
                }
                state.copy(
                    medicines = updated,
                    verifyingMedicine = null,
                    verifySheetSearchResults = emptyList(),
                )
            }
        }
    }

    fun saveBaselineToRoom(
        clinicianName: String = "Ward Nurse",
        onSaved: () -> Unit,
    ) {
        val snapshot = _uiState.value
        if (!snapshot.canSaveBaseline) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            val drafts = snapshot.medicines.map { med ->
                MedicationItemDraft(
                    refDrugId = med.refDrugId,
                    brandName = med.brandName,
                    salts = med.salts,
                    doseText = med.strengthText ?: med.salts.joinToString(" + ") { it.displayStrength },
                    frequencyCode = med.frequencyCode,
                    timingInstruction = med.timingInstruction,
                    route = med.route,
                    clinicalStatus = MedicationClinicalStatus.ACTIVE,
                    captureSource = med.captureSource,
                    ocrConfidence = med.confidence,
                    humanVerified = true,
                    takingAsPrescribed = med.takingAsPrescribed,
                )
            }
            patientRepository.commitNewMedicationVersion(
                patientId = patientId,
                versionType = VersionType.HOME_BASELINE,
                status = VersionStatus.CONFIRMED,
                createdByRole = ClinicianRole.NURSE,
                clinicianName = clinicianName,
                summaryNote = "Initial medication baseline (${drafts.size} meds)",
                items = drafts,
            )
            _uiState.update { it.copy(isSaving = false) }
            onSaved()
        }
    }

    class Factory(
        private val patientId: String,
        private val patientRepository: PatientRepository,
        private val drugRepo: DrugReferenceRepository,
        private val extractionRepo: IntakeExtractionRepository,
        private val isCloudConfigured: Boolean,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            IntakeViewModel(
                patientId = patientId,
                patientRepository = patientRepository,
                drugRepo = drugRepo,
                extractionRepo = extractionRepo,
                isCloudConfigured = isCloudConfigured,
            ) as T
    }
}
