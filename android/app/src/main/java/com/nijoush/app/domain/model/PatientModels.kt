package com.nijoush.app.domain.model

import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.local.patient.entity.MedicationVersionEntity
import com.nijoush.app.data.local.patient.entity.PatientAllergyEntity
import com.nijoush.app.data.local.patient.entity.PatientConditionEntity
import com.nijoush.app.data.local.patient.entity.PatientEntity

data class AllergyInput(
    val substanceOrClass: String,
    val reactionDescription: String,
    val severity: AllergySeverity,
)

data class ConditionInput(
    val conditionCodeOrName: String,
    val notes: String? = null,
)

data class PatientProfileInput(
    val fullNameOrAlias: String,
    val ageYears: Int,
    val sex: String,
    val bedOrUhid: String? = null,
    val phoneHashOrLast4: String? = null,
    val egfrValue: Double? = null,
    val isPregnant: Boolean = false,
    val hasLiverDisease: Boolean = false,
    val allergies: List<AllergyInput> = emptyList(),
    val conditions: List<ConditionInput> = emptyList(),
)

sealed interface DuplicateCheckResult {
    data class Created(val patient: PatientEntity) : DuplicateCheckResult
    data class HardDuplicate(val existingPatient: PatientEntity) : DuplicateCheckResult
    data class SoftDuplicateCandidates(val candidates: List<PatientEntity>) : DuplicateCheckResult
}

data class MedicationItemDraft(
    val logicalDrugGroupId: String? = null,
    val refDrugId: Long? = null,
    val brandName: String,
    val salts: List<SaltSnapshot>,
    val doseText: String,
    val frequencyCode: String,
    val timingInstruction: String? = null,
    val route: String = "Oral",
    val durationDays: Int? = null,
    val clinicalStatus: MedicationClinicalStatus,
    val captureSource: CaptureSource,
    val ocrConfidence: Float? = null,
    val humanVerified: Boolean = false,
    val takingAsPrescribed: Boolean = true,
    val changeReason: String? = null,
)

data class PatientTimelineEntry(
    val version: MedicationVersionEntity,
    val items: List<MedicationItemEntity>,
)

data class VersionDiffInputs(
    val homeBaseline: PatientTimelineEntry?,
    val previousActiveHead: PatientTimelineEntry?,
    val draftVersion: PatientTimelineEntry,
)

data class PatientWithDetails(
    val patient: PatientEntity,
    val allergies: List<PatientAllergyEntity>,
    val conditions: List<PatientConditionEntity>,
)

data class PatientHubSummary(
    val patient: PatientEntity,
    val allergies: List<PatientAllergyEntity>,
    val conditions: List<PatientConditionEntity>,
    val latestVersion: MedicationVersionEntity?,
    val latestVersionMedCount: Int = 0,
    val workflowStepsCompleted: Int = 0,
)
