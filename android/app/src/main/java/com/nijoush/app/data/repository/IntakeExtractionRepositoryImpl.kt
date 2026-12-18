package com.nijoush.app.data.repository

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.nijoush.app.data.ai.ImageSanitizer
import com.nijoush.app.data.ai.OfflineMedicationParser
import com.nijoush.app.data.ai.SanitizedImageResult
import com.nijoush.app.data.ai.agent.LiteRtLmEngineManager
import com.nijoush.app.data.remote.VertexAiExpressClient
import com.nijoush.app.domain.clinical.MatchDecisionBand
import com.nijoush.app.domain.clinical.MathematicalDrugMatcher
import com.nijoush.app.domain.model.CaptureSource
import com.nijoush.app.domain.model.ExtractionMode
import com.nijoush.app.domain.model.GroundedIntakeMedicine
import com.nijoush.app.domain.model.IntakeExtractionResult
import com.nijoush.app.domain.model.IntakeVisionResult
import com.nijoush.app.domain.model.RawExtractedMedicine
import com.nijoush.app.domain.model.RawVoiceExtractionResponse
import com.nijoush.app.domain.repository.DrugReferenceRepository
import com.nijoush.app.domain.repository.IntakeExtractionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import kotlin.math.min

class IntakeExtractionRepositoryImpl(
    private val context: Context,
    private val drugRepo: DrugReferenceRepository,
    private val vertexClient: VertexAiExpressClient = VertexAiExpressClient(),
    private val liteRtManager: LiteRtLmEngineManager? = null,
    private val drugMatcher: MathematicalDrugMatcher = MathematicalDrugMatcher(drugRepo),
) : IntakeExtractionRepository {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun extractFromImageUris(
        uris: List<Uri>,
        captureSource: CaptureSource,
    ): IntakeExtractionResult = extractFromImageUris(uris, captureSource, preferOnline = true)

    override suspend fun extractFromImageUris(
        uris: List<Uri>,
        captureSource: CaptureSource,
        preferOnline: Boolean,
    ): IntakeExtractionResult {
        if (uris.isEmpty()) {
            return IntakeExtractionResult(
                if (preferOnline && vertexClient.isConfigured) ExtractionMode.VERTEX_AI else resolveOfflineImageMode(),
                emptyList(),
            )
        }
        val firstPreview = uris.first().toString()

        // 1. Pre-check & sanitize every image (<40ms Laplacian blur + pure JPEG <= 896px + EXIF/PHI strip)
        val cleanImages = mutableListOf<SanitizedImageResult.Clean>()
        var blurryReason: String? = null
        for (uri in uris) {
            when (val res = ImageSanitizer.sanitizeUriForIntake(context, uri)) {
                is SanitizedImageResult.Clean -> cleanImages += res
                is SanitizedImageResult.Blurry -> {
                    if (blurryReason == null) blurryReason = res.reason
                }
            }
        }
        if (cleanImages.isEmpty()) {
            return IntakeExtractionResult(
                mode = if (preferOnline && vertexClient.isConfigured) ExtractionMode.VERTEX_AI else resolveOfflineImageMode(),
                medicines = emptyList(),
                fallbackReason = blurryReason ?: "Image is too blurry to read. Retake in bright light.",
                isRejected = true,
                rejectionReason = blurryReason ?: "Image is too blurry to read. Retake in bright light.",
            )
        }

        // 2. Primary Online Path (when user has Online selected & Vertex AI key configured)
        if (preferOnline && vertexClient.isConfigured) {
            val cloudAttempt = runCatching {
                val visionRes = vertexClient.extractIntakeVision(cleanImages.map { it.base64 })
                evaluateIntakeVisionResult(
                    visionResult = visionRes,
                    mode = ExtractionMode.VERTEX_AI,
                    captureSource = captureSource,
                    previewPath = firstPreview,
                )
            }
            if (cloudAttempt.isSuccess) {
                return cloudAttempt.getOrThrow()
            }
            val reason = cloudAttempt.exceptionOrNull()?.message ?: "Cloud unavailable"
            return runOfflineVisionOrFallback(
                cleanImages = cleanImages,
                uris = uris,
                captureSource = captureSource,
                firstPreview = firstPreview,
                reason = reason,
            )
        }

        // 3. Offline Path: Gemma 4 E2B Vision (if .litertlm present) -> ML Kit Basic OCR fallback ONLY if absent
        return runOfflineVisionOrFallback(
            cleanImages = cleanImages,
            uris = uris,
            captureSource = captureSource,
            firstPreview = firstPreview,
            reason = if (!preferOnline) "Offline mode selected" else "Offline mode",
        )
    }

    private suspend fun runOfflineVisionOrFallback(
        cleanImages: List<SanitizedImageResult.Clean>,
        uris: List<Uri>,
        captureSource: CaptureSource,
        firstPreview: String,
        reason: String,
    ): IntakeExtractionResult {
        val mgr = liteRtManager
        if (mgr != null && mgr.isModelAvailable()) {
            val gemmaAttempt = runCatching {
                val allMeds = mutableListOf<RawExtractedMedicine>()
                var rejectedMsg: String? = null
                var anyValid = false

                for (clean in cleanImages) {
                    val rawJson = mgr.extractIntakeVisionRawJson(
                        systemPrompt = VertexAiExpressClient.INTAKE_VISION_SYSTEM_PROMPT,
                        promptInstruction = VertexAiExpressClient.INTAKE_VISION_PROMPT,
                        jpegBytes = clean.jpegBytes,
                    ).getOrThrow()
                    val repaired = LiteRtLmEngineManager.extractAndRepairJsonObject(rawJson)
                    val visionRes = lenientJson.decodeFromString(IntakeVisionResult.serializer(), repaired)
                    if (!visionRes.isValidMedicalImage) {
                        rejectedMsg = visionRes.rejectionReason
                            ?: "Photo does not look like a medicine strip or prescription (${visionRes.imageType})."
                    } else {
                        anyValid = true
                        allMeds += visionRes.medicines
                    }
                }

                if (!anyValid && rejectedMsg != null) {
                    return@runCatching IntakeExtractionResult(
                        mode = ExtractionMode.OFFLINE_GEMMA_4_E2B,
                        medicines = emptyList(),
                        fallbackReason = rejectedMsg,
                        isRejected = true,
                        rejectionReason = rejectedMsg,
                    )
                }

                val grounded = groundRawMedicines(allMeds, captureSource, previewPath = firstPreview)
                IntakeExtractionResult(
                    mode = ExtractionMode.OFFLINE_GEMMA_4_E2B,
                    medicines = grounded,
                    fallbackReason = if (grounded.isEmpty()) "No medicine names matched in image." else null,
                )
            }
            if (gemmaAttempt.isSuccess) {
                return gemmaAttempt.getOrThrow()
            }
        }

        // Basic OCR fallback ONLY when offline & no .litertlm on disk (or native vision unavailable)
        return runOfflineMlKitFallback(uris, captureSource, firstPreview, reason)
    }

    private suspend fun runOfflineMlKitFallback(
        uris: List<Uri>,
        captureSource: CaptureSource,
        firstPreview: String,
        reason: String,
    ): IntakeExtractionResult {
        val allText = buildString {
            for (uri in uris) {
                val text = runCatching {
                    OfflineMedicationParser.recognizeTextFromUri(context, uri)
                }.getOrDefault("")
                if (text.isNotBlank()) {
                    appendLine(text)
                }
            }
        }
        val parsed = OfflineMedicationParser.parseLines(allText, baseConfidence = 0.78f)
        val grounded = groundRawMedicines(parsed, captureSource, previewPath = firstPreview)
        return IntakeExtractionResult(
            mode = ExtractionMode.OFFLINE_FALLBACK,
            medicines = grounded,
            fallbackReason = "Offline · Basic OCR ($reason)",
        )
    }

    override suspend fun extractFromAudioFile(audioFile: File): IntakeExtractionResult =
        extractFromAudioFile(audioFile, preferOnline = true)

    override suspend fun extractFromAudioFile(
        audioFile: File,
        preferOnline: Boolean,
    ): IntakeExtractionResult {
        if (!audioFile.exists() || audioFile.length() <= 44L) {
            return IntakeExtractionResult(
                mode = resolveOfflineImageMode(),
                medicines = emptyList(),
                fallbackReason = "Empty audio recording",
            )
        }
        val mimeType = if (audioFile.extension.equals("wav", ignoreCase = true)) "audio/wav" else "audio/mp4"

        if (preferOnline && vertexClient.isConfigured) {
            val cloudAttempt = runCatching {
                val audioB64 = withContext(Dispatchers.IO) {
                    Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
                }
                val resp = vertexClient.extractFromAudio(audioB64, mimeType)
                val grounded = groundRawMedicines(
                    rawList = resp.medicines,
                    captureSource = CaptureSource.VOICE_NOTE,
                    transcriptSnippet = resp.transcript,
                )
                IntakeExtractionResult(
                    mode = ExtractionMode.VERTEX_AI,
                    medicines = grounded,
                    transcript = resp.transcript,
                    detectedLanguage = resp.detectedLanguage,
                )
            }
            if (cloudAttempt.isSuccess) {
                return cloudAttempt.getOrThrow()
            }
        }

        // Offline Gemma 4 E2B Audio on 16kHz PCM WAV
        val mgr = liteRtManager
        if (mgr != null && mgr.isModelAvailable() && audioFile.extension.equals("wav", ignoreCase = true)) {
            val gemmaAudio = runCatching {
                val rawJson = mgr.extractIntakeAudioRawJson(
                    systemPrompt = "You are a multilingual Indian clinical intake parser. Output ONLY valid JSON.",
                    promptInstruction = VertexAiExpressClient.AUDIO_EXTRACTION_PROMPT,
                    audioWavFile = audioFile,
                ).getOrThrow()
                val repaired = LiteRtLmEngineManager.extractAndRepairJsonObject(rawJson)
                val resp = lenientJson.decodeFromString(RawVoiceExtractionResponse.serializer(), repaired)
                val grounded = groundRawMedicines(
                    rawList = resp.medicines,
                    captureSource = CaptureSource.VOICE_NOTE,
                    transcriptSnippet = resp.transcript,
                )
                IntakeExtractionResult(
                    mode = ExtractionMode.OFFLINE_GEMMA_4_E2B,
                    medicines = grounded,
                    transcript = resp.transcript,
                    detectedLanguage = resp.detectedLanguage,
                )
            }
            if (gemmaAudio.isSuccess) {
                return gemmaAudio.getOrThrow()
            }
        }

        return IntakeExtractionResult(
            mode = ExtractionMode.OFFLINE_FALLBACK,
            medicines = emptyList(),
            fallbackReason = "Offline · Basic OCR (use Android speech input)",
        )
    }

    override suspend fun extractFromOfflineTranscript(transcript: String): IntakeExtractionResult {
        val parsed = OfflineMedicationParser.parseLines(transcript, baseConfidence = 0.80f)
        val grounded = groundRawMedicines(
            rawList = parsed,
            captureSource = CaptureSource.VOICE_NOTE,
            transcriptSnippet = transcript,
        )
        return IntakeExtractionResult(
            mode = ExtractionMode.OFFLINE_FALLBACK,
            medicines = grounded,
            transcript = transcript,
            detectedLanguage = "en-IN",
        )
    }

    override suspend fun groundManualBrandSelection(
        drugId: Long,
        frequencyCode: String,
        timingInstruction: String?,
    ): GroundedIntakeMedicine? {
        val resolved = drugRepo.getDrugWithSalts(drugId) ?: return null
        val banInfo = drugRepo.checkCdscoBan(resolved.salts.map { it.canonicalSalt })
        val hasMcg = resolved.salts.any { it.unit.equals("mcg", ignoreCase = true) || it.unit.equals("ug", ignoreCase = true) }
        return GroundedIntakeMedicine(
            localId = UUID.randomUUID().toString(),
            brandName = resolved.drug.brandName,
            rawText = resolved.drug.brandName,
            strengthText = resolved.salts.joinToString(" + ") { it.displayStrength },
            frequencyCode = frequencyCode,
            timingInstruction = timingInstruction,
            route = "Oral",
            captureSource = CaptureSource.MANUAL_ENTRY,
            refDrugId = resolved.drug.drugId,
            matchedBrandName = resolved.drug.brandName,
            salts = resolved.salts,
            isCdscoBanned = resolved.drug.isCdscoBanned || banInfo != null,
            banNotificationRef = resolved.drug.banNotificationRef ?: banInfo?.gazetteRef,
            hasMcgUnitCheck = hasMcg,
            candidateMatches = listOf(resolved),
            confidence = 1.0f,
            requiresVerification = false,
            humanVerified = true,
            takingAsPrescribed = true,
        )
    }

    suspend fun evaluateIntakeVisionResult(
        visionResult: IntakeVisionResult,
        mode: ExtractionMode,
        captureSource: CaptureSource,
        previewPath: String?,
    ): IntakeExtractionResult {
        if (!visionResult.isValidMedicalImage) {
            val reason = visionResult.rejectionReason
                ?: "Image does not appear to be a medicine strip or prescription (${visionResult.imageType})."
            return IntakeExtractionResult(
                mode = mode,
                medicines = emptyList(),
                fallbackReason = reason,
                isRejected = true,
                rejectionReason = reason,
            )
        }
        val grounded = groundRawMedicines(
            rawList = visionResult.medicines,
            captureSource = captureSource,
            previewPath = previewPath,
        )
        return IntakeExtractionResult(mode = mode, medicines = grounded)
    }

    /**
     * Unified deterministic grounding using [MathematicalDrugMatcher] across Online & Offline paths:
     * - >= 0.90 (and non-mcg): verified directly
     * - 0.70..0.89 (or mcg unit): surfaces top 3 candidates for nurse Verification Sheet
     * - < 0.70: discarded so hallucinated/blurry garbage never enters the list
     */
    override suspend fun groundRawMedicines(
        rawList: List<RawExtractedMedicine>,
        captureSource: CaptureSource,
        previewPath: String?,
        transcriptSnippet: String?,
    ): List<GroundedIntakeMedicine> {
        val grounded = mutableListOf<GroundedIntakeMedicine>()
        for (raw in rawList) {
            val query = buildQueryString(raw)
            val match = drugMatcher.resolve(query)
            if (match.band == MatchDecisionBand.REJECTED_NOISE || match.bestMatch == null) {
                continue
            }
            val best = match.bestMatch
            val candidates = match.topCandidates

            val banInfo = drugRepo.checkCdscoBan(best.salts.map { s -> s.canonicalSalt })
            val hasMcg = best.salts.any {
                it.unit.equals("mcg", ignoreCase = true) || it.unit.equals("ug", ignoreCase = true)
            } || (raw.strengthText?.contains("mcg", ignoreCase = true) == true)

            val combinedConfidence = min(raw.ocrConfidence.coerceIn(0f, 1f), match.bestScore)
            val needsVerification = (match.band == MatchDecisionBand.NEEDS_VERIFICATION) ||
                combinedConfidence < 0.90f ||
                hasMcg

            val normFreq = OfflineMedicationParser.normalizeFrequency(raw.frequencyCode) ?: "1-0-0"
            val normTiming = OfflineMedicationParser.normalizeTiming(raw.timingInstruction) ?: raw.timingInstruction

            grounded += GroundedIntakeMedicine(
                localId = UUID.randomUUID().toString(),
                brandName = best.drug.brandName,
                rawText = raw.rawText.ifBlank { raw.brandName },
                strengthText = raw.strengthText ?: best.salts.joinToString(" + ") { it.displayStrength },
                frequencyCode = normFreq,
                timingInstruction = normTiming,
                route = raw.route?.takeIf { it.isNotBlank() } ?: "Oral",
                captureSource = captureSource,
                sourcePreviewPath = previewPath,
                voiceTranscriptSnippet = transcriptSnippet,
                refDrugId = best.drug.drugId,
                matchedBrandName = best.drug.brandName,
                salts = best.salts,
                isCdscoBanned = best.drug.isCdscoBanned || banInfo != null,
                banNotificationRef = best.drug.banNotificationRef ?: banInfo?.gazetteRef,
                hasMcgUnitCheck = hasMcg,
                candidateMatches = candidates,
                confidence = combinedConfidence,
                requiresVerification = needsVerification,
                humanVerified = !needsVerification,
                takingAsPrescribed = true,
            )
        }
        return grounded
    }

    private fun resolveOfflineImageMode(): ExtractionMode =
        if (liteRtManager?.isModelAvailable() == true) {
            ExtractionMode.OFFLINE_GEMMA_4_E2B
        } else {
            ExtractionMode.OFFLINE_FALLBACK
        }

    private fun buildQueryString(raw: RawExtractedMedicine): String {
        val brand = raw.brandName.trim()
        val strength = raw.strengthText?.trim().orEmpty()
        if (strength.isEmpty()) return brand
        val numToken = Regex("\\d+").find(strength)?.value ?: return brand
        return if (brand.contains(numToken)) brand else "$brand $numToken"
    }
}
