package com.nijoush.app.domain.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Bucket {
    HOME,
    VOICE,
    DISCHARGE
}

@Serializable
enum class Sex {
    M,
    F,
    O
}

@Serializable
enum class ResolutionMethod {
    EXACT,
    FTS5,
    FUZZY,
    UNRESOLVED
}

@Serializable
enum class SourceType {
    SQLITE_DRUG_DB,
    CDSCO_BANNED_LIST,
    TIER1_RULE,
    DETERMINISTIC_DIFF,
    UNVERIFIED_BLOCKED
}

@Serializable
enum class FindingType {
    DUPLICATE_THERAPY,
    BRAND_SWITCH_EQUIVALENCE,
    SAME_CLASS_DUPLICATION,
    OMITTED,
    DOSE_MODIFIED,
    NEWLY_ADDED,
    MATCHED,
    ALLERGY_CONFLICT,
    SAFETY_INTERACTION,
    BANNED_FDC_ALERT,
    UNRESOLVED_BRAND
}

@Serializable
enum class Severity {
    CRITICAL,
    MODERATE,
    INFO
}

@Serializable
enum class UiColorToken(val hex: String) {
    ROSE_CRIMSON("#D92D4B"),
    MINERAL_AMBER("#C97A10"),
    OPALESCENT_AQUA("#22B8B0"),
    DEEP_MINERAL_PETROL("#0B3B49")
}

@Serializable
enum class RuleMatchType {
    CLASS_PAIR,
    ALLERGY_KEYWORD,
    MAX_DAILY_DOSE,
    SAME_CLASS_DUPLICATION,
    CONDITION_CLASS_PAIR
}

@Serializable
data class SaltComponent(
    @SerialName("salt_name") val saltName: String,
    @SerialName("canonical_salt") val canonicalSalt: String,
    @SerialName("atc_class") val atcClass: String,
    @SerialName("strength_mg") val strengthMg: Double? = null,
    @SerialName("unit") val unit: String = "mg",
    @SerialName("display_strength") val displayStrength: String
)

@Serializable
data class PatientContext(
    @SerialName("patient_alias") val patientAlias: String,
    @SerialName("age_years") val ageYears: Int,
    @SerialName("sex") val sex: Sex,
    @SerialName("allergies") val allergies: List<String> = emptyList(),
    @SerialName("conditions") val conditions: List<String> = emptyList(),
    @SerialName("egfr_ml_min") val egfrMlMin: Double? = null
)

@Serializable
data class CapturedMedItem(
    @SerialName("item_id") val itemId: String,
    @SerialName("bucket") val bucket: Bucket,
    @SerialName("raw_text") val rawText: String,
    @SerialName("brand_query") val brandQuery: String,
    @SerialName("dose_text") val doseText: String? = null,
    @SerialName("frequency_per_day") val frequencyPerDay: Double? = null,
    @SerialName("ocr_confidence") val ocrConfidence: Double = 1.0,
    @SerialName("nurse_confirmed") val nurseConfirmed: Boolean = false,
    @SerialName("crop_ref") val cropRef: String? = null
)

@Serializable
data class ReconciliationRequest(
    @SerialName("patient_context") val patientContext: PatientContext,
    @SerialName("captured_items") val capturedItems: List<CapturedMedItem>
)

@Serializable
data class ProvenanceRecord(
    @SerialName("verified") val verified: Boolean,
    @SerialName("source_type") val sourceType: SourceType,
    @SerialName("source_id") val sourceId: String,
    @SerialName("evidence_text") val evidenceText: String
)

@Serializable
data class ResolvedMedItem(
    @SerialName("item_id") val itemId: String,
    @SerialName("bucket") val bucket: Bucket,
    @SerialName("brand_query") val brandQuery: String,
    @SerialName("matched_brand") val matchedBrand: String? = null,
    @SerialName("db_drug_id") val dbDrugId: Long? = null,
    @SerialName("resolution_method") val resolutionMethod: ResolutionMethod,
    @SerialName("salts") val salts: List<SaltComponent> = emptyList(),
    @SerialName("requires_nurse_confirmation") val requiresNurseConfirmation: Boolean,
    @SerialName("ocr_confidence") val ocrConfidence: Double,
    @SerialName("provenance") val provenance: ProvenanceRecord
)

@Serializable
data class DiffFinding(
    @SerialName("finding_id") val findingId: String,
    @SerialName("finding_type") val findingType: FindingType,
    @SerialName("severity") val severity: Severity,
    @SerialName("ui_color_token") val uiColorToken: UiColorToken,
    @SerialName("title") val title: String,
    @SerialName("clinical_detail") val clinicalDetail: String,
    @SerialName("involved_item_ids") val involvedItemIds: List<String>,
    @SerialName("involved_salts") val involvedSalts: List<String>,
    @SerialName("recommended_action") val recommendedAction: String,
    @SerialName("provenance") val provenance: ProvenanceRecord
)

@Serializable
data class SummaryCounts(
    @SerialName("critical") val critical: Int,
    @SerialName("moderate") val moderate: Int,
    @SerialName("info") val info: Int,
    @SerialName("matched") val matched: Int,
    @SerialName("omitted") val omitted: Int,
    @SerialName("newly_added") val newlyAdded: Int,
    @SerialName("brand_switch_overlaps") val brandSwitchOverlaps: Int,
    @SerialName("needs_nurse_confirmation") val needsNurseConfirmation: Int,
    @SerialName("unresolved_brands") val unresolvedBrands: Int
)

@Serializable
data class ReconciliationResult(
    @SerialName("schema_version") val schemaVersion: String = "1.0.0",
    @SerialName("db_version") val dbVersion: String,
    @SerialName("patient_context") val patientContext: PatientContext,
    @SerialName("resolved_items") val resolvedItems: List<ResolvedMedItem>,
    @SerialName("diff_findings") val diffFindings: List<DiffFinding>,
    @SerialName("summary_counts") val summaryCounts: SummaryCounts,
    @SerialName("nabh_ready") val nabhReady: Boolean
)

@Serializable
data class Tier1SafetyRule(
    @SerialName("rule_id") val ruleId: String,
    @SerialName("category") val category: String,
    @SerialName("severity") val severity: Severity,
    @SerialName("match_type") val matchType: RuleMatchType,
    @SerialName("trigger_a") val triggerA: List<String> = emptyList(),
    @SerialName("trigger_b") val triggerB: List<String> = emptyList(),
    @SerialName("patient_condition") val patientCondition: String? = null,
    @SerialName("egfr_threshold") val egfrThreshold: Double? = null,
    @SerialName("allergy_keyword") val allergyKeyword: String? = null,
    @SerialName("max_daily_mg") val maxDailyMg: Double? = null,
    @SerialName("clinical_rationale") val clinicalRationale: String,
    @SerialName("recommended_action") val recommendedAction: String,
    @SerialName("provenance_source") val provenanceSource: String,
    @SerialName("provenance_url") val provenanceUrl: String
)

@Serializable
data class Tier1SafetyRuleSet(
    @SerialName("version") val version: String = "1.0.0",
    @SerialName("rules") val rules: List<Tier1SafetyRule> = emptyList()
)

data class DrugCatalogEntry(
    val id: Long,
    val brandName: String,
    val normalizedBrand: String,
    val manufacturer: String?,
    val priceInr: Double?,
    val isDiscontinued: Boolean,
    val dosageForm: String?,
    val packSizeLabel: String?,
    val salts: List<SaltComponent>,
    val saltsDisplay: String,
    val isBannedFdc: Boolean,
    val banNotificationRef: String?,
    val sourceProvenance: String
)

data class BannedFdcRecord(
    val id: Long,
    val fdcCombination: String,
    val canonicalSaltsKey: String,
    val gazetteNotification: String,
    val banDate: String,
    val reason: String,
    val sourceUrl: String
)

data class DrugLookupResult(
    val entry: DrugCatalogEntry?,
    val method: ResolutionMethod
)

interface DrugCatalogLookup {
    fun getDbVersion(): String
    fun resolveBrand(brandQuery: String): DrugLookupResult
    fun findBannedFdcBySaltsKey(canonicalSaltsKey: String): BannedFdcRecord?
    fun findBrandByCanonicalSalt(canonicalSalt: String): List<DrugCatalogEntry>
}
