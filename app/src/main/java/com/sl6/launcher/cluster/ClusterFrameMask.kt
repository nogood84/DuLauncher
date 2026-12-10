package com.sl6.launcher.cluster

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Test-only overlay: blacks out what the Sealion 6 instrument frame hides (diagonal top corners,
 * rounded bottom corners), traced from a photo of the real cluster. Drawn only on the simulated
 * cluster so layouts can be checked against the visible area.
 */
class ClusterFrameMask(ctx: Context) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B8C2D0"); style = Paint.Style.STROKE; strokeWidth = 4f
    }
    private val outer = Path()
    private val inner = Path()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val W = w.toFloat(); val H = h.toFloat()
        inner.reset()
        inner.moveTo(0f, H * 0.28f)
        inner.lineTo(W * 0.12f, 0f)
        inner.lineTo(W * 0.88f, 0f)
        inner.lineTo(W, H * 0.28f)
        inner.lineTo(W, H * 0.84f)
        inner.quadTo(W, H, W - W * 0.06f, H)
        inner.lineTo(W * 0.06f, H)
        inner.quadTo(0f, H, 0f, H * 0.84f)
        inner.close()
        outer.reset()
        outer.addRect(0f, 0f, W, H, Path.Direction.CW)
        outer.addPath(inner)
        outer.fillType = Path.FillType.EVEN_ODD
    }

    override fun onDraw(c: Canvas) {
        c.drawPath(outer, fill)
        c.drawPath(inner, edge)
    }
}
