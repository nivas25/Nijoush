package com.nijoush.app.data.local.patient.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nijoush.app.data.local.patient.entity.HandoverRecordEntity
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.local.patient.entity.MedicationVersionEntity
import com.nijoush.app.data.local.patient.entity.ReconciliationAuditLogEntity

@Dao
interface MedicationVersionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVersion(version: MedicationVersionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItems(items: List<MedicationItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLogs(logs: List<ReconciliationAuditLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHandover(handover: HandoverRecordEntity)

    @Query("SELECT COALESCE(MAX(version_number), 0) FROM medication_versions WHERE patient_id = :patientId")
    suspend fun getMaxVersionNumber(patientId: String): Int

    @Query("SELECT * FROM medication_versions WHERE patient_id = :patientId AND is_active_head = 1 LIMIT 1")
    suspend fun getActiveHeadVersion(patientId: String): MedicationVersionEntity?

    @Query("UPDATE medication_versions SET is_active_head = 0 WHERE patient_id = :patientId AND is_active_head = 1")
    suspend fun clearActiveHead(patientId: String)

    @Query("SELECT * FROM medication_versions WHERE patient_id = :patientId ORDER BY version_number ASC")
    suspend fun getVersionsForPatient(patientId: String): List<MedicationVersionEntity>

    @Query("SELECT * FROM medication_versions WHERE version_id = :versionId LIMIT 1")
    suspend fun getVersionById(versionId: String): MedicationVersionEntity?

    @Query(
        """
        SELECT * FROM medication_versions
        WHERE patient_id = :patientId AND version_type = 'HOME_BASELINE'
        ORDER BY version_number ASC
        LIMIT 1
        """,
    )
    suspend fun getHomeBaselineVersion(patientId: String): MedicationVersionEntity?

    @Query("SELECT * FROM medication_items WHERE version_id = :versionId")
    suspend fun getItemsForVersion(versionId: String): List<MedicationItemEntity>

    @Query(
        """
        SELECT mi.* FROM medication_items mi
        INNER JOIN medication_versions mv ON mv.version_id = mi.version_id
        WHERE mv.patient_id = :patientId
          AND mv.is_active_head = 1
          AND mi.clinical_status IN ('ACTIVE', 'NEW', 'MODIFIED')
        """,
    )
    suspend fun getCurrentActiveMeds(patientId: String): List<MedicationItemEntity>

    @Query(
        """
        SELECT mi.* FROM medication_items mi
        INNER JOIN medication_versions mv ON mv.version_id = mi.version_id
        WHERE mv.patient_id = :patientId
          AND mv.is_active_head = 1
          AND mi.clinical_status = 'HELD'
        """,
    )
    suspend fun getHeldHomeMeds(patientId: String): List<MedicationItemEntity>

    @Query("SELECT * FROM reconciliation_audit_logs WHERE patient_id = :patientId ORDER BY decided_at ASC")
    suspend fun getAuditLogsForPatient(patientId: String): List<ReconciliationAuditLogEntity>

    @Query("SELECT * FROM handover_records WHERE patient_id = :patientId ORDER BY created_at DESC")
    suspend fun getHandoversForPatient(patientId: String): List<HandoverRecordEntity>

    @Query("DELETE FROM medication_items")
    suspend fun deleteAllItems()

    @Query("UPDATE medication_versions SET parent_version_id = NULL")
    suspend fun detachVersionParents()

    @Query("DELETE FROM handover_records")
    suspend fun deleteAllHandovers()

    @Query("DELETE FROM reconciliation_audit_logs")
    suspend fun deleteAllAuditLogs()

    @Query("DELETE FROM medication_versions")
    suspend fun deleteAllVersions()
}
