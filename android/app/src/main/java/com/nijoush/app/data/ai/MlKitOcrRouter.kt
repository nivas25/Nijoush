package com.nijoush.app.data.ai

import android.app.Activity
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nijoush.app.domain.engine.Bucket
import com.nijoush.app.domain.engine.CapturedMedItem
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 3-Bucket ML Kit OCR Router (`HOME`, `VOICE`, `DISCHARGE`) enforcing the `< 0.90` confidence
 * cropped-image nurse confirmation gate (SPEC.md §1, §3.3, §4).
 */
class MlKitOcrRouter {

    data class OcrCapturedLine(
        val item: CapturedMedItem,
        val boundingBox: Rect?,
        val needsNurseConfirmation: Boolean
    )

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun createDocumentScannerClient(activity: Activity) = GmsDocumentScanning.getClient(
        GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(3)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
    )

    suspend fun recognizeAndRoute(
        image: InputImage,
        targetBucket: Bucket,
        cropSourceTag: String? = null
    ): List<OcrCapturedLine> {
        val visionText = processImage(image)
        val lines = mutableListOf<OcrCapturedLine>()

        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val raw = line.text.trim()
                if (raw.length < 3 || isHeaderNoise(raw)) continue

                val redacted = PiiRedactor.redact(raw).sanitizedText
                val lineConfidence = estimateLineConfidence(line)
                val parsedBrand = extractBrandToken(redacted)
                val parsedFreq = parseFrequencyPerDay(redacted)
                val needsConfirm = lineConfidence < NURSE_CONFIDENCE_THRESHOLD

                val itemId = "${targetBucket.name.lowercase()}_${UUID.randomUUID().toString().take(8)}"
                val box = line.boundingBox
                val cropRef = if (box != null) {
                    "${cropSourceTag ?: "scan"}#rect:${box.left},${box.top},${box.right},${box.bottom}"
                } else {
                    cropSourceTag
                }

                lines.add(
                    OcrCapturedLine(
                        item = CapturedMedItem(
                            itemId = itemId,
                            bucket = targetBucket,
                            rawText = redacted,
                            brandQuery = parsedBrand,
                            doseText = extractDoseToken(redacted),
                            frequencyPerDay = parsedFreq,
                            ocrConfidence = lineConfidence,
                            nurseConfirmed = !needsConfirm,
                            cropRef = cropRef
                        ),
                        boundingBox = box,
                        needsNurseConfirmation = needsConfirm
                    )
                )
            }
        }
        return lines
    }

    fun routeManualOrVoiceEntry(
        rawInput: String,
        bucket: Bucket,
        confidence: Double = 1.0
    ): CapturedMedItem {
        val redacted = PiiRedactor.redact(rawInput).sanitizedText
        val needsConfirm = confidence < NURSE_CONFIDENCE_THRESHOLD
        return CapturedMedItem(
            itemId = "${bucket.name.lowercase()}_${UUID.randomUUID().toString().take(8)}",
            bucket = bucket,
            rawText = redacted,
            brandQuery = extractBrandToken(redacted),
            doseText = extractDoseToken(redacted),
            frequencyPerDay = parseFrequencyPerDay(redacted),
            ocrConfidence = confidence,
            nurseConfirmed = !needsConfirm,
            cropRef = null
        )
    }

    private suspend fun processImage(image: InputImage): Text = suspendCancellableCoroutine { cont ->
        textRecognizer.process(image)
            .addOnSuccessListener { result -> cont.resume(result) }
            .addOnFailureListener { exc -> cont.resumeWithException(exc) }
    }

    private fun estimateLineConfidence(line: Text.Line): Double {
        val elements = line.elements
        if (elements.isEmpty()) return 0.75
        val confidences = elements.mapNotNull { el ->
            val c = el.confidence
            if (c in 0f..1f) c.toDouble() else null
        }
        return if (confidences.isNotEmpty()) confidences.min() else 0.85
    }

    private fun isHeaderNoise(raw: String): Boolean {
        val lower = raw.lowercase()
        return lower.startsWith("rx") && raw.length <= 4 ||
            lower.contains("hospital") ||
            lower.contains("discharge summary") ||
            lower.contains("date:") ||
            lower.contains("uhid")
    }

    private fun extractBrandToken(raw: String): String {
        val stripped = raw
            .replace(Regex("(?i)\\b(tab|tablet|cap|capsule|syp|syrup|inj|injury|od|bd|tds|qid|hs|sos|po|iv)\\b\\.?"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return stripped.split(Regex("\\s+")).take(2).joinToString(" ").ifBlank { raw }
    }

    private fun extractDoseToken(raw: String): String? {
        val match = Regex("(?i)\\b\\d+(?:\\.\\d+)?\\s*(?:mg|mcg|g|ml|iu)\\b").find(raw)
        return match?.value
    }

    private fun parseFrequencyPerDay(raw: String): Double {
        val lower = raw.lowercase()
        return when {
            Regex("\\b(tds|tid|thrice|3\\s*times|1-1-1)\\b").containsMatchIn(lower) -> 3.0
            Regex("\\b(bd|bid|twice|2\\s*times|1-0-1)\\b").containsMatchIn(lower) -> 2.0
            Regex("\\b(qid|4\\s*times|1-1-1-1)\\b").containsMatchIn(lower) -> 4.0
            else -> 1.0
        }
    }

    companion object {
        const val NURSE_CONFIDENCE_THRESHOLD = 0.90
    }
}
