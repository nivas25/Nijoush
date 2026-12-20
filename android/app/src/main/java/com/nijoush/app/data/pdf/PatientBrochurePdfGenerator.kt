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
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class GeneratedPdfArtifact(
    val file: File,
    val pageCount: Int,
    val byteSize: Long,
)

/**
 * Patient Medication Care Record.
 * A4 Swiss editorial print (595 x 842 pt). White, obsidian, bronze, seafoam, and periwinkle only.
 * Static Plus Jakarta Sans and Rethink Sans. No fake bold. Footer is pinned to the last page.
 */
class PatientBrochurePdfGenerator(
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

    private data class CareFonts(
        val jakartaSemi: Typeface,
        val jakartaBold: Typeface,
        val rethinkReg: Typeface,
        val rethinkMed: Typeface,
        val rethinkSemi: Typeface,
    )

    fun generate(model: HandoverDocumentModel, outputFile: File): GeneratedPdfArtifact {
        outputFile.parentFile?.mkdirs()
        val fonts = loadFonts()
        val headerTemplates = linkedMapOf<String, Slice>()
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
                    drawContinuationHeader(canvas, fonts, model, y)
                    y += CONTINUATION_H
                }
                page.forEachIndexed { sliceIndex, slice ->
                    if (sliceIndex > 0) y += slice.gapBefore
                    slice.draw(canvas, y)
                    y += slice.height
                }
                if (index == pages.lastIndex) {
                    drawAnchoredFooter(canvas, fonts, model)
                }
                drawMicroFooter(canvas, fonts, index + 1, pages.size)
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
        fonts: CareFonts,
        headerTemplates: MutableMap<String, Slice>,
    ): List<Slice> {
        val slices = mutableListOf<Slice>()
        slices += Slice(measureMasthead(fonts), 0f, SliceRole.BLOCK, null) { canvas, top ->
            drawMasthead(canvas, fonts, model, top)
        }
        val patientH = measurePatientStrip(fonts, model)
        slices += Slice(patientH, 0f, SliceRole.BLOCK, null) { canvas, top ->
            drawPatientStrip(canvas, fonts, model, top, patientH)
        }
        safetyBody(model)?.let { body ->
            val bodyPaint = text(fonts.rethinkReg, 9f, Ink)
            val labelPaint = text(fonts.rethinkSemi, 7.5f, BronzeInk, 0.08f)
            val layout = layoutOf(body, bodyPaint, CONTENT_W - 27f, 1.45f)
            val height = 10f + lineHeight(labelPaint) + 4f + textBlockHeight(layout, bodyPaint, 1.45f) + 10f
            slices += Slice(height, 12f, SliceRole.BLOCK, null) { canvas, top ->
                drawSafetyBand(canvas, fonts, layout, top, height)
            }
        }
        if (model.stopMeds.isNotEmpty()) {
            appendStopSection(slices, headerTemplates, fonts, model.stopMeds)
        }
        val daily = model.continueMeds + model.startNewMeds
        if (daily.isNotEmpty()) {
            appendScheduleSection(slices, headerTemplates, fonts, daily)
        }
        if (model.heldMeds.isNotEmpty()) {
            appendHeldSection(slices, headerTemplates, fonts, model.heldMeds)
        }
        return slices
    }

    private fun appendStopSection(
        slices: MutableList<Slice>,
        headers: MutableMap<String, Slice>,
        fonts: CareFonts,
        meds: List<HandoverMedEntry>,
    ) {
        val sectionH = sectionHeadHeight(fonts)
        slices += Slice(sectionH, 20f, SliceRole.SECTION, STOP) { canvas, top ->
            drawSectionHead(
                canvas, fonts, top,
                marker = Bronze,
                title = "01  STOP TAKING",
                caption = "Do not take these previous medicines",
            )
        }
        val header = Slice(24f, 8f, SliceRole.TABLE_HEADER, STOP) { canvas, top ->
            drawStopHeader(canvas, fonts, top)
        }
        headers[STOP] = header
        slices += header
        meds.forEach { med ->
            val reason = stopReason(med)
            val namePaint = text(fonts.jakartaSemi, 11f, Ink)
            val saltPaint = text(fonts.rethinkReg, 8.5f, Secondary)
            val reasonPaint = text(fonts.rethinkReg, 9f, Ink)
            val nameL = layoutOf(med.brandName, namePaint, stopCol1 - 16f, 1.2f)
            val saltL = layoutOf(med.saltsFormatted, saltPaint, stopCol1 - 16f, 1.35f)
            val reasonL = layoutOf(reason, reasonPaint, stopCol3 - 8f, 1.45f)
            val block = textBlockHeight(nameL, namePaint, 1.2f) + 3f + textBlockHeight(saltL, saltPaint, 1.35f)
            val rowH = max(block, textBlockHeight(reasonL, reasonPaint, 1.45f)).coerceAtLeast(16f) + 22f
            slices += Slice(rowH, 0f, SliceRole.ROW, STOP) { canvas, top ->
                drawStopRow(canvas, fonts, nameL, saltL, reasonL, top, rowH)
            }
        }
    }

    private fun appendScheduleSection(
        slices: MutableList<Slice>,
        headers: MutableMap<String, Slice>,
        fonts: CareFonts,
        meds: List<HandoverMedEntry>,
    ) {
        val sectionH = sectionHeadHeight(fonts)
        slices += Slice(sectionH, 22f, SliceRole.SECTION, SCHEDULE) { canvas, top ->
            drawSectionHead(
                canvas, fonts, top,
                marker = Seafoam,
                title = "02  DAILY MEDICATION SCHEDULE",
                caption = "Follow this daily routine",
            )
        }
        val header = Slice(28f, 8f, SliceRole.TABLE_HEADER, SCHEDULE) { canvas, top ->
            drawScheduleHeader(canvas, fonts, top)
        }
        headers[SCHEDULE] = header
        slices += header
        meds.forEach { med ->
            val tag = if (med.category == HandoverActionCategory.START_NEW) "NEW" else "CONTINUE"
            val tagPaint = text(fonts.rethinkSemi, 7f, if (tag == "NEW") PeriwinkleInk else SeafoamInk, 0.08f)
            val tagW = tagPaint.measureText(tag) + 12f
            val namePaint = text(fonts.jakartaSemi, 11f, Ink)
            val saltPaint = text(fonts.rethinkReg, 8.5f, Secondary)
            val timingPaint = text(fonts.rethinkReg, 9f, Ink)
            val nameL = layoutOf(med.brandName, namePaint, schCol1 - 18f - tagW, 1.15f)
            val saltL = layoutOf(med.saltsFormatted, saltPaint, schCol1 - 16f, 1.35f)
            val timing = med.timingInstruction?.takeIf { it.isNotBlank() }
                ?: if (med.routine.asNeeded) "As needed" else "As directed"
            val timingL = layoutOf(timing, timingPaint, schCol5 - 12f, 1.35f)
            val line1 = max(textBlockHeight(nameL, namePaint, 1.15f), 14f)
            val block = line1 + 3f + textBlockHeight(saltL, saltPaint, 1.35f)
            val rowH = max(block, textBlockHeight(timingL, timingPaint, 1.35f)).coerceAtLeast(18f) + 22f
            slices += Slice(rowH, 0f, SliceRole.ROW, SCHEDULE) { canvas, top ->
                drawScheduleRow(canvas, fonts, med, tag, tagPaint, tagW, nameL, saltL, timingL, top, rowH)
            }
        }
    }

    private fun appendHeldSection(
        slices: MutableList<Slice>,
        headers: MutableMap<String, Slice>,
        fonts: CareFonts,
        meds: List<HandoverMedEntry>,
    ) {
        val sectionH = sectionHeadHeight(fonts)
        slices += Slice(sectionH, 18f, SliceRole.SECTION, HELD) { canvas, top ->
            drawSectionHead(
                canvas, fonts, top,
                marker = Periwinkle,
                title = "03  TEMPORARILY HELD",
                caption = "Confirm with your doctor before restarting",
            )
        }
        val header = Slice(24f, 8f, SliceRole.TABLE_HEADER, HELD) { canvas, top ->
            drawHeldHeader(canvas, fonts, top)
        }
        headers[HELD] = header
        slices += header
        meds.forEach { med ->
            val note = med.rationale.ifBlank { "Temporarily held pending doctor review" }
            val namePaint = text(fonts.jakartaSemi, 11f, Ink)
            val saltPaint = text(fonts.rethinkReg, 8.5f, Secondary)
            val notePaint = text(fonts.rethinkReg, 9f, Ink)
            val nameL = layoutOf(med.brandName, namePaint, heldCol1 - 16f, 1.2f)
            val saltL = layoutOf(med.saltsFormatted, saltPaint, heldCol1 - 16f, 1.35f)
            val noteL = layoutOf(note, notePaint, heldCol3 - 16f, 1.45f)
            val block = textBlockHeight(nameL, namePaint, 1.2f) + 3f + textBlockHeight(saltL, saltPaint, 1.35f)
            val rowH = max(block, textBlockHeight(noteL, notePaint, 1.45f)).coerceAtLeast(16f) + 22f
            slices += Slice(rowH, 0f, SliceRole.ROW, HELD) { canvas, top ->
                drawHeldRow(canvas, fonts, nameL, saltL, noteL, top, rowH)
            }
        }
    }

    private fun paginate(
        slices: List<Slice>,
        headers: Map<String, Slice>,
    ): List<List<Slice>> {
        if (slices.isEmpty()) return listOf(emptyList())
        if (contentEnd(slices, MARGIN_TOP) <= LAST_CONTENT_BOTTOM) {
            return listOf(slices)
        }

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
            if (last.isEmpty() && pages.size > 1) {
                pages.removeAt(pages.lastIndex)
            }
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

    private fun drawMasthead(canvas: Canvas, fonts: CareFonts, model: HandoverDocumentModel, top: Float) {
        val logo = 34f
        PdfVectorIcons.drawSwanLogo(canvas, context, PAGE_W / 2f - logo / 2f, top, logo)
        val titlePaint = text(fonts.jakartaBold, 13.5f, Ink, 0.14f)
        val subPaint = text(fonts.rethinkReg, 8f, Secondary, 0.06f)
        val title = "PATIENT MEDICATION CARE RECORD"
        val version = model.activeVersion.versionNumber
        val date = model.formattedDate.uppercase(Locale.US)
        val subtitle = "NIJOUSH CLINICAL HANDOVER   |   VERSION v$version   |   $date"
        var baseline = top + logo + 10f + ascentOf(titlePaint)
        drawCentered(canvas, title, titlePaint, baseline)
        baseline += descentOf(titlePaint) + 5f + ascentOf(subPaint)
        drawCentered(canvas, subtitle, subPaint, baseline)
        val ruleY = baseline + descentOf(subPaint) + 14f
        canvas.drawRect(LEFT, ruleY, RIGHT, ruleY + 0.8f, fill(Ink))
    }

    private fun measureMasthead(fonts: CareFonts): Float {
        val titlePaint = text(fonts.jakartaBold, 13.5f, Ink, 0.14f)
        val subPaint = text(fonts.rethinkReg, 8f, Secondary, 0.06f)
        val titleH = lineHeight(titlePaint)
        val subH = lineHeight(subPaint)
        return 34f + 10f + titleH + 5f + subH + 14f + 0.8f
    }

    private fun measurePatientStrip(fonts: CareFonts, model: HandoverDocumentModel): Float {
        val labelH = lineHeight(text(fonts.rethinkMed, 7f, Secondary, 0.08f))
        val valuePaint = text(fonts.rethinkSemi, 10f, Ink)
        val values = patientValues(model)
        val widths = patientColWidths()
        val tallest = values.indices.maxOf { index ->
            val layout = layoutOf(values[index], valuePaint, widths[index] - 16f, 1.25f)
            textBlockHeight(layout, valuePaint, 1.25f)
        }
        return 12f + labelH + 4f + tallest + 12f + 0.5f
    }

    private fun drawPatientStrip(
        canvas: Canvas,
        fonts: CareFonts,
        model: HandoverDocumentModel,
        top: Float,
        height: Float,
    ) {
        val labels = listOf("PATIENT", "RECORD ID", "REGIMEN SUMMARY", "CLINICIAN")
        val values = patientValues(model)
        val widths = patientColWidths()
        val labelPaint = text(fonts.rethinkMed, 7f, Secondary, 0.08f)
        val valuePaint = text(fonts.rethinkSemi, 10f, Ink)
        var x = LEFT
        values.forEachIndexed { index, value ->
            val colW = widths[index]
            val labelBaseline = top + 12f + ascentOf(labelPaint)
            canvas.drawText(labels[index], x + 8f, labelBaseline, labelPaint)
            val valueTop = labelBaseline + descentOf(labelPaint) + 4f
            val layout = layoutOf(value, valuePaint, colW - 16f, 1.25f)
            drawLayout(canvas, layout, x + 8f, valueTop)
            if (index < values.lastIndex) {
                val hx = x + colW
                canvas.drawRect(hx, top + 8f, hx + 0.5f, top + height - 4f, fill(Hairline))
            }
            x += colW
        }
        val ruleY = top + height - 0.5f
        canvas.drawRect(LEFT, ruleY, RIGHT, ruleY + 0.5f, fill(Hairline))
    }

    private fun patientValues(model: HandoverDocumentModel): List<String> {
        val held = if (model.heldMeds.isNotEmpty()) "  ·  ${model.heldMeds.size} Held" else ""
        val regimen = "${model.stopMeds.size} Stop  ·  ${model.continueMeds.size} Continue  ·  ${model.startNewMeds.size} Start$held"
        return listOf(
            "${model.patientNameOrAlias}, ${model.ageYears} yrs",
            model.displayCode,
            regimen,
            model.activeVersion.clinicianName.ifBlank { "Clinician" },
        )
    }

    private fun patientColWidths(): List<Float> {
        val c1 = CONTENT_W * 0.28f
        val c2 = CONTENT_W * 0.18f
        val c3 = CONTENT_W * 0.30f
        val c4 = CONTENT_W - c1 - c2 - c3
        return listOf(c1, c2, c3, c4)
    }

    private fun drawSafetyBand(
        canvas: Canvas,
        fonts: CareFonts,
        body: StaticLayout,
        top: Float,
        height: Float,
    ) {
        val rect = RectF(LEFT, top, RIGHT, top + height)
        canvas.drawRoundRect(rect, 3f, 3f, fill(BronzeFill))
        canvas.drawRect(LEFT, top, LEFT + 3f, top + height, fill(Bronze))
        val label = text(fonts.rethinkSemi, 7.5f, BronzeInk, 0.08f)
        val labelBaseline = top + 10f + ascentOf(label)
        canvas.drawText("ALLERGIES & SAFETY NOTES", LEFT + 14f, labelBaseline, label)
        drawLayout(canvas, body, LEFT + 14f, labelBaseline + descentOf(label) + 4f)
    }

    private fun safetyBody(model: HandoverDocumentModel): String? {
        val lines = buildList {
            if (model.allergySummary.isNotEmpty()) add(model.allergySummary.joinToString(", "))
            if (model.conditionSummary.isNotEmpty()) add(model.conditionSummary.joinToString(", "))
        }
        if (lines.isNotEmpty()) return lines.joinToString("\n")
        return model.safetyBannerText?.takeIf { it.isNotBlank() }
    }

    private fun drawSectionHead(
        canvas: Canvas,
        fonts: CareFonts,
        top: Float,
        marker: Int,
        title: String,
        caption: String,
    ) {
        val titlePaint = text(fonts.jakartaSemi, 10f, Ink, 0.08f)
        val captionPaint = text(fonts.rethinkReg, 8.5f, Secondary)
        val baseline = top + ascentOf(titlePaint)
        val textH = lineHeight(titlePaint)
        val squareTop = top + (textH - 6f) / 2f
        canvas.drawRect(LEFT, squareTop, LEFT + 6f, squareTop + 6f, fill(marker))
        canvas.drawText(title, LEFT + 14f, baseline, titlePaint)
        val capW = captionPaint.measureText(caption)
        canvas.drawText(caption, RIGHT - capW, baseline, captionPaint)
    }

    private fun sectionHeadHeight(fonts: CareFonts): Float {
        return lineHeight(text(fonts.jakartaSemi, 10f, Ink, 0.08f))
    }

    private fun drawStopHeader(canvas: Canvas, fonts: CareFonts, top: Float) {
        canvas.drawRect(LEFT, top, RIGHT, top + 24f, fill(BronzeFill))
        canvas.drawRect(LEFT, top + 23f, RIGHT, top + 24f, fill(Bronze))
        val paint = text(fonts.rethinkMed, 7.5f, BronzeInk, 0.06f)
        val baseline = centeredBaseline(paint, top, 24f)
        canvas.drawText("MEDICINE & COMPOSITION", LEFT + 8f, baseline, paint)
        val action = "ACTION"
        val actionX = LEFT + stopCol1 + (stopCol2 - paint.measureText(action)) / 2f
        canvas.drawText(action, actionX, baseline, paint)
        canvas.drawText("REASON TO STOP", LEFT + stopCol1 + stopCol2 + 8f, baseline, paint)
    }

    private fun drawStopRow(
        canvas: Canvas,
        fonts: CareFonts,
        nameL: StaticLayout,
        saltL: StaticLayout,
        reasonL: StaticLayout,
        top: Float,
        rowH: Float,
    ) {
        val nameH = textBlockHeight(nameL, text(fonts.jakartaSemi, 11f, Ink), 1.2f)
        val saltH = textBlockHeight(saltL, text(fonts.rethinkReg, 8.5f, Secondary), 1.35f)
        val reasonH = textBlockHeight(reasonL, text(fonts.rethinkReg, 9f, Ink), 1.45f)
        val block = nameH + 3f + saltH
        val nameTop = top + (rowH - block) / 2f
        drawLayout(canvas, nameL, LEFT + 8f, nameTop)
        drawLayout(canvas, saltL, LEFT + 8f, nameTop + nameH + 3f)
        drawStopTag(canvas, fonts, LEFT + stopCol1, top, stopCol2, rowH)
        val reasonTop = top + (rowH - reasonH) / 2f
        drawLayout(canvas, reasonL, LEFT + stopCol1 + stopCol2 + 4f, reasonTop)
        canvas.drawRect(LEFT, top + rowH - 0.5f, RIGHT, top + rowH, fill(Hairline))
    }

    private fun drawStopTag(canvas: Canvas, fonts: CareFonts, colLeft: Float, top: Float, colW: Float, rowH: Float) {
        val paint = text(fonts.rethinkSemi, 7.5f, BronzeInk, 0.08f)
        val label = "STOP"
        val w = paint.measureText(label) + 12f
        val h = 14f
        val left = colLeft + (colW - w) / 2f
        val tagTop = top + (rowH - h) / 2f
        canvas.drawRoundRect(RectF(left, tagTop, left + w, tagTop + h), 3f, 3f, fill(BronzeFill))
        val baseline = centeredBaseline(paint, tagTop, h)
        canvas.drawText(label, left + 6f, baseline, paint)
    }

    private fun drawScheduleHeader(canvas: Canvas, fonts: CareFonts, top: Float) {
        canvas.drawRect(LEFT, top, RIGHT, top + 28f, fill(SeafoamFill))
        canvas.drawRect(LEFT, top + 27f, RIGHT, top + 28f, fill(Seafoam))
        val paint = text(fonts.rethinkMed, 7.5f, SeafoamInk, 0.04f)
        val baseline = top + 20.5f
        canvas.drawText("MEDICINE & COMPOSITION", LEFT + 8f, baseline, paint)
        var x = LEFT + schCol1
        val slots = listOf(
            Triple("MORNING", schCol2, 0),
            Triple("AFTERNOON", schCol3, 1),
            Triple("NIGHT", schCol4, 2),
        )
        slots.forEach { (label, width, kind) ->
            val cx = x + width / 2f
            when (kind) {
                0 -> drawSunrise(canvas, cx, top + 8f, SeafoamInk)
                1 -> drawSun(canvas, cx, top + 8f, SeafoamInk)
                else -> drawMoon(canvas, cx, top + 8f, SeafoamInk)
            }
            val lw = paint.measureText(label)
            canvas.drawText(label, cx - lw / 2f, baseline, paint)
            x += width
        }
        canvas.drawText("TIMING / FOOD", x + 6f, baseline, paint)
        val duration = "DURATION"
        canvas.drawText(duration, RIGHT - 8f - paint.measureText(duration), baseline, paint)
    }

    private fun drawScheduleRow(
        canvas: Canvas,
        fonts: CareFonts,
        med: HandoverMedEntry,
        tag: String,
        tagPaint: TextPaint,
        tagW: Float,
        nameL: StaticLayout,
        saltL: StaticLayout,
        timingL: StaticLayout,
        top: Float,
        rowH: Float,
    ) {
        val nameH = textBlockHeight(nameL, text(fonts.jakartaSemi, 11f, Ink), 1.15f)
        val saltH = textBlockHeight(saltL, text(fonts.rethinkReg, 8.5f, Secondary), 1.35f)
        val line1 = max(nameH, 14f)
        val block = line1 + 3f + saltH
        val nameTop = top + (rowH - block) / 2f
        drawLayout(canvas, nameL, LEFT + 8f, nameTop + (line1 - nameH) / 2f)
        val tagFill = if (tag == "NEW") PeriwinkleFill else SeafoamFill
        val tagLeft = LEFT + 8f + nameL.getLineWidth(0) + 6f
        val tagTop = nameTop + (line1 - 14f) / 2f
        canvas.drawRoundRect(RectF(tagLeft, tagTop, tagLeft + tagW, tagTop + 14f), 3f, 3f, fill(tagFill))
        canvas.drawText(tag, tagLeft + 6f, centeredBaseline(tagPaint, tagTop, 14f), tagPaint)
        drawLayout(canvas, saltL, LEFT + 8f, nameTop + line1 + 3f)

        var x = LEFT + schCol1
        val slots = listOf(med.routine.morning to schCol2, med.routine.afternoon to schCol3, med.routine.night to schCol4)
        val dosePaint = text(fonts.rethinkMed, 9f, Ink)
        val dashPaint = text(fonts.rethinkReg, 9f, Dash)
        slots.forEach { (active, width) ->
            if (active) {
                val label = "1 Tab"
                val tw = dosePaint.measureText(label) + 10f
                val th = 16f
                val left = x + (width - tw) / 2f
                val cellTop = top + (rowH - th) / 2f
                canvas.drawRoundRect(RectF(left, cellTop, left + tw, cellTop + th), 3f, 3f, fill(SeafoamFill))
                canvas.drawText(label, left + 5f, centeredBaseline(dosePaint, cellTop, th), dosePaint)
            } else {
                val dash = "\u2013"
                val dw = dashPaint.measureText(dash)
                canvas.drawText(dash, x + (width - dw) / 2f, centeredBaseline(dashPaint, top, rowH), dashPaint)
            }
            x += width
        }
        val timingH = textBlockHeight(timingL, text(fonts.rethinkReg, 9f, Ink), 1.35f)
        val timingTop = top + (rowH - timingH) / 2f
        drawLayout(canvas, timingL, x + 6f, timingTop)
        val duration = durationLabel(med)
        val durPaint = text(fonts.rethinkMed, 9f, Ink)
        canvas.drawText(
            duration,
            RIGHT - 8f - durPaint.measureText(duration),
            centeredBaseline(durPaint, top, rowH),
            durPaint,
        )
        canvas.drawRect(LEFT, top + rowH - 0.5f, RIGHT, top + rowH, fill(Hairline))
    }

    private fun drawHeldHeader(canvas: Canvas, fonts: CareFonts, top: Float) {
        canvas.drawRect(LEFT, top, RIGHT, top + 24f, fill(PeriwinkleFill))
        canvas.drawRect(LEFT, top + 23f, RIGHT, top + 24f, fill(Periwinkle))
        val paint = text(fonts.rethinkMed, 7.5f, PeriwinkleInk, 0.06f)
        val baseline = centeredBaseline(paint, top, 24f)
        canvas.drawText("MEDICINE & COMPOSITION", LEFT + 8f, baseline, paint)
        val action = "ACTION"
        canvas.drawText(action, LEFT + heldCol1 + (heldCol2 - paint.measureText(action)) / 2f, baseline, paint)
        canvas.drawText("NOTE", LEFT + heldCol1 + heldCol2 + 8f, baseline, paint)
    }

    private fun drawHeldRow(
        canvas: Canvas,
        fonts: CareFonts,
        nameL: StaticLayout,
        saltL: StaticLayout,
        noteL: StaticLayout,
        top: Float,
        rowH: Float,
    ) {
        val nameH = textBlockHeight(nameL, text(fonts.jakartaSemi, 11f, Ink), 1.2f)
        val saltH = textBlockHeight(saltL, text(fonts.rethinkReg, 8.5f, Secondary), 1.35f)
        val block = nameH + 3f + saltH
        val nameTop = top + (rowH - block) / 2f
        drawLayout(canvas, nameL, LEFT + 8f, nameTop)
        drawLayout(canvas, saltL, LEFT + 8f, nameTop + nameH + 3f)
        val tagPaint = text(fonts.rethinkSemi, 7f, PeriwinkleInk, 0.08f)
        val label = "HELD"
        val w = tagPaint.measureText(label) + 12f
        val h = 14f
        val left = LEFT + heldCol1 + (heldCol2 - w) / 2f
        val tagTop = top + (rowH - h) / 2f
        canvas.drawRoundRect(RectF(left, tagTop, left + w, tagTop + h), 3f, 3f, fill(PeriwinkleFill))
        canvas.drawText(label, left + 6f, centeredBaseline(tagPaint, tagTop, h), tagPaint)
        val noteH = textBlockHeight(noteL, text(fonts.rethinkReg, 9f, Ink), 1.45f)
        drawLayout(canvas, noteL, LEFT + heldCol1 + heldCol2 + 8f, top + (rowH - noteH) / 2f)
        canvas.drawRect(LEFT, top + rowH - 0.5f, RIGHT, top + rowH, fill(Hairline))
    }

    private fun drawContinuationHeader(canvas: Canvas, fonts: CareFonts, model: HandoverDocumentModel, top: Float) {
        val title = text(fonts.jakartaSemi, 8f, Ink, 0.08f)
        val meta = text(fonts.rethinkReg, 8f, Secondary)
        val baseline = top + 4f + ascentOf(title)
        canvas.drawText("PATIENT MEDICATION CARE RECORD", LEFT, baseline, title)
        val right = "${model.patientNameOrAlias}   ·   ${model.displayCode}"
        canvas.drawText(right, RIGHT - meta.measureText(right), baseline, meta)
        val rule = baseline + descentOf(title) + 6f
        canvas.drawRect(LEFT, rule, RIGHT, rule + 0.6f, fill(Ink))
    }

    private fun drawAnchoredFooter(canvas: Canvas, fonts: CareFonts, model: HandoverDocumentModel) {
        val top = FOOTER_TOP
        canvas.drawRect(LEFT, top, RIGHT, top + 0.8f, fill(Ink))
        val qrTop = top + 10f
        val qrLeft = LEFT
        drawVectorQr(canvas, model.zeroPhiQrJson, qrLeft, qrTop, 64f)
        drawQrBrackets(canvas, qrLeft, qrTop, 64f)

        val textLeft = qrLeft + 64f + 14f
        val textRightLimit = RIGHT - 128f
        val title = text(fonts.jakartaSemi, 8f, Ink, 0.08f)
        var baseline = qrTop + 2f + ascentOf(title)
        canvas.drawText("NEXT HOSPITAL VISIT QR", textLeft, baseline, title)
        val body = text(fonts.rethinkReg, 8.5f, Secondary)
        val copy = "Scan at your next clinic visit for instant offline verification. Zero personal identity data is stored in this code."
        val copyLayout = layoutOf(copy, body, textRightLimit - textLeft, 1.4f)
        val copyTop = baseline + descentOf(title) + 4f
        drawLayout(canvas, copyLayout, textLeft, copyTop)
        val teachY = copyTop + textBlockHeight(copyLayout, body, 1.4f) + 6f + ascentOf(body)
        val prefix = "Family Teach-Back Confirmed: "
        canvas.drawText(prefix, textLeft, teachY, body)
        val value = if (model.familyTeachbackConfirmed) "Yes" else "Pending"
        val valuePaint = text(fonts.rethinkSemi, 8.5f, Ink)
        canvas.drawText(value, textLeft + body.measureText(prefix), teachY, valuePaint)

        val cap = text(fonts.rethinkMed, 7f, Secondary, 0.08f)
        val name = text(fonts.rethinkMed, 9.5f, Ink)
        val datePaint = text(fonts.rethinkReg, 8.5f, Secondary)
        val clinician = model.activeVersion.clinicianName.ifBlank { "Clinician" }
        val date = model.formattedDate
        var rightBase = qrTop + 8f + ascentOf(cap)
        fun drawRight(valueText: String, paint: TextPaint, extra: Float) {
            canvas.drawText(valueText, RIGHT - paint.measureText(valueText), rightBase, paint)
            rightBase += lineHeight(paint) + extra
        }
        drawRight("PRESCRIBING CLINICIAN", cap, 3f)
        drawRight(clinician, name, 2f)
        drawRight(date, datePaint, 0f)
    }

    private fun drawMicroFooter(canvas: Canvas, fonts: CareFonts, pageIndex: Int, total: Int) {
        val paint = text(fonts.rethinkReg, 7.5f, Micro)
        canvas.drawText("Nijoush Clinical Medication Care Record", LEFT, MICRO_BASELINE, paint)
        val page = "Page $pageIndex of $total"
        canvas.drawText(page, RIGHT - paint.measureText(page), MICRO_BASELINE, paint)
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
        val quiet = 2f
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
                    canvas.drawRect(rx, ry, rx + cell, ry + cell, paint)
                }
            }
        }
    }

    private fun drawQrBrackets(canvas: Canvas, left: Float, top: Float, size: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = Periwinkle
            strokeCap = Paint.Cap.SQUARE
        }
        val arm = 7f
        val inset = -6f
        val l = left + inset
        val t = top + inset
        val r = left + size - inset
        val b = top + size - inset
        canvas.drawLine(l, t, l + arm, t, paint)
        canvas.drawLine(l, t, l, t + arm, paint)
        canvas.drawLine(r, t, r - arm, t, paint)
        canvas.drawLine(r, t, r, t + arm, paint)
        canvas.drawLine(l, b, l + arm, b, paint)
        canvas.drawLine(l, b, l, b - arm, paint)
        canvas.drawLine(r, b, r - arm, b, paint)
        canvas.drawLine(r, b, r, b - arm, paint)
    }

    private fun drawSunrise(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val stroke = stroke(color, 1f)
        val r = 3.2f
        val horizon = cy + 1.6f
        canvas.drawLine(cx - 5.2f, horizon, cx + 5.2f, horizon, stroke)
        canvas.drawArc(RectF(cx - r, horizon - r, cx + r, horizon + r), 180f, 180f, false, stroke)
        listOf(-90.0, -45.0, -135.0).forEach { deg ->
            val rad = Math.toRadians(deg)
            val x1 = cx + 4.6f * cos(rad).toFloat()
            val y1 = horizon + 4.6f * sin(rad).toFloat()
            val x2 = cx + 6.4f * cos(rad).toFloat()
            val y2 = horizon + 6.4f * sin(rad).toFloat()
            canvas.drawLine(x1, y1, x2, y2, stroke)
        }
    }

    private fun drawSun(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val stroke = stroke(color, 1f)
        canvas.drawCircle(cx, cy, 2.5f, stroke)
        for (i in 0 until 8) {
            val rad = Math.toRadians(i * 45.0)
            canvas.drawLine(
                cx + 3.8f * cos(rad).toFloat(),
                cy + 3.8f * sin(rad).toFloat(),
                cx + 5.6f * cos(rad).toFloat(),
                cy + 5.6f * sin(rad).toFloat(),
                stroke,
            )
        }
    }

    private fun drawMoon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val stroke = stroke(color, 1.05f)
        val outer = Path().apply { addCircle(cx - 0.3f, cy, 4.35f, Path.Direction.CW) }
        val bite = Path().apply { addCircle(cx + 2.15f, cy - 0.15f, 3.55f, Path.Direction.CW) }
        val crescent = Path()
        if (!crescent.op(outer, bite, Path.Op.DIFFERENCE)) return
        canvas.drawPath(crescent, stroke)
    }

    private fun stopReason(med: HandoverMedEntry): String {
        val raw = med.rationale.trim()
        if (raw.isNotBlank()) return raw
        return "Stopped at reconciliation. Do not take this medicine."
    }

    private fun durationLabel(med: HandoverMedEntry): String {
        val days = med.durationDays
        return when {
            days == null || days <= 0 -> "Daily"
            days == 1 -> "1 Day"
            else -> "$days Days"
        }
    }

    private fun loadFonts(): CareFonts {
        fun face(resId: Int, style: Int): Typeface {
            return runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull()
                ?: Typeface.create(Typeface.SANS_SERIF, style)
        }
        return CareFonts(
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
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun layoutOf(text: String, paint: TextPaint, width: Float, spacing: Float): StaticLayout {
        val clean = text.replace(Regex("[ \\t]+"), " ").trim()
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

    /**
     * Robolectric reports 0 ascent/descent for bundled fonts and a 35 px StaticLayout line.
     * Real devices report the face's hhea metrics. Fall back to the em size only when missing
     * so page breaks stay the same shape in both places.
     */
    private fun metricsReady(paint: TextPaint): Boolean = -paint.fontMetrics.ascent >= 0.5f

    private fun ascentOf(paint: TextPaint): Float {
        return if (metricsReady(paint)) -paint.fontMetrics.ascent else paint.textSize * 0.80f
    }

    private fun descentOf(paint: TextPaint): Float {
        return if (metricsReady(paint)) paint.fontMetrics.descent else paint.textSize * 0.22f
    }

    private fun lineHeight(paint: TextPaint): Float = ascentOf(paint) + descentOf(paint)

    private fun textBlockHeight(layout: StaticLayout, paint: TextPaint, spacing: Float): Float {
        if (metricsReady(paint)) return layout.height.toFloat()
        return paint.textSize * spacing * layout.lineCount.coerceAtLeast(1)
    }

    private fun centeredBaseline(paint: TextPaint, top: Float, height: Float): Float {
        val textH = lineHeight(paint)
        return top + (height - textH) / 2f + ascentOf(paint)
    }

    companion object {
        private const val PAGE_W = 595f
        private const val PAGE_H = 842f
        private const val MARGIN_TOP = 34f
        private const val LEFT = 40f
        private const val CONTENT_W = 515f
        private const val RIGHT = LEFT + CONTENT_W
        private const val CONTINUATION_H = 26f
        private const val FOOTER_H = 86f
        private const val FOOTER_TOP = PAGE_H - 34f - FOOTER_H
        private const val LAST_CONTENT_BOTTOM = FOOTER_TOP - 16f
        private const val OPEN_BOTTOM = 800f
        private const val MICRO_BASELINE = 824f

        private const val STOP = "stop"
        private const val SCHEDULE = "schedule"
        private const val HELD = "held"

        private val stopCol1 = CONTENT_W * 0.42f
        private val stopCol2 = CONTENT_W * 0.13f
        private val stopCol3 = CONTENT_W - stopCol1 - stopCol2
        private val schCol1 = CONTENT_W * 0.35f
        private val schCol2 = CONTENT_W * 0.11f
        private val schCol3 = CONTENT_W * 0.11f
        private val schCol4 = CONTENT_W * 0.11f
        private val schCol5 = CONTENT_W * 0.19f
        private val heldCol1 = CONTENT_W * 0.42f
        private val heldCol2 = CONTENT_W * 0.16f
        private val heldCol3 = CONTENT_W - heldCol1 - heldCol2

        private val White = Color.parseColor("#FFFFFF")
        private val Ink = Color.parseColor("#0D0F12")
        private val Secondary = Color.parseColor("#4E545C")
        private val Hairline = Color.parseColor("#E2E5E9")
        private val Dash = Color.parseColor("#9CA3AF")
        private val Micro = Color.parseColor("#6B7280")
        private val Bronze = Color.parseColor("#B28B6A")
        private val BronzeFill = Color.parseColor("#F6F1EC")
        private val BronzeInk = Color.parseColor("#6B4E35")
        private val Seafoam = Color.parseColor("#9ACAC6")
        private val SeafoamFill = Color.parseColor("#EDF6F5")
        private val SeafoamInk = Color.parseColor("#2B5C58")
        private val Periwinkle = Color.parseColor("#AAB9DD")
        private val PeriwinkleFill = Color.parseColor("#F1F4FA")
        private val PeriwinkleInk = Color.parseColor("#3B4D75")
    }
}
