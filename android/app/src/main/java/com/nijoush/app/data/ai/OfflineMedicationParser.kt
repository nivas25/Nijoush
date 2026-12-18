package com.nijoush.app.data.ai

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nijoush.app.domain.model.RawExtractedMedicine
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Real on-device Google ML Kit Text Recognition v2 + deterministic Indian prescription line parser.
 * Used automatically whenever device is offline or Vertex AI is unreachable.
 */
object OfflineMedicationParser {

    private val prefixRegex = Regex("^(?:tab\\.?|tablet|cap\\.?|capsule|syp\\.?|syrup|inj\\.?|ointment|drop|drops)\\s+", RegexOption.IGNORE_CASE)
    private val freqRegex = Regex("\\b(1-0-0|1-0-1|1-1-1|0-0-1|0-1-0|OD|BD|BID|TDS|TID|HS|QID|SOS|PRN)\\b", RegexOption.IGNORE_CASE)
    private val timingRegex = Regex("\\b(AC|PC|before food|after food|empty stomach)\\b", RegexOption.IGNORE_CASE)
    private val strengthRegex = Regex("\\b(\\d+(?:\\.\\d+)?\\s*(?:mg|mcg|ug|g|gm|ml|iu)(?:/\\d+(?:\\.\\d+)?\\s*(?:mg|mcg|ml))?)\\b", RegexOption.IGNORE_CASE)
    private val trailingNumRegex = Regex("\\b(\\d{2,4})$")

    suspend fun recognizeTextFromUri(context: Context, uri: Uri): String =
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromFilePath(context, uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    recognizer.close()
                    if (cont.isActive) cont.resume(result.text)
                }
                .addOnFailureListener { err ->
                    recognizer.close()
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }

    fun parseLines(rawText: String, baseConfidence: Float = 0.78f): List<RawExtractedMedicine> {
        val lines = rawText
            .split(Regex("[\\r\\n,;]+"))
            .map { it.trim() }
            .filter { it.length >= 3 }

        val results = mutableListOf<RawExtractedMedicine>()
        for (line in lines) {
            var working = prefixRegex.replace(line, "").trim()

            val freqMatch = freqRegex.find(working)
            val freq = normalizeFrequency(freqMatch?.value)
            if (freqMatch != null) {
                working = working.removeRange(freqMatch.range).trim()
            }

            val timingMatch = timingRegex.find(working)
            val timing = normalizeTiming(timingMatch?.value)
            if (timingMatch != null) {
                working = working.removeRange(timingMatch.range).trim()
            }

            val strengthMatch = strengthRegex.find(working)
            val strength = strengthMatch?.value?.trim()
            val brandQuery = working
                .replace(Regex("\\s+"), " ")
                .trim(' ', '-', '.', ':')

            // Skip obvious non-drug header lines
            if (brandQuery.length < 3 || brandQuery.all { it.isDigit() }) continue
            if (brandQuery.lowercase().startsWith("dr ") || brandQuery.lowercase().contains("hospital")) continue

            // Clean brand query: keep trailing numeric strength like "Thyronorm 50" or "Augmentin 625"
            // while stripping explicit units for FTS lookup if needed
            val cleanedBrand = brandQuery
                .replace(Regex("\\s*(?:mg|mcg|ug|gm|ml|iu)\\b", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+"), " ")
                .trim()

            results += RawExtractedMedicine(
                brandName = cleanedBrand.ifEmpty { brandQuery },
                rawText = line,
                strengthText = strength ?: trailingNumRegex.find(cleanedBrand)?.value,
                frequencyCode = freq,
                timingInstruction = timing,
                route = "Oral",
                ocrConfidence = baseConfidence,
            )
        }
        return results
    }

    fun normalizeFrequency(raw: String?): String? = when (raw?.trim()?.uppercase()) {
        "OD", "1-0-0" -> "1-0-0"
        "BD", "BID", "1-0-1" -> "1-0-1"
        "TDS", "TID", "1-1-1" -> "1-1-1"
        "HS", "0-0-1" -> "0-0-1"
        "0-1-0" -> "0-1-0"
        "SOS", "PRN" -> "SOS"
        else -> null
    }

    fun normalizeTiming(raw: String?): String? = when (raw?.trim()?.lowercase()) {
        "ac", "before food" -> "Before Food"
        "pc", "after food" -> "After Food"
        "empty stomach" -> "Empty Stomach"
        else -> null
    }
}
