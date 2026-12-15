package com.nijoush.app.export

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.nijoush.app.domain.engine.ReconciliationResult
import com.nijoush.app.domain.engine.Severity
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates an offline NABH 6th Edition Medication Reconciliation (MOM) Audit PDF
 * using native `android.graphics.pdf.PdfDocument` (zero external PDF dependencies).
 */
class NabhPdfGenerator(private val context: Context) {

    fun generate(
        result: ReconciliationResult,
        signingDoctorName: String,
        registrationNumber: String
    ): File {
        val document = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 40f
        var pageNumber = 1

        var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var y = 48f

        val titlePaint = Paint().apply {
            color = Color.parseColor("#0B3B49")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.parseColor("#5C6B7A")
            textSize = 10f
            isAntiAlias = true
        }
        val sectionPaint = Paint().apply {
            color = Color.parseColor("#0D141C")
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#0D141C")
            textSize = 9.5f
            isAntiAlias = true
        }
        val monoPaint = Paint().apply {
            color = Color.parseColor("#0B3B49")
            textSize = 8.5f
            typeface = Typeface.MONOSPACE
            isAntiAlias = true
        }
        val dividerPaint = Paint().apply {
            color = Color.parseColor("#DDE5ED")
            strokeWidth = 1f
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > pageHeight - 56f) {
                document.finishPage(page)
                pageNumber++
                page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                canvas = page.canvas
                y = 48f
            }
        }

        fun drawWrapped(text: String, x: Float, maxWidth: Float, paint: Paint, lineHeight: Float = 13f) {
            val words = text.split(" ")
            var line = StringBuilder()
            for (word in words) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(candidate) > maxWidth) {
                    ensureSpace(lineHeight)
                    canvas.drawText(line.toString(), x, y, paint)
                    y += lineHeight
                    line = StringBuilder(word)
                } else {
                    line = StringBuilder(candidate)
                }
            }
            if (line.isNotEmpty()) {
                ensureSpace(lineHeight)
                canvas.drawText(line.toString(), x, y, paint)
                y += lineHeight
            }
        }

        // Header
        canvas.drawText("NIJOUSH — NABH 6th Ed. Medication Reconciliation Sheet", margin, y, titlePaint)
        y += 16f
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        canvas.drawText(
            "Generated Offline: $timestamp | DB: ${result.dbVersion} | NABH Ready: ${if (result.nabhReady) "YES" else "PENDING"}",
            margin,
            y,
            subtitlePaint
        )
        y += 12f
        canvas.drawLine(margin, y, pageWidth - margin, y, dividerPaint)
        y += 18f

        // Patient Context (Zero-PHI alias)
        val ctx = result.patientContext
        canvas.drawText("Patient Context (Ward Alias)", margin, y, sectionPaint)
        y += 14f
        drawWrapped(
            "Alias: ${ctx.patientAlias} | Age/Sex: ${ctx.ageYears}y / ${ctx.sex.name} | eGFR: ${ctx.egfrMlMin?.toString() ?: "N/A"} mL/min",
            margin,
            pageWidth - 2 * margin,
            bodyPaint
        )
        drawWrapped(
            "Allergies: ${ctx.allergies.ifEmpty { listOf("None reported") }.joinToString(", ")} | Conditions: ${ctx.conditions.ifEmpty { listOf("None") }.joinToString(", ")}",
            margin,
            pageWidth - 2 * margin,
            bodyPaint
        )
        y += 8f

        // Summary Bar
        val sc = result.summaryCounts
        canvas.drawText("Reconciliation Summary", margin, y, sectionPaint)
        y += 14f
        canvas.drawText(
            "CRITICAL: ${sc.critical}   MODERATE: ${sc.moderate}   MATCHED: ${sc.matched}   OMITTED: ${sc.omitted}   BRAND SWITCH: ${sc.brandSwitchOverlaps}",
            margin,
            y,
            monoPaint
        )
        y += 16f
        canvas.drawLine(margin, y, pageWidth - margin, y, dividerPaint)
        y += 18f

        // Findings
        canvas.drawText("Clinical Findings & Provenance", margin, y, sectionPaint)
        y += 14f
        for (finding in result.diffFindings) {
            ensureSpace(52f)
            val badgePaint = Paint(sectionPaint).apply {
                textSize = 10f
                color = when (finding.severity) {
                    Severity.CRITICAL -> Color.parseColor("#D92D4B")
                    Severity.MODERATE -> Color.parseColor("#C97A10")
                    Severity.INFO -> Color.parseColor("#22B8B0")
                }
            }
            canvas.drawText("[${finding.severity.name} • ${finding.findingType.name}] ${finding.title}", margin, y, badgePaint)
            y += 13f
            drawWrapped(finding.clinicalDetail, margin + 8f, pageWidth - 2 * margin - 8f, bodyPaint)
            drawWrapped("Action: ${finding.recommendedAction}", margin + 8f, pageWidth - 2 * margin - 8f, subtitlePaint)
            drawWrapped("Provenance: ${finding.provenance.sourceType.name} (${finding.provenance.sourceId})", margin + 8f, pageWidth - 2 * margin - 8f, monoPaint)
            y += 6f
        }

        // Doctor Sign-Off
        ensureSpace(70f)
        y += 10f
        canvas.drawLine(margin, y, pageWidth - margin, y, dividerPaint)
        y += 18f
        canvas.drawText("Clinician Sign-Off (Human-in-the-Loop Verification)", margin, y, sectionPaint)
        y += 15f
        canvas.drawText(
            "Signed by: ${signingDoctorName.ifBlank { "Attending Resident" }}   Reg No: ${registrationNumber.ifBlank { "Pending" }}   Timestamp: $timestamp",
            margin,
            y,
            bodyPaint
        )

        document.finishPage(page)

        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeAlias = ctx.patientAlias.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "patient" }
        val outFile = File(exportDir, "nabh_medrec_${safeAlias}.pdf")
        FileOutputStream(outFile).use { stream ->
            document.writeTo(stream)
        }
        document.close()
        return outFile
    }
}
