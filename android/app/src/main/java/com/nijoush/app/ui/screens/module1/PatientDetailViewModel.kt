package com.nijoush.app.ui.screens.module1

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nijoush.app.domain.model.PatientTimelineEntry
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.VersionType
import com.nijoush.app.domain.repository.PatientRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PatientDetailUiState(
    val isLoading: Boolean = true,
    val patientDetails: PatientWithDetails? = null,
    val timeline: List<PatientTimelineEntry> = emptyList(),
    val hasBaseline: Boolean = false,
    val hasDoctorReconciliation: Boolean = false,
    val isIntakeUnlocked: Boolean = true,
    val isDoctorModeUnlocked: Boolean = false,
    val isHandoverUnlocked: Boolean = false,
    val baselineMedCount: Int = 0,
)

class PatientDetailViewModel(
    private val patientId: String,
    private val patientRepository: PatientRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PatientDetailUiState())
    val uiState: StateFlow<PatientDetailUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val details = patientRepository.getPatientWithDetails(patientId)
            val timeline = patientRepository.getPatientTimeline(patientId)

            val hasBaseline = timeline.any {
                it.version.versionType == VersionType.HOME_BASELINE || it.version.versionNumber >= 1
            }
            val hasDoctorReconciliation = hasBaseline && timeline.any {
                it.version.versionType == VersionType.DOCTOR_VOICE_ORDER ||
                    it.version.versionType == VersionType.PRESCRIPTION_UPDATE ||
                    it.version.versionType == VersionType.FINAL_HANDOVER
            }
            val baselineCount = timeline
                .firstOrNull { it.version.versionType == VersionType.HOME_BASELINE }
                ?.items
                ?.size
                ?: timeline.firstOrNull()?.items?.size
                ?: 0

            _uiState.update {
                PatientDetailUiState(
                    isLoading = false,
                    patientDetails = details,
                    timeline = timeline,
                    hasBaseline = hasBaseline,
                    hasDoctorReconciliation = hasDoctorReconciliation,
                    isIntakeUnlocked = true,
                    isDoctorModeUnlocked = hasBaseline,
                    isHandoverUnlocked = hasDoctorReconciliation,
                    baselineMedCount = baselineCount,
                )
            }
        }
    }

    class Factory(
        private val patientId: String,
        private val repository: PatientRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PatientDetailViewModel(patientId, repository) as T
    }
}
