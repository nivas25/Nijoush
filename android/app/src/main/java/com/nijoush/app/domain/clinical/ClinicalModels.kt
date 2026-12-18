package com.nijoush.app.domain.clinical

import com.nijoush.app.data.local.patient.entity.MedicationItemEntity
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ConflictType
import com.nijoush.app.domain.model.ProvenanceSource
import com.nijoush.app.domain.model.SaltSnapshot

enum class OrderSafetyStatus {
    OK,
    SWAP_WARNING,
    CAUTION,
    NOT_OK,
}

enum class HomeMedDecision {
    UNDECIDED,
    CONTINUE,
    HOLD,
    STOP,
}

data class ClinicalAlert(
    val alertId: String,
    val conflictType: ConflictType,
    val severity: String, // "CRITICAL", "MODERATE", or "INFO"
    val provenanceSource: ProvenanceSource,
    val ruleOrSourceId: String,
    val title: String,
    val clinicalSummary: String,
    val recommendedAction: String,
    val matchedHomeItemId: String? = null,
    val matchedHomeBrand: String? = null,
    val isPartialSplit: Boolean = false,
)

data class EightPointCheckResult(
    val checkNumber: Int,
    val checkName: String,
    val passed: Boolean,
    val detail: String,
    val provenance: ProvenanceSource,
)

data class DoctorOrderItem(
    val localId: String,
    val refDrugId: Long? = null,
    val brandName: String,
    val salts: List<SaltSnapshot>,
    val doseText: String,
    val frequencyCode: String = "1-0-0",
    val timingInstruction: String? = null,
    val durationDays: Int? = null,
    val captureSource: CaptureSource = CaptureSource.DOCTOR_VOICE_AI,
    val isCdscoBanned: Boolean = false,
    val banNotificationRef: String? = null,
    val safetyStatus: OrderSafetyStatus = OrderSafetyStatus.OK,
    val alerts: List<ClinicalAlert> = emptyList(),
    val matchedHomeSwapIds: List<String> = emptyList(),
    val autoStopHomeSwap: Boolean = true,
    val overrideReason: String? = null,
    val recommendedTiming: String? = null,
)

data class HomeMedReviewItem(
    val homeItem: MedicationItemEntity,
    val salts: List<SaltSnapshot>,
    val alerts: List<ClinicalAlert>,
    val isOmittedFromDraft: Boolean,
    val isAutoStoppedBySwap: Boolean,
    val swappedByBrand: String? = null,
    val decision: HomeMedDecision = HomeMedDecision.UNDECIDED,
) {
    val hasCriticalHazard: Boolean
        get() = alerts.any { it.severity == "CRITICAL" }

    val requiresClinicianDecision: Boolean
        get() = !isAutoStoppedBySwap && (isOmittedFromDraft || alerts.any { it.severity == "CRITICAL" })
}

data class BaselineAuditResult(
    val auditedHomeItems: List<HomeMedReviewItem>,
    val criticalHazards: List<HomeMedReviewItem>,
    val heldHomeItems: List<HomeMedReviewItem>,
    val summaryBanner: String?,
)

data class ReconciliationSummary(
    val evaluatedDraftItems: List<DoctorOrderItem>,
    val unresolvedCriticalItems: List<DoctorOrderItem>,
    val homeMedReviews: List<HomeMedReviewItem>,
    val confirmedSwaps: List<Pair<String, String>>,
    val eightPointChecks: List<EightPointCheckResult> = emptyList(),
    val canApproveOrder: Boolean,
    val blockingReason: String?,
)
