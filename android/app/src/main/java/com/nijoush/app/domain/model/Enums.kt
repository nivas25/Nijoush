package com.nijoush.app.domain.model

enum class AllergySeverity {
    MILD,
    MODERATE,
    SEVERE,
    ANAPHYLAXIS,
}

enum class VersionType {
    HOME_BASELINE,
    PRESCRIPTION_UPDATE,
    DOCTOR_VOICE_ORDER,
    FINAL_HANDOVER,
}

enum class VersionStatus {
    DRAFT,
    CONFIRMED,
    SIGNED_FINAL,
}

enum class ClinicianRole {
    NURSE,
    DOCTOR,
}

enum class MedicationClinicalStatus {
    ACTIVE,
    HELD,
    STOPPED,
    NEW,
    MODIFIED,
}

enum class CaptureSource {
    STRIP_CAMERA,
    GALLERY_UPLOAD,
    VOICE_NOTE,
    DOCTOR_VOICE_AI,
    MANUAL_ENTRY,
    CARRIED_OVER,
}

enum class ConflictType {
    ALLERGY_CONFLICT,
    BRAND_SWAP,
    FDC_SPLIT,
    CKD_RISK,
    HEPATIC_RISK,
    TERATOGEN_RISK,
    DDI,
    THERAPEUTIC_DUPLICATION,
    OMITTED_HOME_MED,
    CDSCO_BANNED,
    STOPP_GERIATRIC,
    INCOMPLETE_ORDER,
    TIMING_GUIDANCE,
}

enum class ProvenanceSource {
    SQLITE_DRUG_DB,
    TIER1_RULE,
    CDSCO_BANNED_LIST,
    STOPP_START_V3,
    DETERMINISTIC_DIFF,
}

enum class DoctorDecision {
    ACCEPTED_STOP,
    SWAPPED,
    RESTARTED,
    KEPT_HELD,
    OVERRIDDEN_WITH_REASON,
}
