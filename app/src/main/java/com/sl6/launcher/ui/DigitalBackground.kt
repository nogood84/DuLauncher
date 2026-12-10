package com.sl6.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The home screen's ground: a deep-blue gradient, two soft glows in the accent and in violet, a fine dot grid
 * and a few light traces. Painted once per size into a bitmap, so it costs nothing per frame.
 */
class DigitalBackground(private val ctx: Context, private val accent: Int) : Drawable() {
    private var cache: Bitmap? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        cache?.recycle(); cache = null
        if (bounds.width() > 0 && bounds.height() > 0) cache = paint(bounds.width(), bounds.height())
    }

    private fun paint(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val d = ctx.resources.displayMetrics.density
        p.shader = LinearGradient(0f, 0f, w * 0.35f, h.toFloat(),
            intArrayOf(Color.parseColor("#163056"), Color.parseColor("#0F2144"), Color.parseColor("#0A1530")), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        fun glow(x: Float, y: Float, r: Float, color: Int, alpha: Int) {
            p.shader = RadialGradient(x, y, r, Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, p)
        }
        glow(w * 0.12f, h * 0.05f, w * 0.45f, accent, 110)
        glow(w * 0.92f, h * 0.95f, w * 0.5f, Color.parseColor("#7B5CFF"), 90)
        glow(w * 0.62f, h * 0.35f, w * 0.3f, Color.parseColor("#2FD5FF"), 40)
        p.shader = null
        // dot grid
        val step = 32f * d
        p.color = Color.argb(34, 180, 210, 255)
        var y = step / 2
        while (y < h) { var x = step / 2; while (x < w) { c.drawCircle(x, y, 1.2f * d, p); x += step }; y += step }
        // light traces
        p.strokeWidth = 1.2f * d; p.style = Paint.Style.STROKE
        p.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(Color.TRANSPARENT, Color.argb(90, 120, 200, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawLine(0f, h * 0.083f, w.toFloat(), h * 0.083f, p)
        c.drawLine(0f, h * 0.875f, w.toFloat(), h * 0.875f, p)
        p.shader = null; p.style = Paint.Style.FILL
        return b
    }

    override fun draw(canvas: Canvas) { cache?.let { canvas.drawBitmap(it, bounds.left.toFloat(), bounds.top.toFloat(), null) } }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
