package com.nijoush.app.data.local.patient.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.DoctorDecision
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.ProvenanceSource
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType

@Entity(
    tableName = "medication_versions",
    foreignKeys = [
        ForeignKey(
            entity = PatientEntity::class,
            parentColumns = ["patient_id"],
            childColumns = ["patient_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MedicationVersionEntity::class,
            parentColumns = ["version_id"],
            childColumns = ["parent_version_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["patient_id", "version_number"], unique = true),
        Index(value = ["patient_id", "is_active_head"]),
        Index(value = ["parent_version_id"]),
    ],
)
data class MedicationVersionEntity(
    @PrimaryKey
    @ColumnInfo(name = "version_id")
    val versionId: String,
    @ColumnInfo(name = "patient_id")
    val patientId: String,
    @ColumnInfo(name = "version_number")
    val versionNumber: Int,
    @ColumnInfo(name = "parent_version_id")
    val parentVersionId: String?,
    @ColumnInfo(name = "version_type")
    val versionType: VersionType,
    @ColumnInfo(name = "status")
    val status: VersionStatus,
    @ColumnInfo(name = "created_by_role")
    val createdByRole: ClinicianRole,
    @ColumnInfo(name = "clinician_name")
    val clinicianName: String,
    @ColumnInfo(name = "summary_note")
    val summaryNote: String?,
    @ColumnInfo(name = "is_active_head")
    val isActiveHead: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "signed_at")
    val signedAt: Long?,
)

@Entity(
    tableName = "medication_items",
    foreignKeys = [
        ForeignKey(
            entity = MedicationVersionEntity::class,
            parentColumns = ["version_id"],
            childColumns = ["version_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["version_id"]),
        Index(value = ["logical_drug_group_id"]),
        Index(value = ["clinical_status"]),
    ],
)
data class MedicationItemEntity(
    @PrimaryKey
    @ColumnInfo(name = "item_id")
    val itemId: String,
    @ColumnInfo(name = "version_id")
    val versionId: String,
    @ColumnInfo(name = "logical_drug_group_id")
    val logicalDrugGroupId: String,
    @ColumnInfo(name = "ref_drug_id")
    val refDrugId: Long?,
    @ColumnInfo(name = "brand_name")
    val brandName: String,
    @ColumnInfo(name = "salts_json")
    val saltsJson: String,
    @ColumnInfo(name = "dose_text")
    val doseText: String,
    @ColumnInfo(name = "frequency_code")
    val frequencyCode: String,
    @ColumnInfo(name = "timing_instruction")
    val timingInstruction: String?,
    @ColumnInfo(name = "route")
    val route: String,
    @ColumnInfo(name = "duration_days")
    val durationDays: Int?,
    @ColumnInfo(name = "clinical_status")
    val clinicalStatus: MedicationClinicalStatus,
    @ColumnInfo(name = "capture_source")
    val captureSource: CaptureSource,
    @ColumnInfo(name = "ocr_confidence")
    val ocrConfidence: Float?,
    @ColumnInfo(name = "human_verified")
    val humanVerified: Boolean,
    @ColumnInfo(name = "taking_as_prescribed")
    val takingAsPrescribed: Boolean,
    @ColumnInfo(name = "change_reason")
    val changeReason: String?,
)

@Entity(
    tableName = "reconciliation_audit_logs",
    foreignKeys = [
        ForeignKey(
            entity = PatientEntity::class,
            parentColumns = ["patient_id"],
            childColumns = ["patient_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MedicationVersionEntity::class,
            parentColumns = ["version_id"],
            childColumns = ["version_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["patient_id"]),
        Index(value = ["version_id"]),
    ],
)
data class ReconciliationAuditLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "audit_id")
    val auditId: String,
    @ColumnInfo(name = "patient_id")
    val patientId: String,
    @ColumnInfo(name = "version_id")
    val versionId: String,
    @ColumnInfo(name = "conflict_type")
    val conflictType: ConflictType,
    @ColumnInfo(name = "provenance_source")
    val provenanceSource: ProvenanceSource,
    @ColumnInfo(name = "rule_or_source_id")
    val ruleOrSourceId: String,
    @ColumnInfo(name = "clinical_summary")
    val clinicalSummary: String,
    @ColumnInfo(name = "doctor_decision")
    val doctorDecision: DoctorDecision,
    @ColumnInfo(name = "override_reason")
    val overrideReason: String?,
    @ColumnInfo(name = "decided_at")
    val decidedAt: Long,
)

@Entity(
    tableName = "handover_records",
    foreignKeys = [
        ForeignKey(
            entity = PatientEntity::class,
            parentColumns = ["patient_id"],
            childColumns = ["patient_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MedicationVersionEntity::class,
            parentColumns = ["version_id"],
            childColumns = ["version_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["patient_id"]),
        Index(value = ["version_id"]),
    ],
)
data class HandoverRecordEntity(
    @PrimaryKey
    @ColumnInfo(name = "handover_id")
    val handoverId: String,
    @ColumnInfo(name = "patient_id")
    val patientId: String,
    @ColumnInfo(name = "version_id")
    val versionId: String,
    @ColumnInfo(name = "pdf_path")
    val pdfPath: String,
    @ColumnInfo(name = "qr_payload_json")
    val qrPayloadJson: String,
    @ColumnInfo(name = "audio_language")
    val audioLanguage: String,
    @ColumnInfo(name = "family_teachback_confirmed")
    val familyTeachbackConfirmed: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
