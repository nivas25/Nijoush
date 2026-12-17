package com.nijoush.app.domain.repository

import com.nijoush.app.data.local.patient.entity.HandoverRecordEntity
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.local.patient.entity.MedicationVersionEntity
import com.nijoush.app.data.local.patient.entity.ReconciliationAuditLogEntity
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.DuplicateCheckResult
import com.nijoush.app.domain.model.MedicationItemDraft
import com.nijoush.app.domain.model.PatientHubSummary
import com.nijoush.app.domain.model.PatientProfileInput
import com.nijoush.app.domain.model.PatientTimelineEntry
import com.nijoush.app.domain.model.PatientWithDetails
import com.nijoush.app.domain.model.VersionDiffInputs
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType

interface PatientRepository {
    suspend fun createPatientWithDuplicateCheck(
        input: PatientProfileInput,
        allowSoftDuplicateCreate: Boolean = false,
    ): DuplicateCheckResult

    suspend fun getPatientWithDetails(patientId: String): PatientWithDetails?

    suspend fun getAllPatientSummaries(): List<PatientHubSummary>

    suspend fun archivePatient(patientId: String)

    suspend fun getNextDisplayCode(): String

    suspend fun ensureInitialWardSeedIfEmpty()

    suspend fun loadCleanDemoCase(): String

    suspend fun clearAllPatientProfiles()

    suspend fun commitNewMedicationVersion(
        patientId: String,
        versionType: VersionType,
        status: VersionStatus,
        createdByRole: ClinicianRole,
        clinicianName: String,
        summaryNote: String?,
        items: List<MedicationItemDraft>,
    ): MedicationVersionEntity

    suspend fun getPatientTimeline(patientId: String): List<PatientTimelineEntry>

    suspend fun getCurrentActiveMeds(patientId: String): List<MedicationItemEntity>

    suspend fun getHeldHomeMeds(patientId: String): List<MedicationItemEntity>

    suspend fun getVersionDiffInputs(
        patientId: String,
        draftVersionId: String,
    ): VersionDiffInputs

    suspend fun recordAuditLogs(logs: List<ReconciliationAuditLogEntity>)

    suspend fun getAuditLogsForPatient(patientId: String): List<ReconciliationAuditLogEntity>

    suspend fun recordHandover(handover: HandoverRecordEntity)

    suspend fun getHandoversForPatient(patientId: String): List<HandoverRecordEntity>
}
