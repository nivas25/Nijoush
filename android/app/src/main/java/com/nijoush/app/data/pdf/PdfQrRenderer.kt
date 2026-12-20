package com.nijoush.app.data.pdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

data class ParsedZeroPhiQrMed(
    val brandAndComposition: String,
    val frequencyCode: String? = null,
    val durationTag: String? = null,
)

data class ParsedZeroPhiQr(
    val versionNumber: Int,
    val displayCode: String,
    val dateLabel: String,
    val allergies: List<String>,
    val risks: List<String>,
    val stopMeds: List<String>,
    val activeMeds: List<ParsedZeroPhiQrMed>,
    val heldMeds: List<String>,
)

/**
 * Generates and draws crisp, pure-vector Zero-PHI QR codes onto Android PDF Canvas using ZXing.
 * Payload is clean human-readable structured text (no patient name, bed, phone, or UHID).
 */
object PdfQrRenderer {

    fun encodeZeroPhiText(
        versionNumber: Int,
        displayCode: String,
        dateLabel: String,
        allergies: List<String>,
        risks: List<String>,
        stopMeds: List<HandoverMedEntry>,
        activeMeds: List<HandoverMedEntry>,
        heldMeds: List<HandoverMedEntry> = emptyList(),
    ): String = buildString {
        appendLine("NIJOUSH RX v$versionNumber | ID: $displayCode | $dateLabel")
        if (allergies.isNotEmpty()) {
            val cleanAllergies = allergies
                .map { it.replace(Regex("(?i)\\s*allergy$"), "").trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
            if (cleanAllergies.isNotEmpty()) {
                appendLine("ALLERGIES: ${cleanAllergies.joinToString(", ")}")
            }
        }
        if (risks.isNotEmpty()) {
            appendLine("RISKS: ${risks.distinctBy { it.lowercase() }.joinToString(", ")}")
        }
        if (stopMeds.isNotEmpty()) {
            appendLine()
            appendLine("STOP TAKING:")
            stopMeds.forEach { med ->
                val saltPart = if (med.saltsFormatted.isNotBlank()) " (${med.saltsFormatted})" else ""
                appendLine("- ${med.brandName}$saltPart")
            }
        }
        if (activeMeds.isNotEmpty()) {
            appendLine()
            appendLine("ACTIVE MEDICINES:")
            activeMeds.forEach { med ->
                val saltPart = if (med.saltsFormatted.isNotBlank()) " (${med.saltsFormatted})" else ""
                val durPart = med.durationDays?.takeIf { it > 0 }?.let { " | ${it}d" }.orEmpty()
                appendLine("- ${med.brandName}$saltPart | ${med.frequencyCode}$durPart")
            }
        }
        if (heldMeds.isNotEmpty()) {
            appendLine()
            appendLine("HELD:")
            heldMeds.forEach { med ->
                val saltPart = if (med.saltsFormatted.isNotBlank()) " (${med.saltsFormatted})" else ""
                appendLine("- ${med.brandName}$saltPart")
            }
        }
    }.trim()

    fun parseZeroPhiQr(raw: String): ParsedZeroPhiQr {
        val lines = raw.lines().map { it.trim() }
        var version = 1
        var displayCode = ""
        var dateLabel = ""
        val allergies = mutableListOf<String>()
        val risks = mutableListOf<String>()
        val stops = mutableListOf<String>()
        val actives = mutableListOf<ParsedZeroPhiQrMed>()
        val helds = mutableListOf<String>()

        var section = ""
        for (line in lines) {
            if (line.isBlank()) continue
            when {
                line.startsWith("NIJOUSH RX v", ignoreCase = true) -> {
                    val m = Regex("NIJOUSH RX v(\\d+)\\s*\\|\\s*ID:\\s*([^|]+)\\|\\s*(.+)", RegexOption.IGNORE_CASE).find(line)
                    if (m != null) {
                        version = m.groupValues[1].toIntOrNull() ?: 1
                        displayCode = m.groupValues[2].trim()
                        dateLabel = m.groupValues[3].trim()
                    }
                }
                line.startsWith("ALLERGIES:", ignoreCase = true) -> {
                    allergies += line.substringAfter(":").split(",").map { it.trim() }.filter { it.isNotBlank() }
                }
                line.startsWith("RISKS:", ignoreCase = true) -> {
                    risks += line.substringAfter(":").split(",").map { it.trim() }.filter { it.isNotBlank() }
                }
                line.equals("STOP TAKING:", ignoreCase = true) -> section = "STOP"
                line.equals("ACTIVE MEDICINES:", ignoreCase = true) -> section = "ACTIVE"
                line.equals("HELD:", ignoreCase = true) -> section = "HELD"
                line.startsWith("- ") -> {
                    val body = line.removePrefix("- ").trim()
                    when (section) {
                        "STOP" -> stops += body
                        "HELD" -> helds += body
                        "ACTIVE" -> {
                            val parts = body.split("|").map { it.trim() }
                            actives += ParsedZeroPhiQrMed(
                                brandAndComposition = parts.getOrElse(0) { body },
                                frequencyCode = parts.getOrNull(1),
                                durationTag = parts.getOrNull(2),
                            )
                        }
                    }
                }
            }
        }

        return ParsedZeroPhiQr(
            versionNumber = version,
            displayCode = displayCode,
            dateLabel = dateLabel,
            allergies = allergies,
            risks = risks,
            stopMeds = stops,
            activeMeds = actives,
            heldMeds = helds,
        )
    }

    /**
     * Renders ZXing BitMatrix directly as pure vector rectangles (< 2 KB inside PDF, infinitely sharp).
     */
    fun drawQrCode(
        canvas: Canvas,
        payloadText: String,
        left: Float,
        top: Float,
        sizePt: Float,
        moduleColor: Int = Color.parseColor("#0B3B49"),
        tileBgColor: Int = Color.WHITE,
    ) {
        val tileRect = RectF(left, top, left + sizePt, top + sizePt)
        PdfDesignTokens.drawRoundedTonalBox(canvas, tileRect, cornerRadius = 6f, fillColor = tileBgColor)

        val padding = 4f
        val innerSize = (sizePt - padding * 2f).coerceAtLeast(16f)
        val matrix = runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 0,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
            QRCodeWriter().encode(payloadText, BarcodeFormat.QR_CODE, 0, 0, hints)
        }.getOrNull() ?: return

        val matrixW = matrix.width.coerceAtLeast(1)
        val matrixH = matrix.height.coerceAtLeast(1)
        val cellW = innerSize / matrixW
        val cellH = innerSize / matrixH

        val paint = Paint().apply {
            style = Paint.Style.FILL
            color = moduleColor
            isAntiAlias = false
        }

        val originX = left + padding
        val originY = top + padding
        for (y in 0 until matrixH) {
            for (x in 0 until matrixW) {
                if (matrix.get(x, y)) {
                    val rx = originX + x * cellW
                    val ry = originY + y * cellH
                    canvas.drawRect(rx, ry, rx + cellW, ry + cellH, paint)
                }
            }
        }
    }
}
