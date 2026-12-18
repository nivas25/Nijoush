package com.nijoush.app.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min

sealed class SanitizedImageResult {
    data class Clean(
        val jpegBytes: ByteArray,
        val base64: String,
        val laplacianVariance: Double,
    ) : SanitizedImageResult()

    data class Blurry(
        val laplacianVariance: Double,
        val reason: String,
    ) : SanitizedImageResult()
}

/**
 * Zero-PHI Image Preprocessor:
 * - Decodes raw image -> strips ALL EXIF headers (GPS, camera serial, timestamps).
 * - Fast (<40ms) pure-Kotlin Laplacian variance blur check before sending to cloud or Gemma 4 Vision.
 * - Re-encodes purely as JPEG (longest edge <= 896 px) — never WebP.
 */
object ImageSanitizer {

    const val DEFAULT_MAX_EDGE_PX = 896
    const val DEFAULT_BLUR_VARIANCE_THRESHOLD = 35.0

    suspend fun sanitizeUriForIntake(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int = DEFAULT_MAX_EDGE_PX,
        jpegQuality: Int = 85,
        checkBlur: Boolean = true,
        blurThreshold: Double = DEFAULT_BLUR_VARIANCE_THRESHOLD,
    ): SanitizedImageResult = withContext(Dispatchers.IO) {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to open image URI: $uri")
        sanitizeBytesForIntake(
            rawBytes = rawBytes,
            maxDimensionPx = maxDimensionPx,
            jpegQuality = jpegQuality,
            checkBlur = checkBlur,
            blurThreshold = blurThreshold,
        )
    }

    fun sanitizeBytesForIntake(
        rawBytes: ByteArray,
        maxDimensionPx: Int = DEFAULT_MAX_EDGE_PX,
        jpegQuality: Int = 85,
        checkBlur: Boolean = true,
        blurThreshold: Double = DEFAULT_BLUR_VARIANCE_THRESHOLD,
    ): SanitizedImageResult {
        val original = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: error("Failed to decode image bytes")

        val maxDim = max(original.width, original.height)
        val scaled = if (maxDim > maxDimensionPx) {
            val ratio = maxDimensionPx.toFloat() / maxDim.toFloat()
            val w = (original.width * ratio).toInt().coerceAtLeast(1)
            val h = (original.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(original, w, h, true).also {
                if (it !== original) original.recycle()
            }
        } else {
            original
        }

        val variance = if (checkBlur) computeLaplacianVariance(scaled) else Double.MAX_VALUE
        if (checkBlur && variance < blurThreshold) {
            scaled.recycle()
            return SanitizedImageResult.Blurry(
                laplacianVariance = variance,
                reason = "Photo looks blurry or too dark (sharpness=${String.format("%.1f", variance)}). Please retake in brighter light.",
            )
        }

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
        scaled.recycle()
        val jpegBytes = out.toByteArray()
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        return SanitizedImageResult.Clean(
            jpegBytes = jpegBytes,
            base64 = b64,
            laplacianVariance = variance,
        )
    }

    /**
     * Pure-Kotlin 3x3 Laplacian variance blur detector running on a <=256px grayscale downsample (<15ms).
     */
    fun computeLaplacianVariance(bitmap: Bitmap): Double {
        val maxSide = max(bitmap.width, bitmap.height)
        val patch = if (maxSide > 256) {
            val ratio = 256f / maxSide.toFloat()
            val pw = (bitmap.width * ratio).toInt().coerceAtLeast(3)
            val ph = (bitmap.height * ratio).toInt().coerceAtLeast(3)
            Bitmap.createScaledBitmap(bitmap, pw, ph, true)
        } else {
            bitmap
        }

        val w = patch.width
        val h = patch.height
        val shouldRecycle = patch !== bitmap
        if (w < 3 || h < 3) {
            if (shouldRecycle) patch.recycle()
            return 0.0
        }

        val pixels = IntArray(w * h)
        patch.getPixels(pixels, 0, w, 0, 0, w, h)
        if (shouldRecycle) patch.recycle()

        val luma = DoubleArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = 0.299 * r + 0.587 * g + 0.114 * b
        }

        var count = 0
        var sum = 0.0
        var sumSq = 0.0
        for (y in 1 until (h - 1)) {
            val row = y * w
            for (x in 1 until (w - 1)) {
                val idx = row + x
                // Discrete 3x3 Laplacian kernel: [0,1,0; 1,-4,1; 0,1,0]
                val lap = luma[idx - w] + luma[idx - 1] + luma[idx + 1] + luma[idx + w] - 4.0 * luma[idx]
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return max(0.0, (sumSq / count) - (mean * mean))
    }

    suspend fun uriToSanitizedJpegBase64(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int = DEFAULT_MAX_EDGE_PX,
        jpegQuality: Int = 85,
    ): String = withContext(Dispatchers.IO) {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to open image URI: $uri")
        bytesToSanitizedJpegBase64(rawBytes, maxDimensionPx, jpegQuality)
    }

    suspend fun fileToSanitizedJpegBase64(
        file: File,
        maxDimensionPx: Int = DEFAULT_MAX_EDGE_PX,
        jpegQuality: Int = 85,
    ): String = withContext(Dispatchers.IO) {
        bytesToSanitizedJpegBase64(file.readBytes(), maxDimensionPx, jpegQuality)
    }

    fun bytesToSanitizedJpegBase64(
        rawBytes: ByteArray,
        maxDimensionPx: Int = DEFAULT_MAX_EDGE_PX,
        jpegQuality: Int = 85,
    ): String {
        val res = sanitizeBytesForIntake(
            rawBytes = rawBytes,
            maxDimensionPx = min(maxDimensionPx, DEFAULT_MAX_EDGE_PX),
            jpegQuality = jpegQuality,
            checkBlur = false,
        )
        return (res as SanitizedImageResult.Clean).base64
    }
}
