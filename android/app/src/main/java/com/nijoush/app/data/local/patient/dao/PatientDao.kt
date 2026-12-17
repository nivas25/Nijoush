package com.nijoush.app.data.local.patient.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nijoush.app.data.local.patient.entity.PatientAllergyEntity
import com.nijoush.app.data.local.patient.entity.PatientConditionEntity
import com.nijoush.app.data.local.patient.entity.PatientEntity

@Dao
interface PatientDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPatient(patient: PatientEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllergies(allergies: List<PatientAllergyEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConditions(conditions: List<PatientConditionEntity>)

    @Query("SELECT COUNT(*) FROM patients")
    suspend fun countPatients(): Int

    @Query("DELETE FROM patient_allergies")
    suspend fun deleteAllAllergies()

    @Query("DELETE FROM patient_conditions")
    suspend fun deleteAllConditions()

    @Query("DELETE FROM patients")
    suspend fun deleteAllPatients()

    @Query("SELECT * FROM patients WHERE is_archived = 0 ORDER BY updated_at DESC")
    suspend fun getAllActivePatients(): List<PatientEntity>

    @Query("UPDATE patients SET is_archived = 1, updated_at = :updatedAt WHERE patient_id = :patientId")
    suspend fun archivePatient(patientId: String, updatedAt: Long)

    @Query("SELECT * FROM patients WHERE patient_id = :patientId LIMIT 1")
    suspend fun getPatientById(patientId: String): PatientEntity?

    @Query("SELECT * FROM patient_allergies WHERE patient_id = :patientId")
    suspend fun getAllergiesForPatient(patientId: String): List<PatientAllergyEntity>

    @Query("SELECT * FROM patient_conditions WHERE patient_id = :patientId")
    suspend fun getConditionsForPatient(patientId: String): List<PatientConditionEntity>

    /** Hard duplicate check: exact bed_or_uhid match on non-archived patients. */
    @Query(
        """
        SELECT * FROM patients
        WHERE is_archived = 0
          AND bed_or_uhid IS NOT NULL
          AND LOWER(TRIM(bed_or_uhid)) = LOWER(TRIM(:bedOrUhid))
        LIMIT 1
        """,
    )
    suspend fun findByExactBedOrUhid(bedOrUhid: String): PatientEntity?

    /** Soft duplicate pre-filter: same sex and age within +/- 2 years. */
    @Query(
        """
        SELECT * FROM patients
        WHERE is_archived = 0
          AND LOWER(TRIM(sex)) = LOWER(TRIM(:sex))
          AND age_years BETWEEN :minAge AND :maxAge
        """,
    )
    suspend fun findSoftDuplicateCandidates(
        sex: String,
        minAge: Int,
        maxAge: Int,
    ): List<PatientEntity>
}
