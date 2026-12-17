package com.nijoush.app.data.local.patient.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nijoush.app.domain.model.AllergySeverity

@Entity(
    tableName = "patients",
    indices = [
        Index(value = ["display_code"], unique = true),
        Index(value = ["bed_or_uhid"]),
        Index(value = ["sex", "age_years"]),
    ],
)
data class PatientEntity(
    @PrimaryKey
    @ColumnInfo(name = "patient_id")
    val patientId: String,
    @ColumnInfo(name = "display_code")
    val displayCode: String,
    @ColumnInfo(name = "bed_or_uhid")
    val bedOrUhid: String?,
    @ColumnInfo(name = "phone_hash_or_last4")
    val phoneHashOrLast4: String?,
    @ColumnInfo(name = "full_name_or_alias")
    val fullNameOrAlias: String,
    @ColumnInfo(name = "age_years")
    val ageYears: Int,
    @ColumnInfo(name = "sex")
    val sex: String,
    @ColumnInfo(name = "egfr_value")
    val egfrValue: Double?,
    @ColumnInfo(name = "is_pregnant")
    val isPregnant: Boolean,
    @ColumnInfo(name = "has_liver_disease")
    val hasLiverDisease: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
)

@Entity(
    tableName = "patient_allergies",
    foreignKeys = [
        ForeignKey(
            entity = PatientEntity::class,
            parentColumns = ["patient_id"],
            childColumns = ["patient_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["patient_id"])],
)
data class PatientAllergyEntity(
    @PrimaryKey
    @ColumnInfo(name = "allergy_id")
    val allergyId: String,
    @ColumnInfo(name = "patient_id")
    val patientId: String,
    @ColumnInfo(name = "substance_or_class")
    val substanceOrClass: String,
    @ColumnInfo(name = "reaction_description")
    val reactionDescription: String,
    @ColumnInfo(name = "severity")
    val severity: AllergySeverity,
)

@Entity(
    tableName = "patient_conditions",
    foreignKeys = [
        ForeignKey(
            entity = PatientEntity::class,
            parentColumns = ["patient_id"],
            childColumns = ["patient_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["patient_id"])],
)
data class PatientConditionEntity(
    @PrimaryKey
    @ColumnInfo(name = "condition_id")
    val conditionId: String,
    @ColumnInfo(name = "patient_id")
    val patientId: String,
    @ColumnInfo(name = "condition_code_or_name")
    val conditionCodeOrName: String,
    @ColumnInfo(name = "notes")
    val notes: String?,
)
