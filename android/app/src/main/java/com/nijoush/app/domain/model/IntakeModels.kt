package com.nijoush.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class ExtractionMode {
    VERTEX_AI,
    OFFLINE_GEMMA_4_E2B,
    OFFLINE_FALLBACK,
    MANUAL,
}

@Serializable
data class RawExtractedMedicine(
    @SerialName("brand_name") val brandName: String,
    @SerialName("raw_text") val rawText: String = "",
    @SerialName("strength_text") val strengthText: String? = null,
    @SerialName("frequency_code") val frequencyCode: String? = null,
    @SerialName("timing_instruction") val timingInstruction: String? = null,
    @SerialName("route") val route: String? = "Oral",
    @SerialName("ocr_confidence") val ocrConfidence: Float = 0.85f,
)

@Serializable
data class IntakeVisionResult(
    @SerialName("is_valid_medical_image") val isValidMedicalImage: Boolean = true,
    @SerialName("image_type") val imageType: String = "STRIP",
    @SerialName("rejection_reason") val rejectionReason: String? = null,
    @SerialName("medicines") val medicines: List<RawExtractedMedicine> = emptyList(),
)

@Serializable
data class RawVoiceExtractionResponse(
    @SerialName("transcript") val transcript: String = "",
    @SerialName("detected_language") val detectedLanguage: String = "en-IN",
    @SerialName("medicines") val medicines: List<RawExtractedMedicine> = emptyList(),
)

data class GroundedIntakeMedicine(
    val localId: String,
    val brandName: String,
    val rawText: String,
    val strengthText: String?,
    val frequencyCode: String,
    val timingInstruction: String?,
    val route: String,
    val captureSource: CaptureSource,
    val sourcePreviewPath: String? = null,
    val voiceTranscriptSnippet: String? = null,
    val refDrugId: Long? = null,
    val matchedBrandName: String? = null,
    val salts: List<SaltSnapshot> = emptyList(),
    val isCdscoBanned: Boolean = false,
    val banNotificationRef: String? = null,
    val hasMcgUnitCheck: Boolean = false,
    val candidateMatches: List<DrugWithSalts> = emptyList(),
    val confidence: Float,
    val requiresVerification: Boolean,
    val humanVerified: Boolean,
    val takingAsPrescribed: Boolean = true,
)

data class IntakeExtractionResult(
    val mode: ExtractionMode,
    val medicines: List<GroundedIntakeMedicine>,
    val transcript: String? = null,
    val detectedLanguage: String? = null,
    val fallbackReason: String? = null,
    val isRejected: Boolean = false,
    val rejectionReason: String? = null,
)
