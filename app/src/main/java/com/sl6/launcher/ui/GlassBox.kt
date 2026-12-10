package com.sl6.launcher.ui

import android.content.Context
import android.graphics.Point
import android.view.View
import android.widget.FrameLayout
import com.overdrive.app.overlay.glass.GlassWidgetView
import com.overdrive.glasskit.GlassHost

/** A box that sizes one glass widget to fit and centres its glass ([GlassHost.fit] and [GlassHost.place]). */
class GlassBox(context: Context) : FrameLayout(context) {
    private var widget: GlassWidgetView? = null
    private val at = Point()

    init { clipChildren = false; clipToPadding = false }

    fun set(v: GlassWidgetView) {
        if (widget === v) return
        removeAllViews()
        (v.parent as? FrameLayout)?.removeView(v)
        widget = v
        addView(v, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        if (width > 0) GlassHost.fit(v, width, height)
        requestLayout()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        widget?.let { GlassHost.fit(it, w, h) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
        widget?.let { if (w > 0 && h > 0) GlassHost.fit(it, w, h) }
        widget?.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val v: View = widget ?: return
        GlassHost.place(widget!!, r - l, b - t, at)
        v.layout(at.x, at.y, at.x + v.measuredWidth, at.y + v.measuredHeight)
    }
}
