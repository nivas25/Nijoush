package com.nijoush.app.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.nijoush.app.R
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure vector Canvas Path illustrations & clinical glyphs for razor-sharp PDF print rendering.
 * Downscales R.drawable.nijoush_swan_logo cleanly to <= 140x140 px to prevent multi-MB PDF bloat.
 */
object PdfVectorIcons {

    @Volatile
    private var cachedLogoBitmap: Bitmap? = null

    private fun glyphPaint(color: Int, strokeWidth: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        this.strokeWidth = strokeWidth
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    fun drawStopCircleIcon(canvas: Canvas, cx: Float, cy: Float, radius: Float, bgColor: Int, iconColor: Int) {
        canvas.drawCircle(cx, cy, radius, fillPaint(bgColor))
        val d = radius * 0.44f
        val paint = glyphPaint(iconColor, radius * 0.22f)
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, paint)
        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, paint)
    }

    fun drawCheckCircleIcon(canvas: Canvas, cx: Float, cy: Float, radius: Float, bgColor: Int, iconColor: Int) {
        canvas.drawCircle(cx, cy, radius, fillPaint(bgColor))
        val path = Path().apply {
            moveTo(cx - radius * 0.46f, cy + radius * 0.04f)
            lineTo(cx - radius * 0.10f, cy + radius * 0.38f)
            lineTo(cx + radius * 0.48f, cy - radius * 0.34f)
        }
        canvas.drawPath(path, glyphPaint(iconColor, radius * 0.22f))
    }

    fun drawStopIcon(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        val d = radius * 0.62f
        val paint = glyphPaint(color, radius * 0.26f)
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, paint)
        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, paint)
    }

    fun drawCheckIcon(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        val path = Path().apply {
            moveTo(cx - radius * 0.58f, cy + radius * 0.05f)
            lineTo(cx - radius * 0.12f, cy + radius * 0.48f)
            lineTo(cx + radius * 0.62f, cy - radius * 0.42f)
        }
        canvas.drawPath(path, glyphPaint(color, radius * 0.26f))
    }

    fun drawSunriseIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val stroke = glyphPaint(color, size * 0.13f)
        val r = size * 0.28f
        val horizonY = cy + size * 0.20f
        canvas.drawLine(cx - size * 0.44f, horizonY, cx + size * 0.44f, horizonY, stroke)
        val oval = RectF(cx - r, horizonY - r, cx + r, horizonY + r)
        canvas.drawArc(oval, 180f, 180f, false, stroke)
        val angles = listOf(-90.0, -42.0, -138.0)
        for (deg in angles) {
            val rad = Math.toRadians(deg)
            val x1 = cx + (r * 1.45f) * cos(rad).toFloat()
            val y1 = horizonY + (r * 1.45f) * sin(rad).toFloat()
            val x2 = cx + (r * 1.95f) * cos(rad).toFloat()
            val y2 = horizonY + (r * 1.95f) * sin(rad).toFloat()
            canvas.drawLine(x1, y1, x2, y2, stroke)
        }
    }

    fun drawSunIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val stroke = glyphPaint(color, size * 0.13f)
        val r = size * 0.22f
        canvas.drawCircle(cx, cy, r, fillPaint(color))
        for (i in 0 until 8) {
            val rad = Math.toRadians(i * 45.0)
            val x1 = cx + (r * 1.45f) * cos(rad).toFloat()
            val y1 = cy + (r * 1.45f) * sin(rad).toFloat()
            val x2 = cx + (r * 1.95f) * cos(rad).toFloat()
            val y2 = cy + (r * 1.95f) * sin(rad).toFloat()
            canvas.drawLine(x1, y1, x2, y2, stroke)
        }
    }

    fun drawMoonIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.36f
        val path = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
        val cutout = Path().apply { addCircle(cx + r * 0.48f, cy - r * 0.28f, r * 0.86f, Path.Direction.CW) }
        path.op(cutout, Path.Op.DIFFERENCE)
        canvas.drawPath(path, fillPaint(color))
    }

    fun drawShieldAlertIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val stroke = glyphPaint(color, size * 0.12f)
        val w = size * 0.36f
        val h = size * 0.44f
        val shield = Path().apply {
            moveTo(cx, cy - h)
            lineTo(cx + w, cy - h * 0.55f)
            lineTo(cx + w * 0.85f, cy + h * 0.30f)
            quadTo(cx, cy + h * 0.98f, cx, cy + h)
            quadTo(cx, cy + h * 0.98f, cx - w * 0.85f, cy + h * 0.30f)
            lineTo(cx - w, cy - h * 0.55f)
            close()
        }
        canvas.drawPath(shield, stroke)
        canvas.drawLine(cx, cy - h * 0.35f, cx, cy + h * 0.14f, stroke)
        canvas.drawCircle(cx, cy + h * 0.42f, size * 0.06f, fillPaint(color))
    }

    fun drawNabhSealIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val stroke = glyphPaint(color, size * 0.12f)
        canvas.drawCircle(cx, cy, size * 0.38f, stroke)
        drawCheckIcon(canvas, cx, cy, size * 0.28f, color)
    }

    /**
     * Downscales the logo cleanly to max 140x140 px once (cached) before drawing to PdfDocument,
     * keeping embedded image size tiny (~20-40 KB instead of 7+ MB!).
     */
    fun drawSwanLogo(canvas: Canvas, context: Context, left: Float, top: Float, size: Float) {
        val bmp = getOrCreateSmallLogo(context) ?: return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val dst = RectF(left, top, left + size, top + size)
        canvas.drawBitmap(bmp, null, dst, paint)
    }

    private fun getOrCreateSmallLogo(context: Context): Bitmap? {
        cachedLogoBitmap?.let { if (!it.isRecycled) return it }
        return synchronized(this) {
            cachedLogoBitmap?.let { if (!it.isRecycled) return it }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, R.drawable.nijoush_swan_logo, opts)
            var sample = 1
            while (opts.outWidth / sample > 280 || opts.outHeight / sample > 280) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = runCatching {
                BitmapFactory.decodeResource(context.resources, R.drawable.nijoush_swan_logo, decodeOpts)
            }.getOrNull() ?: return null

            val maxDim = 140
            val scaled = if (decoded.width > maxDim || decoded.height > maxDim) {
                val ratio = maxDim.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
                val tw = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val th = (decoded.height * ratio).toInt().coerceAtLeast(1)
                val out = Bitmap.createScaledBitmap(decoded, tw, th, true)
                if (out != decoded) decoded.recycle()
                out
            } else {
                decoded
            }
            cachedLogoBitmap = scaled
            scaled
        }
    }
}
