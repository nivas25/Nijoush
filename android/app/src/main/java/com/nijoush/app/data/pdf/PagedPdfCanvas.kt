package com.nijoush.app.data.pdf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import java.io.Closeable
import java.io.OutputStream

/**
 * Custom Span applying bundled Plus Jakarta Sans or JetBrains Mono weights cleanly across minSdk 26+.
 */
class PdfTypefaceSpan(private val customTypeface: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) {
        tp.typeface = customTypeface
    }

    override fun updateMeasureState(tp: TextPaint) {
        tp.typeface = customTypeface
    }
}

interface PdfPageHandle {
    val canvas: Canvas
}

interface PdfDocumentBackend : Closeable {
    fun startPage(width: Int, height: Int, pageNumber: Int): PdfPageHandle
    fun finishPage(page: PdfPageHandle)
    fun writeTo(output: OutputStream)
}

class AndroidPdfDocumentBackend : PdfDocumentBackend {
    private val doc = PdfDocument()

    private class Handle(val page: PdfDocument.Page) : PdfPageHandle {
        override val canvas: Canvas get() = page.canvas
    }

    override fun startPage(width: Int, height: Int, pageNumber: Int): PdfPageHandle {
        val info = PdfDocument.PageInfo.Builder(width, height, pageNumber).create()
        return Handle(doc.startPage(info))
    }

    override fun finishPage(page: PdfPageHandle) {
        doc.finishPage((page as Handle).page)
    }

    override fun writeTo(output: OutputStream) {
        doc.writeTo(output)
    }

    override fun close() {
        doc.close()
    }
}

/**
 * Two-pass A4 paginator guaranteeing zero clipping or overlap at page margins
 * and exact "Page X of Y" running footers on every generated PDF page.
 */
class PagedPdfCanvas(
    private val typefaces: PdfTypefaces,
    private val footerLabel: String = "Nijoush Clinical Handover",
    private val totalPagesKnown: Int = 1,
    private val backend: PdfDocumentBackend? = null,
) {
    private var currentPage: PdfPageHandle? = null
    private var currentCanvas: Canvas? = null
    var pageCount: Int = 1
        private set
    var currentY: Float = PdfDesignTokens.MARGIN_TOP
        private set

    init {
        if (backend != null) {
            startPhysicalPage(1)
        }
    }

    private fun startPhysicalPage(pageNum: Int) {
        val b = backend ?: return
        val handle = b.startPage(
            PdfDesignTokens.PAGE_WIDTH,
            PdfDesignTokens.PAGE_HEIGHT,
            pageNum,
        )
        currentPage = handle
        val canvas = handle.canvas
        val bgPaint = Paint().apply {
            style = Paint.Style.FILL
            color = PdfDesignTokens.White
        }
        canvas.drawRect(0f, 0f, PdfDesignTokens.PAGE_WIDTH.toFloat(), PdfDesignTokens.PAGE_HEIGHT.toFloat(), bgPaint)
        currentCanvas = canvas
    }

    fun ensureSpace(heightNeeded: Float, onPageBreak: ((Canvas?, Float) -> Float)? = null) {
        if (currentY + heightNeeded > PdfDesignTokens.CONTENT_BOTTOM) {
            breakPage()
            if (onPageBreak != null) {
                currentY = onPageBreak(currentCanvas, currentY)
            }
        }
    }

    fun breakPage() {
        val b = backend
        val page = currentPage
        val canvas = currentCanvas
        if (b != null && page != null && canvas != null) {
            PdfDesignTokens.drawRunningFooter(
                canvas = canvas,
                typefaces = typefaces,
                pageIndex = pageCount,
                totalPages = totalPagesKnown,
                leftExtra = footerLabel,
            )
            b.finishPage(page)
        }
        pageCount += 1
        currentY = PdfDesignTokens.MARGIN_TOP
        if (b != null) {
            startPhysicalPage(pageCount)
        }
    }

    fun renderBlock(
        height: Float,
        gapAfter: Float = 0f,
        onPageBreak: ((Canvas?, Float) -> Float)? = null,
        draw: (Canvas?, Float) -> Unit,
    ) {
        ensureSpace(height, onPageBreak)
        draw(currentCanvas, currentY)
        currentY += height + gapAfter
    }

    fun finish(): Int {
        val b = backend
        val page = currentPage
        val canvas = currentCanvas
        if (b != null && page != null && canvas != null) {
            PdfDesignTokens.drawRunningFooter(
                canvas = canvas,
                typefaces = typefaces,
                pageIndex = pageCount,
                totalPages = totalPagesKnown,
                leftExtra = footerLabel,
            )
            b.finishPage(page)
            currentPage = null
            currentCanvas = null
        }
        return pageCount
    }

    companion object {
        fun renderWithExactPageCount(
            typefaces: PdfTypefaces,
            footerLabel: String = "Nijoush Clinical Handover",
            backendFactory: () -> PdfDocumentBackend = { AndroidPdfDocumentBackend() },
            body: (PagedPdfCanvas) -> Unit,
        ): Pair<PdfDocumentBackend, Int> {
            // Pass 1: exact dry-run measurement without allocating PDF pages
            val measurePass = PagedPdfCanvas(typefaces = typefaces, footerLabel = footerLabel)
            body(measurePass)
            val totalPages = measurePass.pageCount.coerceAtLeast(1)

            // Pass 2: draw all pages with exact Page X of Y footer
            val backend = backendFactory()
            val drawPass = PagedPdfCanvas(
                typefaces = typefaces,
                footerLabel = footerLabel,
                totalPagesKnown = totalPages,
                backend = backend,
            )
            body(drawPass)
            drawPass.finish()
            return backend to totalPages
        }
    }
}
