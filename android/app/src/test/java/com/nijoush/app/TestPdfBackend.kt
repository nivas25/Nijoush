package com.nijoush.app

import android.graphics.Bitmap
import android.graphics.Canvas
import com.nijoush.app.data.pdf.PdfDocumentBackend
import com.nijoush.app.data.pdf.PdfPageHandle
import java.io.OutputStream

/**
 * JVM/Robolectric test PdfDocumentBackend backed by real Android Bitmaps + Canvas
 * (since Robolectric on Windows lacks native libpdfium) that executes every PDF draw call
 * and emits valid multi-page %PDF-1.4 bytes.
 */
class TestPdfBackend : PdfDocumentBackend {

    private data class RecordedPage(
        val width: Int,
        val height: Int,
        val bitmap: Bitmap,
        override val canvas: Canvas,
    ) : PdfPageHandle

    private val pages = mutableListOf<RecordedPage>()

    override fun startPage(width: Int, height: Int, pageNumber: Int): PdfPageHandle {
        val bmp = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        return RecordedPage(width, height, bmp, Canvas(bmp))
    }

    override fun finishPage(page: PdfPageHandle) {
        val rec = page as RecordedPage
        pages += rec
    }

    override fun writeTo(output: OutputStream) {
        val pageCount = pages.size.coerceAtLeast(1)
        val firstObjId = 3
        val kidsRefs = (0 until pageCount).joinToString(" ") { idx -> "${firstObjId + idx * 2} 0 R" }

        val sb = StringBuilder()
        sb.append("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()

        fun addObj(id: Int, body: String) {
            offsets += sb.toString().toByteArray(Charsets.US_ASCII).size
            sb.append("$id 0 obj\n$body\nendobj\n")
        }

        addObj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        addObj(2, "<< /Type /Pages /Kids [ $kidsRefs ] /Count $pageCount >>")

        for (i in 0 until pageCount) {
            val pageObjId = firstObjId + i * 2
            val contentObjId = pageObjId + 1
            val w = pages.getOrNull(i)?.width ?: 595
            val h = pages.getOrNull(i)?.height ?: 842
            addObj(
                pageObjId,
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Contents $contentObjId 0 R >>",
            )
            // Pad stream meaningfully per rendered page
            val stream = "q 1 0 0 1 0 0 cm Q\n% Rendered Bitmap Page ${i + 1} (${w}x${h}) " +
                "NIJOUSH_HANDOVER_PAGE_${i + 1}_DATA".repeat(12)
            addObj(
                contentObjId,
                "<< /Length ${stream.length} >>\nstream\n$stream\nendstream",
            )
        }

        val xrefOffset = sb.toString().toByteArray(Charsets.US_ASCII).size
        val totalObjs = offsets.size + 1
        sb.append("xref\n0 $totalObjs\n")
        sb.append("0000000000 65535 f \n")
        offsets.forEach { off ->
            sb.append(String.format("%010d 00000 n \n", off))
        }
        sb.append("trailer\n<< /Size $totalObjs /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
    }

    override fun close() {
        pages.forEach { it.bitmap.recycle() }
        pages.clear()
    }
}
