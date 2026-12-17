package com.nijoush.app.data.local.patient

import androidx.room.TypeConverter
import com.nijoush.app.domain.model.AllergySeverity
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ClinicianRole
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.DoctorDecision
import com.nijoush.app.domain.model.MedicationClinicalStatus
import com.nijoush.app.domain.model.ProvenanceSource
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType

class PatientTypeConverters {
    @TypeConverter fun fromAllergySeverity(v: AllergySeverity): String = v.name
    @TypeConverter fun toAllergySeverity(v: String): AllergySeverity = AllergySeverity.valueOf(v)

    @TypeConverter fun fromVersionType(v: VersionType): String = v.name
    @TypeConverter fun toVersionType(v: String): VersionType = VersionType.valueOf(v)

    @TypeConverter fun fromVersionStatus(v: VersionStatus): String = v.name
    @TypeConverter fun toVersionStatus(v: String): VersionStatus = VersionStatus.valueOf(v)

    @TypeConverter fun fromClinicianRole(v: ClinicianRole): String = v.name
    @TypeConverter fun toClinicianRole(v: String): ClinicianRole = ClinicianRole.valueOf(v)

    @TypeConverter fun fromClinicalStatus(v: MedicationClinicalStatus): String = v.name
    @TypeConverter fun toClinicalStatus(v: String): MedicationClinicalStatus = MedicationClinicalStatus.valueOf(v)

    @TypeConverter fun fromCaptureSource(v: CaptureSource): String = v.name
    @TypeConverter fun toCaptureSource(v: String): CaptureSource = CaptureSource.valueOf(v)

    @TypeConverter fun fromConflictType(v: ConflictType): String = v.name
    @TypeConverter fun toConflictType(v: String): ConflictType = ConflictType.valueOf(v)

    @TypeConverter fun fromProvenanceSource(v: ProvenanceSource): String = v.name
    @TypeConverter fun toProvenanceSource(v: String): ProvenanceSource = ProvenanceSource.valueOf(v)

    @TypeConverter fun fromDoctorDecision(v: DoctorDecision): String = v.name
    @TypeConverter fun toDoctorDecision(v: String): DoctorDecision = DoctorDecision.valueOf(v)
}
