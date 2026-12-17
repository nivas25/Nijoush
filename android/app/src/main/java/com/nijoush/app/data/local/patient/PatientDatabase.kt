package com.nijoush.app.data.local.patient

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.nijoush.app.data.local.patient.dao.MedicationVersionDao
import com.nijoush.app.data.local.patient.dao.PatientDao
import com.nijoush.app.data.local.patient.entity.HandoverRecordEntity
import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.data.local.patient.entity.MedicationVersionEntity
import com.nijoush.app.data.local.patient.entity.PatientAllergyEntity
import com.nijoush.app.data.local.patient.entity.PatientConditionEntity
import com.nijoush.app.data.local.patient.entity.PatientEntity
import com.nijoush.app.data.local.patient.entity.ReconciliationAuditLogEntity

@Database(
    entities = [
        PatientEntity::class,
        PatientAllergyEntity::class,
        PatientConditionEntity::class,
        MedicationVersionEntity::class,
        MedicationItemEntity::class,
        ReconciliationAuditLogEntity::class,
        HandoverRecordEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(PatientTypeConverters::class)
abstract class PatientDatabase : RoomDatabase() {
    abstract fun patientDao(): PatientDao
    abstract fun medicationVersionDao(): MedicationVersionDao
}
