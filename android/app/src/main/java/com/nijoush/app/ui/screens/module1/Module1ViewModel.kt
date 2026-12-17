package com.nijoush.app.ui.screens.module1

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nijoush.app.data.local.patient.entity.PatientEntity
import com.nijoush.app.domain.model.AllergyInput
import com.nijoush.app.domain.model.AllergySeverity
import com.nijoush.app.domain.model.ConditionInput
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.PatientHubSummary
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.repository.PatientRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HubFilter(val label: String) {
    ALL("All"),
    ALERTS("Alerts"),
    HANDOVER("Handover"),
}

data class CustomAllergyDraft(
    val substance: String,
    val reaction: String = "Documented at intake",
)

data class Module1UiState(
    val isLoading: Boolean = true,
    val patients: List<PatientHubSummary> = emptyList(),
    val searchQuery: String = "",
    val selectedFilter: HubFilter = HubFilter.ALL,
    val nextDisplayCode: String = "NJ-1005",
    val duplicateMatch: PatientEntity? = null,
    val isHardDuplicate: Boolean = false,
    val formError: String? = null,
    val complianceNotice: String? = null,
)

class Module1ViewModel(
    private val patientRepository: PatientRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(Module1UiState())
    val uiState: StateFlow<Module1UiState> = _uiState.asStateFlow()

    init {
        loadPatients()
    }

    fun loadPatients() {
        viewModelScope.launch {
            patientRepository.ensureInitialWardSeedIfEmpty()
            val list = patientRepository.getAllPatientSummaries()
            val nextCode = patientRepository.getNextDisplayCode()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    patients = list,
                    nextDisplayCode = nextCode,
                )
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onFilterSelect(filter: HubFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun archivePatient(patientId: String) {
        viewModelScope.launch {
            patientRepository.archivePatient(patientId)
            val list = patientRepository.getAllPatientSummaries()
            _uiState.update { it.copy(patients = list) }
        }
    }

    companion object {
        fun filterPatients(
            patients: List<PatientHubSummary>,
            query: String,
        ): List<PatientHubSummary> {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return patients
            return patients.filter { item ->
                val p = item.patient
                p.fullNameOrAlias.lowercase().contains(q) ||
                    p.displayCode.lowercase().contains(q) ||
                    (p.bedOrUhid?.lowercase()?.contains(q) == true)
            }
        }
    }

    fun checkInlineDuplicate(bedOrUhid: String, nameOrAlias: String, ageText: String, sexCode: String) {
        val bedTrim = bedOrUhid.trim()
        val nameTrim = nameOrAlias.trim()
        val age = ageText.toIntOrNull()
        var hardHit = false
        val match = _uiState.value.patients.firstOrNull { summary ->
            val p = summary.patient
            val bedMatch = bedTrim.isNotEmpty() && p.bedOrUhid?.equals(bedTrim, ignoreCase = true) == true
            if (bedMatch) {
                hardHit = true
                return@firstOrNull true
            }
            nameTrim.length >= 3 &&
                age != null &&
                p.sex.equals(sexCode, ignoreCase = true) &&
                kotlin.math.abs(p.ageYears - age) <= 2 &&
                (
                    p.fullNameOrAlias.contains(nameTrim, ignoreCase = true) ||
                        nameTrim.contains(p.fullNameOrAlias, ignoreCase = true)
                    )
        }?.patient
        _uiState.update {
            it.copy(
                duplicateMatch = match,
                isHardDuplicate = hardHit,
                formError = null,
            )
        }
    }

    fun clearDuplicateAndError() {
        _uiState.update { it.copy(duplicateMatch = null, isHardDuplicate = false, formError = null) }
    }

    fun saveNewPatient(
        fullNameOrAlias: String,
        bedOrUhid: String,
        ageText: String,
        sexCode: String,
        selectedAllergies: List<CustomAllergyDraft>,
        hasCkd: Boolean,
        egfrText: String,
        hasLiverDisease: Boolean,
        isPregnant: Boolean,
        otherConditions: List<String>,
        allowSoftDuplicate: Boolean = false,
        onSaved: (PatientEntity) -> Unit,
    ) {
        val name = fullNameOrAlias.trim()
        val age = ageText.toIntOrNull()
        if (name.isEmpty()) {
            _uiState.update { it.copy(formError = "Enter patient name or alias.") }
            return
        }
        if (age == null || age !in 1..120) {
            _uiState.update { it.copy(formError = "Enter a valid age (1–120).") }
            return
        }
        val egfr = if (hasCkd) egfrText.toDoubleOrNull() else null
        val safePregnant = if (sexCode.equals("M", ignoreCase = true)) false else isPregnant

        viewModelScope.launch {
            val result = patientRepository.createPatientWithDuplicateCheck(
                input = PatientProfileInput(
                    fullNameOrAlias = name,
                    ageYears = age,
                    sex = sexCode,
                    bedOrUhid = bedOrUhid.trim().ifEmpty { null },
                    egfrValue = egfr,
                    isPregnant = safePregnant,
                    hasLiverDisease = hasLiverDisease,
                    allergies = selectedAllergies.map { draft ->
                        AllergyInput(
                            substanceOrClass = draft.substance.trim(),
                            reactionDescription = draft.reaction.trim().ifEmpty { "Documented at intake" },
                            severity = AllergySeverity.SEVERE,
                        )
                    },
                    conditions = buildList {
                        if (hasCkd) add(ConditionInput("CKD", egfr?.let { "eGFR ${it.toInt()} mL/min" }))
                        if (hasLiverDisease) add(ConditionInput("Liver Disease", null))
                        otherConditions.forEach { cond ->
                            val clean = cond.trim()
                            if (clean.isNotEmpty() && !clean.equals("CKD", ignoreCase = true) && !clean.equals("Liver Disease", ignoreCase = true)) {
                                add(ConditionInput(clean, null))
                            }
                        }
                    },
                ),
                allowSoftDuplicateCreate = allowSoftDuplicate,
            )

            when (result) {
                is DuplicateCheckResult.Created -> {
                    val list = patientRepository.getAllPatientSummaries()
                    val nextCode = patientRepository.getNextDisplayCode()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            patients = list,
                            nextDisplayCode = nextCode,
                            duplicateMatch = null,
                            isHardDuplicate = false,
                            formError = null,
                        )
                    }
                    onSaved(result.patient)
                }
                is DuplicateCheckResult.HardDuplicate -> {
                    _uiState.update {
                        it.copy(
                            duplicateMatch = result.existingPatient,
                            isHardDuplicate = true,
                        )
                    }
                }
                is DuplicateCheckResult.SoftDuplicateCandidates -> {
                    _uiState.update {
                        it.copy(
                            duplicateMatch = result.candidates.firstOrNull(),
                            isHardDuplicate = false,
                        )
                    }
                }
            }
        }
    }

    fun loadCleanDemoCase() {
        viewModelScope.launch {
            val message = patientRepository.loadCleanDemoCase()
            val list = patientRepository.getAllPatientSummaries()
            val nextCode = patientRepository.getNextDisplayCode()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    patients = list,
                    nextDisplayCode = nextCode,
                    complianceNotice = message,
                )
            }
        }
    }

    fun clearAllPatientProfiles() {
        viewModelScope.launch {
            patientRepository.clearAllPatientProfiles()
            val nextCode = patientRepository.getNextDisplayCode()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    patients = emptyList(),
                    nextDisplayCode = nextCode,
                    complianceNotice = "All patient profiles and cached PDFs were cleared.",
                )
            }
        }
    }

    class Factory(private val repository: PatientRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            Module1ViewModel(repository) as T
    }
}
