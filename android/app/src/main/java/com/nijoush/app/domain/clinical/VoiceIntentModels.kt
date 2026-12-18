package com.nijoush.app.domain.clinical

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class VoiceActionType {
    ADD_DRUG,
    REPLACE_DRUG,
    REMOVE_DRUG,
    STOP_HOME_DRUG,
    HOLD_DRUG,
    RESTART_DRUG,
    UPDATE_DOSE,
    ASK_ALTERNATIVE,
}

@Serializable
data class DoctorVoiceAction(
    @SerialName("type") val type: VoiceActionType,
    @SerialName("brand_query") val brandQuery: String? = null,
    @SerialName("target_brand") val targetBrand: String? = null,
    @SerialName("new_brand_query") val newBrandQuery: String? = null,
    @SerialName("frequency_code") val frequencyCode: String? = null,
    @SerialName("timing_instruction") val timingInstruction: String? = null,
    @SerialName("duration_days") val durationDays: Int? = null,
    @SerialName("reason") val reason: String? = null,
)

@Serializable
data class DoctorVoiceIntentResponse(
    @SerialName("transcript") val transcript: String = "",
    @SerialName("detected_language") val detectedLanguage: String = "en-IN",
    @SerialName("actions") val actions: List<DoctorVoiceAction> = emptyList(),
    @SerialName("suggested_alternatives") val suggestedAlternatives: List<String> = emptyList(),
)
