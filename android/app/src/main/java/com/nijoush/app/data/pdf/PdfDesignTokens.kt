package com.nijoush.app.data.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/**
 * Editorial medical print design tokens, reliable static typeface loaders,
 * and exact StaticLayout measurement utilities for crisp, lightweight (< 600 KB) A4 PDFs.
 *
 * Uses static platform SANS_SERIF weights (zero variable TTF subsetting bloat or broken space advances
 * inside Android Skia PdfDocument).
 */
object PdfDesignTokens {
    const val PAGE_WIDTH = 595
    const val PAGE_HEIGHT = 842
    const val MARGIN_H = 32f
    const val MARGIN_TOP = 18f
    const val FOOTER_HEIGHT = 24f
    const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_H * 2f) // 531 pt
    const val CONTENT_BOTTOM = PAGE_HEIGHT - FOOTER_HEIGHT // 816 pt

    // Core Print Palette
    val White = Color.parseColor("#FFFFFF")
    val Petrol = Color.parseColor("#0B3B49")
    val PetrolHeaderBg = Color.parseColor("#E6F4F3")
    val AuditHeaderBg = Color.parseColor("#EAF2F4")
    val InkPrimary = Color.parseColor("#111827")
    val InkSecondary = Color.parseColor("#475569")
    val InkMuted = Color.parseColor("#64748B")
    val SurfaceMuted = Color.parseColor("#F8FAFC")
    val Hairline = Color.parseColor("#E2E8F0")
    val HeaderRule = Color.parseColor("#CBD5E1")

    // Action Status Tints
    val StopHeaderBg = Color.parseColor("#FEE2E2")
    val StopFill = Color.parseColor("#FFF1F2")
    val StopAccent = Color.parseColor("#991B1B")
    val StopBadgeBg = Color.parseColor("#FEE2E2")

    val ContinueFill = Color.parseColor("#E6F4F3")
    val ContinueAccent = Color.parseColor("#0F766E")

    val StartFill = Color.parseColor("#E8F0F8")
    val StartAccent = Color.parseColor("#0B3B49")

    val HoldHeaderBg = Color.parseColor("#FEF3C7")
    val HoldFill = Color.parseColor("#FFFBEB")
    val HoldAccent = Color.parseColor("#92400E")

    val FooterTextColor = Color.parseColor("#64748B")

    fun loadTypefaces(@Suppress("UNUSED_PARAMETER") context: Context): PdfTypefaces {
        val regular = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            ?: Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        return PdfTypefaces(
            jakartaRegular = regular,
            jakartaSemiBold = medium,
            jakartaBold = bold,
            monoRegular = regular,
            monoBold = bold,
        )
    }

    /**
     * Never uses negative letterSpacing so Skia PdfDocument preserves crisp word spaces cleanly.
     */
    fun makeTextPaint(
        typeface: Typeface,
        textSizePt: Float,
        color: Int,
        letterSpacing: Float = 0f,
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        this.textSize = textSizePt
        this.color = color
        this.letterSpacing = letterSpacing.coerceAtLeast(0f)
    }

    fun measureLayout(
        text: CharSequence,
        paint: TextPaint,
        maxWidth: Float,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
        lineSpacingMult: Float = 1.42f,
    ): StaticLayout {
        val safeWidth = maxWidth.toInt().coerceAtLeast(1)
        val clean = if (text is String) {
            text.replace(Regex("[ \\t]+"), " ")
        } else {
            text
        }
        return StaticLayout.Builder.obtain(clean, 0, clean.length, paint, safeWidth)
            .setAlignment(alignment)
            .setLineSpacing(0f, lineSpacingMult)
            .setIncludePad(false)
            .build()
    }

    fun drawStaticLayout(canvas: Canvas, layout: StaticLayout, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    fun drawRoundedTonalBox(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        fillColor: Int,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, paint)
    }

    fun drawHorizontalHairline(
        canvas: Canvas,
        left: Float,
        right: Float,
        y: Float,
        color: Int = Hairline,
        thickness: Float = 0.65f,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
        }
        canvas.drawRect(left, y, right, y + thickness, paint)
    }

    fun drawRunningFooter(
        canvas: Canvas,
        typefaces: PdfTypefaces,
        pageIndex: Int,
        totalPages: Int,
        leftExtra: String = "Nijoush Clinical Handover",
    ) {
        drawHorizontalHairline(canvas, MARGIN_H, PAGE_WIDTH - MARGIN_H, PAGE_HEIGHT - 22f, Hairline, 0.5f)
        val paint = makeTextPaint(typefaces.jakartaRegular, 7.6f, FooterTextColor)
        val baselineY = PAGE_HEIGHT - 10f
        canvas.drawText(leftExtra, MARGIN_H, baselineY, paint)
        val pageLabel = "Page $pageIndex of $totalPages"
        val labelWidth = paint.measureText(pageLabel)
        canvas.drawText(pageLabel, PAGE_WIDTH - MARGIN_H - labelWidth, baselineY, paint)
    }
}

data class PdfTypefaces(
    val jakartaRegular: Typeface,
    val jakartaSemiBold: Typeface,
    val jakartaBold: Typeface,
    val monoRegular: Typeface,
    val monoBold: Typeface,
)
