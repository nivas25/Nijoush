package com.nijoush.app.data.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.nijoush.app.R
import com.nijoush.app.domain.model.DoctorDecision
import com.nijoush.app.domain.model.ProvenanceSource
import com.nijoush.app.domain.model.VersionStatus
import com.nijoush.app.domain.model.VersionType
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/**
 * NABH 6th Edition medication reconciliation audit record (MOM.4-e / AAC.4.a).
 * A4 ruled form. White, obsidian, slate, print grey, and crimson risk marks only.
 * Static Plus Jakarta Sans and Rethink Sans. Sign-off is pinned to the last page.
 */
class NabhAuditPdfGenerator(
    private val context: Context,
    private val backendFactory: () -> PdfDocumentBackend = { AndroidPdfDocumentBackend() },
) {

    private enum class SliceRole { BLOCK, SECTION, TABLE_HEADER, ROW }

    private data class Slice(
        val height: Float,
        val gapBefore: Float,
        val role: SliceRole,
        val tableKey: String?,
        val draw: (Canvas, Float) -> Unit,
    )

    private data class AuditFonts(
        val jakartaSemi: Typeface,
        val jakartaBold: Typeface,
        val rethinkReg: Typeface,
        val rethinkMed: Typeface,
        val rethinkSemi: Typeface,
    )

    fun generate(model: HandoverDocumentModel, outputFile: File): GeneratedPdfArtifact {
        outputFile.parentFile?.mkdirs()
        val fonts = loadFonts()
        val headerTemplates = mutableMapOf<String, Slice>()
        val slices = buildSlices(model, fonts, headerTemplates)
        val pages = paginate(slices, headerTemplates)
        val backend = backendFactory()
        try {
            pages.forEachIndexed { index, page ->
                val handle = backend.startPage(PAGE_W.toInt(), PAGE_H.toInt(), index + 1)
                val canvas = handle.canvas
                canvas.drawRect(0f, 0f, PAGE_W, PAGE_H, fill(White))
                var y = MARGIN_TOP
                if (index > 0) {
                    drawContinuation(canvas, fonts, model, y)
                    y += CONTINUATION_H
                }
                page.forEachIndexed { sliceIndex, slice ->
                    if (sliceIndex > 0) y += slice.gapBefore
                    slice.draw(canvas, y)
                    y += slice.height
                }
                if (index == pages.lastIndex) {
                    drawSignOff(canvas, fonts, model)
                }
                drawMicro(canvas, fonts, model, index + 1, pages.size)
                backend.finishPage(handle)
            }
            FileOutputStream(outputFile).use { backend.writeTo(it) }
        } finally {
            backend.close()
        }
        return GeneratedPdfArtifact(
            file = outputFile,
            pageCount = pages.size.coerceAtLeast(1),
            byteSize = outputFile.length(),
        )
    }

    private fun buildSlices(
        model: HandoverDocumentModel,
        fonts: AuditFonts,
        headers: MutableMap<String, Slice>,
    ): List<Slice> {
        val slices = mutableListOf<Slice>()
        val mastH = measureMasthead(fonts)
        slices += Slice(mastH, 0f, SliceRole.BLOCK, null) { canvas, top ->
            drawMasthead(canvas, fonts, model, top)
        }
        val patientH = measurePatientBox(fonts, model)
        slices += Slice(patientH, 12f, SliceRole.BLOCK, null) { canvas, top ->
            drawPatientBox(canvas, fonts, model, top, patientH)
        }
        appendMatrix(slices, headers, fonts, model)
        appendAudit(slices, headers, fonts, model)
        return slices
    }

    private fun appendMatrix(
        slices: MutableList<Slice>,
        headers: MutableMap<String, Slice>,
        fonts: AuditFonts,
        model: HandoverDocumentModel,
    ) {
        val headH = sectionHeadHeight(fonts)
        val summary = matrixSummary(model)
        slices += Slice(headH, 18f, SliceRole.SECTION, MATRIX) { canvas, top ->
            drawSectionHead(canvas, fonts, top, "1. MEDICATION RECONCILIATION MATRIX", summary)
        }
        val header = Slice(HEADER_H, 6f, SliceRole.TABLE_HEADER, MATRIX) { canvas, top ->
            drawMatrixHeader(canvas, fonts, top)
        }
        headers[MATRIX] = header
        slices += header
        if (model.allMatrixMeds.isEmpty()) {
            slices += Slice(28f, 0f, SliceRole.ROW, MATRIX) { canvas, top ->
                drawEmptyRow(canvas, fonts, top, 28f, matrixCols(), "No medication entries documented in this version.")
            }
            return
        }
        model.allMatrixMeds.forEachIndexed { index, med ->
            val namePaint = text(fonts.jakartaSemi, 9.5f, Ink)
            val saltPaint = text(fonts.rethinkReg, 8f, Slate)
            val cellPaint = text(fonts.rethinkReg, 8f, Ink)
            val reasonPaint = text(fonts.rethinkReg, 8.5f, Ink)
            val nameW = matrixCols()[1] - 8f
            val source = sourceLabel(med.sourceLabel)
            val schedule = scheduleText(med)
            val reason = hygienic(med.rationale)
            val salt = hygienic(med.saltsFormatted)
            val nameL = layoutOf(hygienic(med.brandName), namePaint, nameW, 1.2f)
            val saltL = layoutOf(salt, saltPaint, nameW, 1.45f)
            val sourceL = layoutOf(source, cellPaint, matrixCols()[2] - 8f, 1.45f)
            val schedL = layoutOf(schedule, cellPaint, matrixCols()[3] - 8f, 1.45f)
            val reasonL = layoutOf(reason, reasonPaint, matrixCols()[5] - 8f, 1.45f)
            val nameBlock = textBlockHeight(nameL, namePaint, 1.2f, hygienic(med.brandName), nameW) +
                2.5f + textBlockHeight(saltL, saltPaint, 1.45f, salt, nameW)
            val inner = maxOf(
                nameBlock,
                textBlockHeight(sourceL, cellPaint, 1.45f, source, matrixCols()[2] - 8f),
                textBlockHeight(schedL, cellPaint, 1.45f, schedule, matrixCols()[3] - 8f),
                textBlockHeight(reasonL, reasonPaint, 1.45f, reason, matrixCols()[5] - 8f),
            )
            val rowH = inner + 12f
            val number = (index + 1).toString()
            val last = index == model.allMatrixMeds.lastIndex
            slices += Slice(rowH, 0f, SliceRole.ROW, MATRIX) { canvas, top ->
                drawMatrixRow(
                    canvas, fonts, number, nameL, saltL, sourceL, schedL, reasonL,
                    actionStamp(med.category), top, rowH, last,
                )
            }
        }
    }

    private fun appendAudit(
        slices: MutableList<Slice>,
        headers: MutableMap<String, Slice>,
        fonts: AuditFonts,
        model: HandoverDocumentModel,
    ) {
        val headH = sectionHeadHeight(fonts)
        val countLabel = if (model.auditLogs.size == 1) "1 Event Logged" else "${model.auditLogs.size} Events Logged"
        slices += Slice(headH, 18f, SliceRole.SECTION, AUDIT) { canvas, top ->
            drawSectionHead(
                canvas, fonts, top,
                "2. 8-POINT CLINICAL SAFETY & INTERVENTION AUDIT LOG",
                countLabel,
            )
        }
        slices += Slice(COVERAGE_H, 4f, SliceRole.BLOCK, AUDIT) { canvas, top ->
            drawCoverage(canvas, fonts, top)
        }
        val header = Slice(HEADER_H, 6f, SliceRole.TABLE_HEADER, AUDIT) { canvas, top ->
            drawAuditHeader(canvas, fonts, top)
        }
        headers[AUDIT] = header
        slices += header
        if (model.auditLogs.isEmpty()) {
            slices += Slice(26f, 0f, SliceRole.ROW, AUDIT) { canvas, top ->
                drawEmptyRow(canvas, fonts, top, 26f, auditCols(), "No conflicts or overrides recorded.")
            }
            return
        }
        model.auditLogs.forEachIndexed { index, log ->
            val domainPaint = text(fonts.rethinkSemi, 8.5f, Ink)
            val findingPaint = text(fonts.rethinkReg, 8.5f, Ink)
            val notePaint = text(fonts.rethinkMed, 8f, Slate)
            val sourcePaint = text(fonts.rethinkReg, 8f, Slate)
            val domain = hygienic(HandoverDataAssembler.formatConflictTitle(log.conflictType))
            val finding = hygienic(log.clinicalSummary)
            val note = log.overrideReason?.takeIf { it.isNotBlank() }?.let { "Override Note: ${hygienic(it)}" }
            val source = provenanceLabel(log.provenanceSource)
            val domainW = auditCols()[1] - 8f
            val findingW = auditCols()[2] - 8f
            val sourceW = auditCols()[3] - 8f
            val domainL = layoutOf(domain, domainPaint, domainW, 1.45f)
            val findingL = layoutOf(finding, findingPaint, findingW, 1.45f)
            val noteL = note?.let { layoutOf(it, notePaint, findingW, 1.45f) }
            val sourceL = layoutOf(source, sourcePaint, sourceW, 1.45f)
            val findingBlock = textBlockHeight(findingL, findingPaint, 1.45f, finding, findingW) +
                (noteL?.let { 2f + textBlockHeight(it, notePaint, 1.45f, note, findingW) } ?: 0f)
            val inner = maxOf(
                textBlockHeight(domainL, domainPaint, 1.45f, domain, domainW),
                findingBlock,
                textBlockHeight(sourceL, sourcePaint, 1.45f, source, sourceW),
                12f,
            )
            val rowH = inner + 12f
            val stamp = decisionStamp(log.doctorDecision)
            val last = index == model.auditLogs.lastIndex
            slices += Slice(rowH, 0f, SliceRole.ROW, AUDIT) { canvas, top ->
                drawAuditRow(
                    canvas, fonts, (index + 1).toString(), domainL, findingL, noteL, sourceL,
                    stamp, top, rowH, last,
                )
            }
        }
    }

    private fun paginate(slices: List<Slice>, headers: Map<String, Slice>): List<List<Slice>> {
        if (slices.isEmpty()) return listOf(emptyList())
        if (contentEnd(slices, MARGIN_TOP) <= LAST_CONTENT_BOTTOM) return listOf(slices)

        val pages = mutableListOf<MutableList<Slice>>()
        var current = mutableListOf<Slice>()
        var y = MARGIN_TOP

        fun startNextPage() {
            if (current.isNotEmpty()) pages.add(current)
            current = mutableListOf()
            y = MARGIN_TOP + CONTINUATION_H
        }

        for (slice in slices) {
            val gap = if (current.isEmpty()) 0f else slice.gapBefore
            if (current.isNotEmpty() && y + gap + slice.height > OPEN_BOTTOM) {
                if (slice.role == SliceRole.ROW) {
                    val carry = mutableListOf<Slice>()
                    while (current.isNotEmpty() && current.last().role != SliceRole.ROW) {
                        carry.add(0, current.removeAt(current.lastIndex))
                    }
                    startNextPage()
                    val table = slice.tableKey
                    val carriedHeader = carry.any { it.role == SliceRole.TABLE_HEADER && it.tableKey == table }
                    if (table != null && !carriedHeader) {
                        headers[table]?.let {
                            current += it.copy(gapBefore = 0f)
                            y += it.height
                        }
                    }
                    carry.forEach { carried ->
                        val g = if (current.isEmpty()) 0f else carried.gapBefore
                        current += carried
                        y += g + carried.height
                    }
                    current += slice
                    y += slice.height
                    continue
                }
                startNextPage()
            }
            val usedGap = if (current.isEmpty()) 0f else slice.gapBefore
            current += if (current.isEmpty()) slice.copy(gapBefore = 0f) else slice
            y += usedGap + slice.height
        }
        if (current.isNotEmpty()) pages.add(current)
        if (pages.isEmpty()) pages.add(mutableListOf())

        while (true) {
            val last = pages.last()
            val start = if (pages.size == 1) MARGIN_TOP else MARGIN_TOP + CONTINUATION_H
            if (contentEnd(last, start) <= LAST_CONTENT_BOTTOM || last.size <= 1) break
            val spill = last.removeAt(last.lastIndex)
            val carried = mutableListOf<Slice>()
            if (spill.role == SliceRole.ROW) {
                while (last.isNotEmpty() && last.last().role != SliceRole.ROW) {
                    carried.add(0, last.removeAt(last.lastIndex))
                }
            }
            if (last.isEmpty() && pages.size > 1) pages.removeAt(pages.lastIndex)
            val next = mutableListOf<Slice>()
            val table = spill.tableKey
            val hasHeader = carried.any { it.role == SliceRole.TABLE_HEADER && it.tableKey == table }
            if (spill.role == SliceRole.ROW && table != null && !hasHeader) {
                headers[table]?.let { next += it.copy(gapBefore = 0f) }
            }
            carried.forEach { next += it.copy(gapBefore = if (next.isEmpty()) 0f else it.gapBefore) }
            next += spill.copy(gapBefore = if (next.isEmpty()) 0f else spill.gapBefore)
            pages.add(next)
        }
        return pages
    }

    private fun contentEnd(page: List<Slice>, top: Float): Float {
        var y = top
        page.forEachIndexed { index, slice ->
            if (index > 0) y += slice.gapBefore
            y += slice.height
        }
        return y
    }

    private fun measureMasthead(fonts: AuditFonts): Float {
        val kicker = text(fonts.rethinkMed, 7.5f, Slate, 0.10f)
        val title = text(fonts.jakartaBold, 13.5f, Ink, 0.10f)
        return 28f + 6f + lineHeight(kicker) + 5f + lineHeight(title) + 10f + 22f
    }

    private fun drawMasthead(canvas: Canvas, fonts: AuditFonts, model: HandoverDocumentModel, top: Float) {
        val logo = 28f
        PdfVectorIcons.drawSwanLogo(canvas, context, PAGE_W / 2f - logo / 2f, top, logo)
        val kicker = text(fonts.rethinkMed, 7.5f, Slate, 0.10f)
        val titlePaint = text(fonts.jakartaBold, 13.5f, Ink, 0.10f)
        var baseline = top + logo + 6f + ascentOf(kicker)
        drawCentered(canvas, "NABH 6TH EDITION  |  MOM.4(e) & AAC.4(a) COMPLIANCE RECORD", kicker, baseline)
        baseline += descentOf(kicker) + 5f + ascentOf(titlePaint)
        drawCentered(canvas, "MEDICATION RECONCILIATION AUDIT RECORD", titlePaint, baseline)
        val barTop = baseline + descentOf(titlePaint) + 10f
        canvas.drawRect(LEFT, barTop, RIGHT, barTop + 22f, fill(Band))
        canvas.drawRect(LEFT, barTop, RIGHT, barTop + 0.8f, fill(Ink))
        canvas.drawRect(LEFT, barTop + 21.2f, RIGHT, barTop + 22f, fill(Ink))
        drawControlStrip(canvas, fonts, model, barTop, 22f)
    }

    private fun drawControlStrip(canvas: Canvas, fonts: AuditFonts, model: HandoverDocumentModel, top: Float, height: Float) {
        val labelPaint = text(fonts.rethinkReg, 8f, Slate)
        val valuePaint = text(fonts.rethinkMed, 8f, Ink)
        val fields = listOf(
            "DOC ID:" to model.displayCode,
            "VERSION:" to "v${model.activeVersion.versionNumber} (${statusLabel(model.activeVersion.status)})",
            "STAGE:" to stageLabel(model.activeVersion.versionType),
            "TIMESTAMP:" to model.formattedTimestamp,
        )
        val gap = 14f
        val widths = fields.map { (label, value) ->
            labelPaint.measureText("$label ") + valuePaint.measureText(value)
        }
        val total = widths.sum() + gap * (fields.size - 1)
        var x = LEFT + ((CONTENT_W - total) / 2f).coerceAtLeast(8f)
        val baseline = centeredBaseline(valuePaint, top, height)
        fields.forEachIndexed { index, (label, value) ->
            canvas.drawText(label, x, baseline, labelPaint)
            val labelW = labelPaint.measureText("$label ")
            canvas.drawText(value, x + labelW, baseline, valuePaint)
            x += widths[index] + gap
        }
    }

    private fun measurePatientBox(fonts: AuditFonts, model: HandoverDocumentModel): Float {
        val label = text(fonts.rethinkReg, 8.5f, Slate)
        val value = text(fonts.rethinkMed, 8.5f, Ink)
        val col = (CONTENT_W - 20f) / 2f
        val row1 = inlineHeight(label, value, "Patient Name & Age:", patientLine(model), col)
        val row2 = inlineHeight(label, value, "Ward / Record Ref:", wardLine(model), col)
        val allergyValue = if (model.allergySummary.isEmpty()) {
            "No Known Drug Allergies (NKDA)"
        } else {
            model.allergySummary.joinToString(", ")
        }
        val riskValue = if (model.conditionSummary.isEmpty()) "None flagged" else model.conditionSummary.joinToString(", ")
        val allergyPaint = text(fonts.rethinkSemi, 8.5f, if (model.allergySummary.isEmpty()) Ink else Crimson)
        val riskPaint = text(fonts.rethinkMed, 8.5f, Ink)
        val cap = text(fonts.rethinkSemi, 7.5f, Slate)
        val leftW = CONTENT_W * 0.52f - 16f
        val rightW = CONTENT_W * 0.48f - 16f
        val allergyL = layoutOf(hygienic(allergyValue), allergyPaint, leftW, 1.45f)
        val riskL = layoutOf(hygienic(riskValue), riskPaint, rightW, 1.45f)
        val band = 8f + lineHeight(cap) + 3f + max(
            textBlockHeight(allergyL, allergyPaint, 1.45f, hygienic(allergyValue), leftW),
            textBlockHeight(riskL, riskPaint, 1.45f, hygienic(riskValue), rightW),
        ) + 8f
        return 8f + row1 + 6f + row2 + 8f + band
    }

    private fun drawPatientBox(canvas: Canvas, fonts: AuditFonts, model: HandoverDocumentModel, top: Float, height: Float) {
        val rect = RectF(LEFT, top, RIGHT, top + height)
        canvas.drawRoundRect(rect, 2f, 2f, stroke(Hair, 0.6f))
        val label = text(fonts.rethinkReg, 8.5f, Slate)
        val value = text(fonts.rethinkMed, 8.5f, Ink)
        val col = (CONTENT_W - 20f) / 2f
        var y = top + 8f
        val row1 = inlineHeight(label, value, "Patient Name & Age:", patientLine(model), col)
        drawInline(canvas, label, value, "Patient Name & Age:", patientLine(model), LEFT + 10f, y, col)
        drawInline(canvas, label, value, "Version Trail:", versionTrail(model), LEFT + 10f + col + 8f, y, col - 8f)
        y += row1 + 6f
        val row2 = inlineHeight(label, value, "Ward / Record Ref:", wardLine(model), col)
        drawInline(canvas, label, value, "Ward / Record Ref:", wardLine(model), LEFT + 10f, y, col)
        drawInline(
            canvas, label, value,
            "Reconciling Clinician:",
            hygienic(model.activeVersion.clinicianName.ifBlank { "Clinician" }),
            LEFT + 10f + col + 8f, y, col - 8f,
        )
        y += row2 + 8f
        canvas.drawRect(LEFT + 0.6f, y, RIGHT - 0.6f, y + 0.5f, fill(Hair))
        val hasAllergy = model.allergySummary.isNotEmpty()
        if (hasAllergy) {
            canvas.save()
            val clip = Path().apply {
                addRoundRect(RectF(LEFT + 0.8f, top + 0.8f, RIGHT - 0.8f, top + height - 0.8f), 1.6f, 1.6f, Path.Direction.CW)
            }
            canvas.clipPath(clip)
            canvas.drawRect(LEFT, y + 0.5f, RIGHT, top + height, fill(Tint))
            canvas.restore()
        }
        val allergyLabel = text(fonts.rethinkSemi, 7.5f, if (hasAllergy) Crimson else Slate, 0.04f)
        val organLabel = text(fonts.rethinkSemi, 7.5f, Slate, 0.04f)
        val allergyValue = if (hasAllergy) model.allergySummary.joinToString(", ") else "No Known Drug Allergies (NKDA)"
        val riskValue = if (model.conditionSummary.isEmpty()) "None flagged" else model.conditionSummary.joinToString(", ")
        val allergyPaint = text(fonts.rethinkSemi, 8.5f, if (hasAllergy) Crimson else Ink)
        val riskPaint = text(fonts.rethinkMed, 8.5f, Ink)
        val leftW = CONTENT_W * 0.52f - 16f
        val rightW = CONTENT_W * 0.48f - 16f
        val allergyL = layoutOf(hygienic(allergyValue), allergyPaint, leftW, 1.45f)
        val riskL = layoutOf(hygienic(riskValue), riskPaint, rightW, 1.45f)
        val labelBase = y + 8f + ascentOf(allergyLabel)
        canvas.drawText("DOCUMENTED ALLERGIES:", LEFT + 10f, labelBase, allergyLabel)
        canvas.drawText("ORGAN & CLINICAL RISK:", LEFT + CONTENT_W * 0.52f + 8f, labelBase, organLabel)
        val valueTop = labelBase + descentOf(allergyLabel) + 3f
        drawLayout(canvas, allergyL, LEFT + 10f, valueTop)
        drawLayout(canvas, riskL, LEFT + CONTENT_W * 0.52f + 8f, valueTop)
    }

    private fun sectionHeadHeight(fonts: AuditFonts): Float = lineHeight(text(fonts.jakartaSemi, 9.5f, Ink, 0.06f))

    private fun drawSectionHead(canvas: Canvas, fonts: AuditFonts, top: Float, title: String, caption: String) {
        val titlePaint = text(fonts.jakartaSemi, 9.5f, Ink, 0.06f)
        val capPaint = text(fonts.rethinkReg, 8f, Slate)
        val baseline = top + ascentOf(titlePaint)
        canvas.drawText(title, LEFT, baseline, titlePaint)
        canvas.drawText(caption, RIGHT - capPaint.measureText(caption), baseline, capPaint)
    }

    private fun drawMatrixHeader(canvas: Canvas, fonts: AuditFonts, top: Float) {
        drawTableHeader(canvas, fonts, top, matrixCols(), matrixHeaderLabels(), centerAt = setOf(0, 4))
    }

    private fun drawAuditHeader(canvas: Canvas, fonts: AuditFonts, top: Float) {
        drawTableHeader(canvas, fonts, top, auditCols(), auditHeaderLabels(), centerAt = setOf(0, 4))
    }

    private fun drawTableHeader(
        canvas: Canvas,
        fonts: AuditFonts,
        top: Float,
        cols: FloatArray,
        labels: List<String>,
        centerAt: Set<Int>,
    ) {
        canvas.drawRect(LEFT, top, RIGHT, top + HEADER_H, fill(Band))
        canvas.drawRect(LEFT, top, RIGHT, top + 0.8f, fill(Ink))
        canvas.drawRect(LEFT, top + HEADER_H - 0.5f, RIGHT, top + HEADER_H, fill(Hair))
        drawVerticals(canvas, top, HEADER_H, cols)
        val paint = text(fonts.rethinkMed, 6.5f, Slate, 0.03f)
        val baseline = centeredBaseline(paint, top, HEADER_H)
        var x = LEFT
        labels.forEachIndexed { index, label ->
            val w = cols[index]
            val tw = paint.measureText(label)
            val tx = if (index in centerAt) x + (w - tw) / 2f else x + 4f
            canvas.drawText(label, tx, baseline, paint)
            x += w
        }
    }

    private fun drawMatrixRow(
        canvas: Canvas,
        fonts: AuditFonts,
        number: String,
        nameL: StaticLayout,
        saltL: StaticLayout,
        sourceL: StaticLayout,
        schedL: StaticLayout,
        reasonL: StaticLayout,
        action: String,
        top: Float,
        rowH: Float,
        last: Boolean,
    ) {
        drawRowChrome(canvas, top, rowH, matrixCols(), last)
        val cols = matrixCols()
        val numPaint = text(fonts.rethinkMed, 8f, Ink)
        canvas.drawText(number, LEFT + (cols[0] - numPaint.measureText(number)) / 2f, centeredBaseline(numPaint, top, rowH), numPaint)
        val nameH = textBlockHeight(nameL, text(fonts.jakartaSemi, 9.5f, Ink), 1.2f, nameL.text.toString(), cols[1] - 8f)
        val saltH = textBlockHeight(saltL, text(fonts.rethinkReg, 8f, Slate), 1.45f, saltL.text.toString(), cols[1] - 8f)
        val block = nameH + 2.5f + saltH
        val nameTop = top + (rowH - block) / 2f
        drawLayout(canvas, nameL, LEFT + cols[0] + 4f, nameTop)
        drawLayout(canvas, saltL, LEFT + cols[0] + 4f, nameTop + nameH + 2.5f)
        var x = LEFT + cols[0] + cols[1]
        drawLayout(canvas, sourceL, x + 4f, top + (rowH - blockHeightOf(sourceL, text(fonts.rethinkReg, 8f, Ink), 1.45f)) / 2f)
        x += cols[2]
        drawLayout(canvas, schedL, x + 4f, top + (rowH - blockHeightOf(schedL, text(fonts.rethinkReg, 8f, Ink), 1.45f)) / 2f)
        x += cols[3]
        drawActionStamp(canvas, fonts, action, x, top, cols[4], rowH)
        x += cols[4]
        val reasonH = blockHeightOf(reasonL, text(fonts.rethinkReg, 8.5f, Ink), 1.45f)
        drawLayout(canvas, reasonL, x + 4f, top + (rowH - reasonH) / 2f)
    }

    private fun drawAuditRow(
        canvas: Canvas,
        fonts: AuditFonts,
        number: String,
        domainL: StaticLayout,
        findingL: StaticLayout,
        noteL: StaticLayout?,
        sourceL: StaticLayout,
        stamp: String,
        top: Float,
        rowH: Float,
        last: Boolean,
    ) {
        drawRowChrome(canvas, top, rowH, auditCols(), last)
        val cols = auditCols()
        val numPaint = text(fonts.rethinkMed, 8f, Ink)
        canvas.drawText(number, LEFT + (cols[0] - numPaint.measureText(number)) / 2f, centeredBaseline(numPaint, top, rowH), numPaint)
        val domainH = blockHeightOf(domainL, text(fonts.rethinkSemi, 8.5f, Ink), 1.45f)
        drawLayout(canvas, domainL, LEFT + cols[0] + 4f, top + (rowH - domainH) / 2f)
        val findingPaint = text(fonts.rethinkReg, 8.5f, Ink)
        val notePaint = text(fonts.rethinkMed, 8f, Slate)
        val findingH = blockHeightOf(findingL, findingPaint, 1.45f)
        val noteH = noteL?.let { blockHeightOf(it, notePaint, 1.45f) } ?: 0f
        val stack = findingH + if (noteL != null) 2f + noteH else 0f
        val stackTop = top + (rowH - stack) / 2f
        val findX = LEFT + cols[0] + cols[1] + 4f
        drawLayout(canvas, findingL, findX, stackTop)
        if (noteL != null) drawLayout(canvas, noteL, findX, stackTop + findingH + 2f)
        val sourceX = LEFT + cols[0] + cols[1] + cols[2]
        val sourceH = blockHeightOf(sourceL, text(fonts.rethinkReg, 8f, Slate), 1.45f)
        drawLayout(canvas, sourceL, sourceX + 4f, top + (rowH - sourceH) / 2f)
        drawDecisionStamp(canvas, fonts, stamp, sourceX + cols[3], top, cols[4], rowH)
    }

    private fun drawEmptyRow(canvas: Canvas, fonts: AuditFonts, top: Float, rowH: Float, cols: FloatArray, message: String) {
        drawRowChrome(canvas, top, rowH, cols, last = true)
        val paint = text(fonts.rethinkReg, 8f, Slate)
        canvas.drawText(message, LEFT + 8f, centeredBaseline(paint, top, rowH), paint)
    }

    private fun drawRowChrome(canvas: Canvas, top: Float, rowH: Float, cols: FloatArray, last: Boolean) {
        val rule = if (last) 0.8f else 0.5f
        val color = if (last) Ink else Hair
        canvas.drawRect(LEFT, top + rowH - rule, RIGHT, top + rowH, fill(color))
        drawVerticals(canvas, top, rowH, cols)
    }

    private fun drawVerticals(canvas: Canvas, top: Float, height: Float, cols: FloatArray) {
        canvas.drawRect(LEFT, top, LEFT + 0.8f, top + height, fill(Ink))
        canvas.drawRect(RIGHT - 0.8f, top, RIGHT, top + height, fill(Ink))
        var x = LEFT
        for (i in 0 until cols.lastIndex) {
            x += cols[i]
            canvas.drawRect(x, top, x + 0.5f, top + height, fill(Hair))
        }
    }

    private fun drawActionStamp(canvas: Canvas, fonts: AuditFonts, label: String, colLeft: Float, top: Float, colW: Float, rowH: Float) {
        val (bg, fg, border) = when (label) {
            "STOP" -> Triple(Tint, Crimson, Crimson)
            "NEW" -> Triple(Ink, White, Ink)
            "HOLD" -> Triple(White, Slate, Slate)
            else -> Triple(Band, Ink, Ink)
        }
        val paint = text(fonts.rethinkSemi, 7.5f, fg, 0.04f)
        drawStamp(canvas, label, paint, colLeft, top, colW, rowH, bg, border, label != "NEW")
    }

    private fun drawDecisionStamp(canvas: Canvas, fonts: AuditFonts, label: String, colLeft: Float, top: Float, colW: Float, rowH: Float) {
        if (label == "OVERRIDDEN") {
            val paint = text(fonts.rethinkSemi, 7.5f, Crimson, 0.03f)
            drawStamp(canvas, label, paint, colLeft, top, colW, rowH, Tint, Crimson, true)
        } else {
            val paint = text(fonts.rethinkMed, 7.5f, Ink, 0.03f)
            drawStamp(canvas, label, paint, colLeft, top, colW, rowH, Band, Slate, true)
        }
    }

    private fun drawStamp(
        canvas: Canvas,
        label: String,
        paint: TextPaint,
        colLeft: Float,
        top: Float,
        colW: Float,
        rowH: Float,
        background: Int,
        border: Int,
        stroked: Boolean,
    ) {
        val textW = paint.measureText(label)
        val w = (textW + 8f).coerceAtMost(colW - 4f)
        val h = 13f
        val left = colLeft + (colW - w) / 2f
        val tagTop = top + (rowH - h) / 2f
        val rect = RectF(left, tagTop, left + w, tagTop + h)
        canvas.drawRoundRect(rect, 2f, 2f, fill(background))
        if (stroked) canvas.drawRoundRect(rect, 2f, 2f, stroke(border, 0.6f))
        canvas.drawText(label, left + (w - textW) / 2f, centeredBaseline(paint, tagTop, h), paint)
    }

    private fun drawCoverage(canvas: Canvas, fonts: AuditFonts, top: Float) {
        canvas.drawRect(LEFT, top, RIGHT, top + COVERAGE_H, fill(Coverage))
        val paint = text(fonts.rethinkMed, 7.5f, Slate)
        val baseline = centeredBaseline(paint, top, COVERAGE_H)
        val domains = listOf(
            "Allergy", "Salt/Unit Math", "Duplication/FDC", "DDI",
            "Renal/Hepatic", "CDSCO Bans", "STOPP/START", "Timing",
        )
        val prefix = "Verified Domains:"
        val prefixW = paint.measureText(prefix)
        val dotW = paint.measureText("·")
        val tickW = 7f
        var fixed = prefixW
        domains.forEach { fixed += tickW + paint.measureText(it) }
        fixed += dotW * (domains.size - 1)
        val flexSlots = 1 + (domains.size - 1) * 2
        val flex = ((CONTENT_W - 16f - fixed) / flexSlots).coerceIn(2.2f, 5.5f)
        var x = LEFT + 8f
        canvas.drawText(prefix, x, baseline, paint)
        x += prefixW + flex
        val tick = stroke(Ink, 0.9f)
        domains.forEachIndexed { index, domain ->
            val mark = baseline - 1.2f
            canvas.drawLine(x, mark - 1.6f, x + 1.8f, mark + 0.6f, tick)
            canvas.drawLine(x + 1.8f, mark + 0.6f, x + 5.2f, mark - 3.6f, tick)
            x += tickW
            canvas.drawText(domain, x, baseline, paint)
            x += paint.measureText(domain)
            if (index < domains.lastIndex) {
                x += flex
                canvas.drawText("·", x, baseline, paint)
                x += dotW + flex
            }
        }
    }

    private fun drawContinuation(canvas: Canvas, fonts: AuditFonts, model: HandoverDocumentModel, top: Float) {
        val title = text(fonts.jakartaSemi, 8f, Ink, 0.04f)
        val meta = text(fonts.rethinkReg, 8f, Slate)
        val baseline = top + 2f + ascentOf(title)
        canvas.drawText("MEDICATION RECONCILIATION AUDIT RECORD (CONT.)", LEFT, baseline, title)
        val right = "${model.displayCode}   |   v${model.activeVersion.versionNumber}"
        canvas.drawText(right, RIGHT - meta.measureText(right), baseline, meta)
        val rule = baseline + descentOf(title) + 5f
        canvas.drawRect(LEFT, rule, RIGHT, rule + 0.6f, fill(Ink))
    }

    private fun drawSignOff(canvas: Canvas, fonts: AuditFonts, model: HandoverDocumentModel) {
        val top = SIGN_TOP
        canvas.drawRect(LEFT, top, RIGHT, top + 0.8f, fill(Ink))
        val w1 = CONTENT_W * 0.40f
        val w2 = CONTENT_W * 0.42f
        val x2 = LEFT + w1
        val x3 = LEFT + w1 + w2
        canvas.drawRect(x2, top, x2 + 0.5f, top + SIGN_H, fill(Hair))
        canvas.drawRect(x3, top, x3 + 0.5f, top + SIGN_H, fill(Hair))

        val cap = text(fonts.rethinkMed, 7f, Slate, 0.08f)
        val label = text(fonts.rethinkReg, 8f, Slate)
        val value = text(fonts.rethinkMed, 8.5f, Ink)
        var baseline = top + 10f + ascentOf(cap)
        canvas.drawText("RECONCILING CLINICIAN", LEFT + 8f, baseline, cap)
        baseline += descentOf(cap) + 8f + ascentOf(label)
        val clinician = hygienic(model.activeVersion.clinicianName.ifBlank { "Clinician" })
        canvas.drawText("Name / Role:", LEFT + 8f, baseline, label)
        canvas.drawText(clinician, LEFT + 8f + label.measureText("Name / Role: "), baseline, value)
        baseline += lineHeight(label) + 4f
        canvas.drawText("Signed At:", LEFT + 8f, baseline, label)
        canvas.drawText(model.formattedTimestamp, LEFT + 8f + label.measureText("Signed At: "), baseline, value)
        baseline += lineHeight(label) + 8f
        canvas.drawText("Signature: ________________________", LEFT + 8f, baseline, label)

        var b2 = top + 10f + ascentOf(cap)
        canvas.drawText("AUDIT VERIFICATION & TEACH-BACK", x2 + 8f, b2, cap)
        b2 += descentOf(cap) + 8f + ascentOf(label)
        val teach = if (model.familyTeachbackConfirmed) "Confirmed" else "Pending"
        canvas.drawText("Family Teach-Back:", x2 + 8f, b2, label)
        canvas.drawText(teach, x2 + 8f + label.measureText("Family Teach-Back: "), b2, value)
        b2 += lineHeight(label) + 4f
        canvas.drawText("Pharmacist / Nurse Check: ______________", x2 + 8f, b2, label)
        val legal = text(fonts.rethinkReg, 7f, Slate)
        val legalText = "Human-in-the-loop CDSCO MDSW clinical decision support record. Final prescribing responsibility rests solely with the licensed clinician."
        val legalL = layoutOf(legalText, legal, w2 - 16f, 1.35f)
        drawLayout(canvas, legalL, x2 + 8f, b2 + descentOf(label) + 6f)

        val qr = 56f
        val qrLeft = x3 + (CONTENT_W - w1 - w2 - qr) / 2f
        val qrTop = top + 8f
        drawVectorQr(canvas, model.zeroPhiQrJson, qrLeft, qrTop, qr)
        val caption = text(fonts.rethinkReg, 6.5f, Slate)
        val capText = "Zero-PHI Audit QR"
        canvas.drawText(capText, qrLeft + (qr - caption.measureText(capText)) / 2f, qrTop + qr + 9f, caption)
    }

    private fun drawMicro(canvas: Canvas, fonts: AuditFonts, model: HandoverDocumentModel, page: Int, total: Int) {
        val paint = text(fonts.rethinkReg, 7f, Micro)
        val left = "CONFIDENTIAL HOSPITAL MEDICAL RECORD  |  NIJOUSH NABH AUDIT  |  ${model.displayCode}"
        canvas.drawText(left, LEFT, MICRO_BASELINE, paint)
        val right = "Page $page of $total"
        canvas.drawText(right, RIGHT - paint.measureText(right), MICRO_BASELINE, paint)
    }

    private fun drawVectorQr(canvas: Canvas, payload: String, left: Float, top: Float, size: Float) {
        canvas.drawRect(left, top, left + size, top + size, fill(White))
        val matrix = runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 0,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
            QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints)
        }.getOrNull() ?: return
        val quiet = 1f
        val cell = (size - quiet * 2f) / matrix.width.coerceAtLeast(1)
        val paint = Paint().apply {
            style = Paint.Style.FILL
            color = Ink
            isAntiAlias = false
        }
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) {
                    val rx = left + quiet + x * cell
                    val ry = top + quiet + y * cell
                    canvas.drawRect(rx, ry, rx + cell + 0.15f, ry + cell + 0.15f, paint)
                }
            }
        }
    }

    private fun inlineHeight(label: TextPaint, value: TextPaint, labelText: String, valueText: String, width: Float): Float {
        val valueW = (width - label.measureText("$labelText ") - 2f).coerceAtLeast(40f)
        val layout = layoutOf(valueText, value, valueW, 1.45f)
        return max(lineHeight(label), textBlockHeight(layout, value, 1.45f, valueText, valueW))
    }

    private fun drawInline(
        canvas: Canvas,
        label: TextPaint,
        value: TextPaint,
        labelText: String,
        valueText: String,
        x: Float,
        y: Float,
        width: Float,
    ) {
        val baseline = y + ascentOf(value)
        canvas.drawText(labelText, x, baseline, label)
        val labelW = label.measureText("$labelText ")
        val valueW = (width - labelW - 2f).coerceAtLeast(40f)
        val layout = layoutOf(valueText, value, valueW, 1.45f)
        if (layout.lineCount <= 1 && metricsReady(value)) {
            canvas.drawText(valueText, x + labelW, baseline, value)
        } else {
            drawLayout(canvas, layout, x + labelW, y)
        }
    }

    private fun patientLine(model: HandoverDocumentModel): String =
        "${model.patientNameOrAlias}, ${model.ageYears} yrs (${sexLabel(model.sex)})"

    private fun wardLine(model: HandoverDocumentModel): String =
        hygienic(model.bedOrUhid?.takeIf { it.isNotBlank() } ?: "Not recorded")

    private fun versionTrail(model: HandoverDocumentModel): String {
        val home = model.baselineVersionNumber ?: 1
        return "v$home Home Baseline -> v${model.activeVersion.versionNumber} Final"
    }

    private fun matrixSummary(model: HandoverDocumentModel): String {
        val total = model.allMatrixMeds.size
        return "$total Total  ·  ${model.stopMeds.size} Stopped  ·  ${model.continueMeds.size} Continued  ·  ${model.startNewMeds.size} Started"
    }

    private fun scheduleText(med: HandoverMedEntry): String {
        val dur = med.durationDays?.takeIf { it > 0 }?.let { " · ${it}d" }.orEmpty()
        val head = "${med.frequencyCode}$dur"
        val timing = med.timingInstruction?.takeIf { it.isNotBlank() }?.let { hygienic(it) }
        return if (timing != null) "$head\n$timing" else head
    }

    private fun sourceLabel(raw: String): String = when (raw) {
        "Patient Voice" -> "OTC Voice"
        else -> hygienic(raw)
    }

    private fun loadFonts(): AuditFonts {
        fun face(resId: Int, style: Int): Typeface =
            runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull()
                ?: Typeface.create(Typeface.SANS_SERIF, style)
        return AuditFonts(
            jakartaSemi = face(R.font.plus_jakarta_sans_semibold, Typeface.BOLD),
            jakartaBold = face(R.font.plus_jakarta_sans_bold, Typeface.BOLD),
            rethinkReg = face(R.font.rethink_sans_regular, Typeface.NORMAL),
            rethinkMed = face(R.font.rethink_sans_medium, Typeface.NORMAL),
            rethinkSemi = face(R.font.rethink_sans_semibold, Typeface.NORMAL),
        )
    }

    private fun text(typeface: Typeface, size: Float, color: Int, trackingEm: Float = 0f): TextPaint {
        return TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            this.typeface = typeface
            textSize = size
            this.color = color
            letterSpacing = trackingEm
            isFakeBoldText = false
            isAntiAlias = true
            isSubpixelText = true
            isLinearText = true
        }
    }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun stroke(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        this.color = color
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.MITER
    }

    private fun layoutOf(value: String, paint: TextPaint, width: Float, spacing: Float): StaticLayout {
        val clean = value.replace(Regex("[ \\t]+"), " ").trim()
        val safe = width.toInt().coerceAtLeast(1)
        return StaticLayout.Builder.obtain(clean, 0, clean.length, paint, safe)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, spacing)
            .setIncludePad(false)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawCentered(canvas: Canvas, value: String, paint: TextPaint, baseline: Float) {
        canvas.drawText(value, (PAGE_W - paint.measureText(value)) / 2f, baseline, paint)
    }

    private fun metricsReady(paint: TextPaint): Boolean = -paint.fontMetrics.ascent >= 0.5f

    private fun ascentOf(paint: TextPaint): Float =
        if (metricsReady(paint)) -paint.fontMetrics.ascent else paint.textSize * 0.80f

    private fun descentOf(paint: TextPaint): Float =
        if (metricsReady(paint)) paint.fontMetrics.descent else paint.textSize * 0.22f

    private fun lineHeight(paint: TextPaint): Float = ascentOf(paint) + descentOf(paint)

    /**
     * Robolectric reports 0 font metrics and under-measures custom faces, so StaticLayout
     * collapses wraps. Estimate lines from the em width only in that case. Devices use the
     * real StaticLayout height.
     */
    private fun textBlockHeight(layout: StaticLayout, paint: TextPaint, spacing: Float, source: String, width: Float): Float {
        if (metricsReady(paint)) return layout.height.toFloat()
        val lines = linesFor(source, paint, width)
        val box = paint.textSize * 1.28f
        if (lines <= 1) return box
        return box * ((lines - 1) * spacing + 1f)
    }

    private fun blockHeightOf(layout: StaticLayout, paint: TextPaint, spacing: Float): Float =
        textBlockHeight(layout, paint, spacing, layout.text.toString(), layout.width.toFloat())

    private fun linesFor(source: String, paint: TextPaint, width: Float): Int {
        val clean = source.replace(Regex("[ \\t]+"), " ").trim()
        if (clean.isEmpty()) return 1
        val charW = paint.textSize * 0.46f
        val tracking = paint.letterSpacing * paint.textSize
        return clean.split('\n').sumOf { line ->
            val est = line.length * charW + (line.length - 1).coerceAtLeast(0) * tracking
            ceil(est / width.coerceAtLeast(1f)).toInt().coerceAtLeast(1)
        }
    }

    private fun centeredBaseline(paint: TextPaint, top: Float, height: Float): Float {
        val textH = lineHeight(paint)
        return top + (height - textH) / 2f + ascentOf(paint)
    }

    companion object {
        private const val PAGE_W = 595f
        private const val PAGE_H = 842f
        private const val MARGIN_TOP = 32f
        private const val LEFT = 36f
        private const val CONTENT_W = 523f
        private const val RIGHT = LEFT + CONTENT_W
        private const val CONTINUATION_H = 22f
        private const val HEADER_H = 18f
        private const val COVERAGE_H = 18f
        private const val SIGN_H = 96f
        private const val SIGN_TOP = PAGE_H - 32f - SIGN_H
        private const val LAST_CONTENT_BOTTOM = SIGN_TOP - 14f
        private const val OPEN_BOTTOM = 808f
        private const val MICRO_BASELINE = 824f
        private const val MATRIX = "matrix"
        private const val AUDIT = "audit"

        private val White = Color.parseColor("#FFFFFF")
        private val Ink = Color.parseColor("#0D0F12")
        private val Slate = Color.parseColor("#454B54")
        private val Band = Color.parseColor("#F3F4F6")
        private val Hair = Color.parseColor("#CBD5E1")
        private val Crimson = Color.parseColor("#991B1B")
        private val Tint = Color.parseColor("#FDF2F2")
        private val Coverage = Color.parseColor("#F8F9FA")
        private val Micro = Color.parseColor("#6B7280")

        private fun matrixCols(): FloatArray {
            val c1 = CONTENT_W * 0.06f
            val c2 = CONTENT_W * 0.32f
            val c3 = CONTENT_W * 0.13f
            val c4 = CONTENT_W * 0.14f
            val c5 = CONTENT_W * 0.11f
            val c6 = CONTENT_W - c1 - c2 - c3 - c4 - c5
            return floatArrayOf(c1, c2, c3, c4, c5, c6)
        }

        private fun auditCols(): FloatArray {
            val c1 = CONTENT_W * 0.06f
            val c2 = CONTENT_W * 0.19f
            val c3 = CONTENT_W * 0.43f
            val c4 = CONTENT_W * 0.17f
            val c5 = CONTENT_W - c1 - c2 - c3 - c4
            return floatArrayOf(c1, c2, c3, c4, c5)
        }

        private fun matrixHeaderLabels() = listOf(
            "#",
            "BRAND & GENERIC SALT (MG EQ.)",
            "SOURCE",
            "DOSE / SCHEDULE",
            "ACTION",
            "CLINICAL RATIONALE",
        )

        private fun auditHeaderLabels() = listOf(
            "#",
            "SAFETY DOMAIN",
            "CLINICAL FINDING & OVERRIDE JUSTIFICATION",
            "VERIFICATION SOURCE",
            "CLINICIAN DECISION",
        )

        fun provenanceLabel(source: ProvenanceSource): String = when (source) {
            ProvenanceSource.SQLITE_DRUG_DB -> "254k Drug DB"
            ProvenanceSource.TIER1_RULE -> "Tier-1 Safety Rule"
            ProvenanceSource.DETERMINISTIC_DIFF -> "Reconciliation Diff"
            ProvenanceSource.CDSCO_BANNED_LIST -> "CDSCO Sec. 26A"
            ProvenanceSource.STOPP_START_V3 -> "STOPP/START v3"
        }

        fun decisionStamp(decision: DoctorDecision): String = when (decision) {
            DoctorDecision.ACCEPTED_STOP -> "STOPPED"
            DoctorDecision.SWAPPED -> "SWAPPED"
            DoctorDecision.RESTARTED -> "RESTARTED"
            DoctorDecision.KEPT_HELD -> "HOLD"
            DoctorDecision.OVERRIDDEN_WITH_REASON -> "OVERRIDDEN"
        }

        fun actionStamp(category: HandoverActionCategory): String = when (category) {
            HandoverActionCategory.STOP -> "STOP"
            HandoverActionCategory.START_NEW -> "NEW"
            HandoverActionCategory.CONTINUE -> "CONTINUE"
            HandoverActionCategory.HELD -> "HOLD"
        }

        fun statusLabel(status: VersionStatus): String = when (status) {
            VersionStatus.SIGNED_FINAL -> "SIGNED FINAL"
            VersionStatus.CONFIRMED -> "CONFIRMED"
            VersionStatus.DRAFT -> "DRAFT"
        }

        fun stageLabel(type: VersionType): String = when (type) {
            VersionType.HOME_BASELINE -> "Home Baseline"
            VersionType.PRESCRIPTION_UPDATE -> "Prescription Update"
            VersionType.DOCTOR_VOICE_ORDER -> "Doctor Reconciliation"
            VersionType.FINAL_HANDOVER -> "Discharge Reconciliation"
        }

        fun sexLabel(raw: String): String = when (raw.trim().uppercase(Locale.US)) {
            "M", "MALE" -> "Male"
            "F", "FEMALE" -> "Female"
            else -> {
                val clean = hygienic(raw)
                clean.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString() }
            }
        }

        fun hygienic(raw: String): String {
            val spaced = raw.replace("LiverDisease", "Liver Disease")
                .replace("NABHCompliance", "NABH Compliance")
                .replace("followlisted", "follow listed")
                .replace(Regex("(?<![0-9])\\.(\\d)")) { "0.${it.groupValues[1]}" }
            return HandoverDataAssembler.cleanPrintText(spaced)
        }
    }
}
