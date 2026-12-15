package com.nijoush.app.data.remote

import com.nijoush.app.data.ai.PiiRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional Zero-PHI GCP Cloud Run HTTP Client (SPEC.md §3.5).
 * Core clinical reconciliation NEVER requires network access; when enabled, all payloads
 * are locally scrubbed by `PiiRedactor` and flagged `pii_redacted = true`.
 */
class GcpCloudBoostClient(
    private val baseUrl: String
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class HandwritingBoostRequest(
        @SerialName("request_id") val requestId: String,
        @SerialName("cropped_line_image_b64") val croppedLineImageB64: String,
        @SerialName("ocr_hint") val ocrHint: String? = null,
        @SerialName("ocr_confidence") val ocrConfidence: Double,
        @SerialName("pii_redacted") val piiRedacted: Boolean = true
    )

    @Serializable
    data class HandwritingBoostResponse(
        @SerialName("request_id") val requestId: String,
        @SerialName("candidate_drug_text") val candidateDrugText: String,
        @SerialName("confidence") val confidence: Double,
        @SerialName("provider") val provider: String,
        @SerialName("model_id") val modelId: String,
        @SerialName("zero_phi_verified") val zeroPhiVerified: Boolean
    )

    @Serializable
    data class PatientAudioRequest(
        @SerialName("text") val text: String,
        @SerialName("language_code") val languageCode: String,
        @SerialName("speaking_rate") val speakingRate: Double = 0.95
    )

    @Serializable
    data class PatientAudioResponse(
        @SerialName("language_code") val languageCode: String,
        @SerialName("audio_b64") val audioB64: String? = null,
        @SerialName("mime_type") val mimeType: String = "audio/mp3",
        @SerialName("provider") val provider: String,
        @SerialName("fallback_required") val fallbackRequired: Boolean = true
    )

    @Serializable
    data class DrugDbVersionResponse(
        @SerialName("db_version") val dbVersion: String,
        @SerialName("schema_version") val schemaVersion: String,
        @SerialName("drug_count") val drugCount: Int,
        @SerialName("triple_fdc_count") val tripleFdcCount: Int,
        @SerialName("banned_fdc_count") val bannedFdcCount: Int,
        @SerialName("updated_at_utc") val updatedAtUtc: String,
        @SerialName("sha256") val sha256: String? = null
    )

    fun isConfigured(): Boolean = baseUrl.isNotBlank()

    suspend fun requestHandwritingBoost(
        requestId: String,
        croppedLineImageB64: String,
        ocrHint: String?,
        ocrConfidence: Double
    ): Result<HandwritingBoostResponse> = withContext(Dispatchers.IO) {
        runCatching {
            require(baseUrl.isNotBlank()) { "Cloud boost URL not configured (running 100% offline)." }
            require(croppedLineImageB64.isNotBlank()) { "Cropped line image cannot be empty." }

            val sanitizedHint = ocrHint?.let { PiiRedactor.redact(it).sanitizedText }
            if (sanitizedHint != null && PiiRedactor.containsSensitivePii(sanitizedHint)) {
                throw IllegalStateException("Zero-PHI block: residual PII detected after local redaction.")
            }

            val payload = HandwritingBoostRequest(
                requestId = requestId,
                croppedLineImageB64 = croppedLineImageB64,
                ocrHint = sanitizedHint,
                ocrConfidence = ocrConfidence,
                piiRedacted = true
            )
            val responseJson = postJson("${baseUrl.trimEnd('/')}/v1/handwriting-boost", json.encodeToString(payload))
            json.decodeFromString<HandwritingBoostResponse>(responseJson)
        }
    }

    suspend fun requestPatientAudio(
        text: String,
        languageCode: String,
        speakingRate: Double = 0.95
    ): Result<PatientAudioResponse> = withContext(Dispatchers.IO) {
        runCatching {
            require(baseUrl.isNotBlank()) { "Cloud TTS URL not configured (using offline Android TTS)." }
            val redacted = PiiRedactor.redact(text).sanitizedText
            require(redacted.length in 1..1500) { "Audio text must be 1..1500 characters." }

            val payload = PatientAudioRequest(
                text = redacted,
                languageCode = languageCode,
                speakingRate = speakingRate
            )
            val responseJson = postJson("${baseUrl.trimEnd('/')}/v1/patient-audio", json.encodeToString(payload))
            json.decodeFromString<PatientAudioResponse>(responseJson)
        }
    }

    suspend fun fetchDrugDbVersion(): Result<DrugDbVersionResponse> = withContext(Dispatchers.IO) {
        runCatching {
            require(baseUrl.isNotBlank()) { "Cloud URL not configured." }
            val conn = (URL("${baseUrl.trimEnd('/')}/v1/drug-db/version").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) error("HTTP $code from /v1/drug-db/version")
                val body = conn.inputStream.bufferedReader().readText()
                json.decodeFromString<DrugDbVersionResponse>(body)
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun postJson(endpoint: String, body: String): String {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 12000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        return try {
            conn.outputStream.bufferedWriter().use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) error("Cloud Boost HTTP $code: $text")
            text
        } finally {
            conn.disconnect()
        }
    }
}
