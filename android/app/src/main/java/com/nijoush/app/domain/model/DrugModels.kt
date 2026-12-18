package com.nijoush.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SaltSnapshot(
    @SerialName("salt_name") val saltName: String,
    @SerialName("canonical_salt") val canonicalSalt: String,
    @SerialName("atc_class") val atcClass: String,
    @SerialName("strength_value") val strengthValue: Double? = null,
    @SerialName("unit") val unit: String? = null,
    @SerialName("mg_equivalent") val mgEquivalent: Double? = null,
    @SerialName("display_strength") val displayStrength: String = "",
)

data class DrugSearchResult(
    val drugId: Long,
    val brandName: String,
    val normalizedBrand: String,
    val manufacturer: String?,
    val packSize: String?,
    val isDiscontinued: Boolean,
    val isCdscoBanned: Boolean,
    val banNotificationRef: String?,
    val saltsDisplay: String,
    val saltCount: Int,
)

data class DrugWithSalts(
    val drug: DrugSearchResult,
    val rawComposition: String,
    val sourceProvenance: String,
    val salts: List<SaltSnapshot>,
)

data class BannedFdcInfo(
    val canonicalSaltsKey: String,
    val combinationDisplay: String,
    val gazetteRef: String,
    val banDate: String,
    val reason: String,
)

data class SafetyRuleRecord(
    val ruleId: String,
    val ruleType: String,
    val severity: String,
    val title: String,
    val triggerJson: String,
    val clinicalRationale: String,
    val recommendedAction: String,
    val sourceCitation: String,
)
