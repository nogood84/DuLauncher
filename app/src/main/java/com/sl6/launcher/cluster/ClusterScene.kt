package com.sl6.launcher.cluster

import com.sl6.launcher.R
import com.sl6.launcher.ui.*
import com.overdrive.rails.VehicleSnapshot

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * "Toàn cảnh" cluster layout, our own take on a scene-style cluster: a road scene with the 3D car seen from
 * behind in the middle, speed and gear across the top, tyres on the left, the map panel on the right and
 * battery / power / ODO along the bottom. Designed on a 1920×720 dp canvas inside the Sealion 6 frame
 * (diagonal top corners, rounded bottom corners), so nothing sits in the masked corners.
 */
class ClusterScene(private val a: Activity, private val accent: Int) {
    companion object {
        const val W = 1920f
        const val H = 720f
        /** Map panel, in canvas dp: the map app floats here in freeform on the car. */
        val MAP = RectF(1370f, 150f, 1790f, 560f)
    }

    private lateinit var speed: TextView
    private lateinit var gear: TextView
    private lateinit var mode: TextView
    private lateinit var outside: TextView
    private lateinit var ready: TextView
    private lateinit var leaf: ImageView
    private lateinit var lowBeam: ImageView
    private lateinit var highBeam: ImageView
    private val tyreP = arrayOfNulls<TextView>(4)
    private val tyreT = arrayOfNulls<TextView>(4)
    private lateinit var socText: TextView
    private lateinit var socFill: View
    private lateinit var range: TextView
    private lateinit var fuel: TextView
    private lateinit var kw: TextView
    private lateinit var odo: TextView
    lateinit var navDist: TextView; private set
    lateinit var navText: TextView; private set
    lateinit var navIcon: ImageView; private set
    private lateinit var backdrop: Backdrop
    private var web: WebView? = null
    private var lastJs = ""
    var carColor = "#8FA3B8"

    private fun Activity.at(v: View, x: Float, y: Float, w: Int, h: Int): FrameLayout.LayoutParams =
        FrameLayout.LayoutParams(w, h).apply { leftMargin = dp(x); topMargin = dp(y) }

    fun build(mock: Boolean): View = with(a) {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        backdrop = Backdrop(this)
        root.addView(backdrop, FrameLayout.LayoutParams(MATCH, MATCH))

        // 3D car on the road, seen from behind.
        root.addView(carWeb(), at(root, 700f, 300f, dp(520), dp(380)))

        // ── top bar ──
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dpf(30)); setTextColor(C.TEXT)
            typeface = Fonts.grotesk(context); includeFontPadding = false
        }
        root.addView(clock, at(root, 330f, 62f, WRAP, WRAP))
        leaf = icon(R.drawable.ic_leaf, 30, Color.parseColor("#7CF0B0"))
        root.addView(leaf, at(root, 450f, 60f, dp(32), dp(32)))
        ready = text("OK", 26, Color.parseColor("#5BE38F"), 700, display = true)
        root.addView(ready, at(root, 520f, 58f, WRAP, WRAP))
        lowBeam = icon(R.drawable.ic_low_beam, 30, Color.parseColor("#5BE38F"))
        highBeam = icon(R.drawable.ic_high_beam, 30, Color.parseColor("#4C9EFF"))
        root.addView(lowBeam, at(root, 470f, 104f, dp(34), dp(34)))
        root.addView(highBeam, at(root, 520f, 104f, dp(34), dp(34)))

        val speedBox = vbox(0, Gravity.CENTER_HORIZONTAL)
        speed = text("0", 88, C.TEXT, 600, display = true, gravity = Gravity.CENTER).apply { includeFontPadding = false }
        speedBox.addView(speed, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        speedBox.addView(text("km/h", 22, C.MUTED, 500, gravity = Gravity.CENTER), lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        root.addView(speedBox, FrameLayout.LayoutParams(dp(260), WRAP).apply { leftMargin = dp(830f); topMargin = dp(28f) })

        gear = text("P", 44, C.TEXT, 700, display = true)
        root.addView(gear, at(root, 1110f, 48f, WRAP, WRAP))
        mode = text("EV", 26, Color.parseColor("#5BE38F"), 700, display = true)
        root.addView(mode, at(root, 1190f, 60f, WRAP, WRAP))
        outside = text("—°C", 26, C.TEXT, 600, display = true)
        root.addView(outside, at(root, 1300f, 60f, WRAP, WRAP))

        // ── tyres, left ──
        val car = ImageView(this).apply { setImageResource(R.drawable.car_top); alpha = 0.9f }
        root.addView(car, at(root, 300f, 250f, dp(96), dp(190)))
        val pos = listOf(130f to 262f, 420f to 262f, 130f to 372f, 420f to 372f)
        for (i in 0 until 4) {
            val box = vbox(2, if (i % 2 == 0) Gravity.END else Gravity.START)
            tyreP[i] = text("—", 26, C.TEXT, 600, display = true)
            tyreT[i] = text("—", 18, C.MUTED, 500)
            box.addView(tyreP[i]); box.addView(tyreT[i])
            root.addView(box, FrameLayout.LayoutParams(dp(150), WRAP).apply { leftMargin = dp(pos[i].first); topMargin = dp(pos[i].second) })
        }

        // ── map panel, right ──
        val map = FrameLayout(this).apply {
            background = MapTexture(this@with); clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        val nav = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = round(Color.parseColor("#E6169C8C"), 16)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        navIcon = ImageView(this).apply { setImageResource(R.drawable.ic_map); imageTintList = ColorStateList.valueOf(Color.WHITE) }
        nav.addView(navIcon, lp(dp(40), dp(40)).apply { rightMargin = dp(12) })
        val navTexts = vbox(2)
        navDist = text("", 22, Color.WHITE, 700).apply { maxLines = 1 }
        navText = text("", 16, Color.parseColor("#DDF7F1")).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        navTexts.addView(navDist); navTexts.addView(navText)
        nav.addView(navTexts, lp(0, WRAP, 1f))
        map.addView(nav, FrameLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(14), dp(14), dp(14), 0) })
        if (mock) map.addView(text("Trên xe: ứng dụng bản đồ hiện ở đây", 15, C.TEXT, gravity = Gravity.CENTER).apply {
                background = round(Color.parseColor("#CC0A1529"), 12); setPadding(dp(12), dp(6), dp(12), dp(6))
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(14) })
        root.addView(map, at(root, MAP.left, MAP.top, dp(MAP.width()), dp(MAP.height())))

        // ── bottom bar ──
        val batt = hbox(14)
        batt.addView(text("PIN", 18, C.MUTED, 700))
        val socCol = vbox(4)
        socText = text("—%", 24, Color.parseColor("#5BE38F"), 700, display = true)
        val track = FrameLayout(this).apply { background = round(C.TRACK, 4) }
        socFill = View(this).apply { background = round(Color.parseColor("#5BE38F"), 4); pivotX = 0f; scaleX = 0f }
        track.addView(socFill, FrameLayout.LayoutParams(MATCH, MATCH))
        socCol.addView(socText); socCol.addView(track, lp(dp(150), dp(8)))
        batt.addView(socCol)
        range = text("— km", 34, C.TEXT, 600, display = true)
        batt.addView(range, lp(WRAP, WRAP).apply { leftMargin = dp(18) })
        fuel = text("XĂNG —%", 22, Color.parseColor("#FFB547"), 700, display = true)
        batt.addView(fuel, lp(WRAP, WRAP).apply { leftMargin = dp(24) })
        root.addView(batt, at(root, 210f, 590f, WRAP, WRAP))

        val right = hbox(36)
        kw = text("0 kW", 30, C.TEXT, 600, display = true)
        odo = text("ODO —", 26, C.TEXT, 600, display = true)
        right.addView(kw); right.addView(odo)
        root.addView(right, at(root, 1380f, 600f, WRAP, WRAP))

        if (mock) root.addView(ClusterFrameMask(this), FrameLayout.LayoutParams(MATCH, MATCH))
        root
    }

    private fun Activity.icon(res: Int, sizeDp: Int, tint: Int) = ImageView(this).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(tint)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun Activity.carWeb(): View {
        val w = WebView(this)
        w.setBackgroundColor(Color.TRANSPARENT)
        w.settings.javaScriptEnabled = true
        w.settings.allowFileAccess = false
        w.isVerticalScrollBarEnabled = false; w.isHorizontalScrollBarEnabled = false
        w.addJavascriptInterface(object { @JavascriptInterface fun loaded() { w.post { lastJs = ""; push(false, false) } } }, "Native")
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val u = req.url
                if (u.host != "appassets.androidplatform.net") return null
                val path = u.path?.trimStart('/') ?: return null
                val mime = when {
                    path.endsWith(".html") -> "text/html"
                    path.endsWith(".js") -> "application/javascript"
                    path.endsWith(".glb") -> "model/gltf-binary"
                    else -> "application/octet-stream"
                }
                return runCatching {
                    WebResourceResponse(mime, if (mime.startsWith("text") || mime.endsWith("javascript")) "utf-8" else null, assets.open(path))
                }.getOrNull()
            }
        }
        w.loadUrl("https://appassets.androidplatform.net/car/index.html?view=rear")
        web = w
        return w
    }

    private fun push(lights: Boolean, brake: Boolean) {
        val js = "window.setCar && setCar('$carColor', $lights, $brake)"
        if (js == lastJs) return
        lastJs = js
        web?.evaluateJavascript(js, null)
    }

    fun render(s: CarState, v: VehicleSnapshot, unit: String) {
        speed.text = (s.speedKmh ?: 0).toString()
        gear.text = s.gear ?: "—"
        mode.text = if (s.fuelPct != null && v.powerLevel == 2) "HEV" else "EV"
        outside.text = s.outsideC?.let { "$it°C" } ?: "—°C"
        val isReady = v.ready == VehicleSnapshot.YES || (s.speedKmh ?: 0) > 0
        ready.visibility = if (isReady) View.VISIBLE else View.INVISIBLE
        leaf.alpha = if (isReady) 1f else 0.35f
        val known = v.lampsKnown
        lowBeam.visibility = if (s.lightsOn || (known and VehicleSnapshot.LAMP_LOW_BEAM != 0 && v.lamps and VehicleSnapshot.LAMP_LOW_BEAM != 0)) View.VISIBLE else View.INVISIBLE
        highBeam.visibility = if (known and VehicleSnapshot.LAMP_HIGH_BEAM != 0 && v.lamps and VehicleSnapshot.LAMP_HIGH_BEAM != 0) View.VISIBLE else View.INVISIBLE
        for (i in 0 until 4) {
            val k = s.tyreKpa[i]
            tyreP[i]?.text = when {
                k == null -> "—"
                unit == "bar" -> "%.1f bar".format(k / 100f)
                unit == "psi" -> "%.1f psi".format(k * 0.1450377f)
                else -> "$k kPa"
            }
            tyreT[i]?.text = s.tyreTempC[i]?.let { "$it °C" } ?: "— °C"
        }
        socText.text = s.evPct?.let { "$it%" } ?: "—%"
        socFill.scaleX = (s.evPct ?: 0) / 100f
        range.text = s.evKm?.let { "$it km" } ?: "— km"
        fuel.text = "XĂNG " + (s.fuelPct?.let { "$it%" } ?: "—%") + (s.fuelKm?.let { " · $it km" } ?: "")
        kw.text = if (v.packPowerKw.isNaN()) "— kW" else "${v.packPowerKw.roundToInt()} kW"
        odo.text = s.odoKm?.let { "ODO  $it km" } ?: "ODO —"
        val sp = (s.speedKmh ?: 0).toFloat()
        if (sp != backdrop.speedKmh) { backdrop.speedKmh = sp; backdrop.invalidate() }
        push(s.lightsOn, v.brake == VehicleSnapshot.YES)
    }

    fun release() { web?.destroy(); web = null; backdrop.stop() }

    /** Sky, mountains and a road whose lane dashes run with the speed. */
    private class Backdrop(ctx: android.content.Context) : View(ctx) {
        var speedKmh = 0f
        private var offset = 0f
        private var last = 0L
        private var running = true
        private val sky = Paint()
        private val ground = Paint()
        private val hill1 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3A74AE") }
        private val hill2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2C5F94") }
        private val road = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CCE6F2FF"); style = Paint.Style.FILL }
        private val p1 = Path(); private val p2 = Path(); private val pr = Path()
        private var horizon = 0f

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            val W = w.toFloat(); val H = h.toFloat()
            horizon = H * 0.42f
            sky.shader = LinearGradient(0f, 0f, 0f, horizon, Color.parseColor("#0A1C33"), Color.parseColor("#1F5A8C"), Shader.TileMode.CLAMP)
            ground.shader = LinearGradient(0f, horizon, 0f, H, Color.parseColor("#14406A"), Color.parseColor("#06182C"), Shader.TileMode.CLAMP)
            road.shader = LinearGradient(0f, horizon, 0f, H, Color.parseColor("#1A4C7A"), Color.parseColor("#0C2440"), Shader.TileMode.CLAMP)
            p1.reset(); p1.moveTo(0f, horizon)
            val ridge1 = floatArrayOf(0f, .04f, .06f, .09f, .11f, .13f, .16f, .07f, .22f, .11f, .3f, .04f, .38f, 0f)
            var i = 0; while (i < ridge1.size) { p1.lineTo(W * ridge1[i], horizon - H * ridge1[i + 1]); i += 2 }
            p1.lineTo(W * .38f, horizon); p1.close()
            p2.reset(); p2.moveTo(W * .55f, horizon)
            val ridge2 = floatArrayOf(.6f, .05f, .66f, .11f, .72f, .06f, .8f, .13f, .88f, .07f, .95f, .1f, 1f, .05f)
            i = 0; while (i < ridge2.size) { p2.lineTo(W * ridge2[i], horizon - H * ridge2[i + 1]); i += 2 }
            p2.lineTo(W, horizon); p2.close()
            val cx = W * 0.5f
            pr.reset(); pr.moveTo(cx - W * 0.012f, horizon); pr.lineTo(cx + W * 0.012f, horizon)
            pr.lineTo(cx + W * 0.2f, H); pr.lineTo(cx - W * 0.2f, H); pr.close()
        }

        fun stop() { running = false }

        override fun onDraw(c: Canvas) {
            val W = width.toFloat(); val H = height.toFloat()
            c.drawRect(0f, 0f, W, horizon, sky)
            c.drawRect(0f, horizon, W, H, ground)
            c.drawPath(p1, hill1); c.drawPath(p2, hill2)
            c.drawPath(pr, road)
            val now = System.nanoTime() / 1_000_000L
            if (last != 0L) offset = (offset + speedKmh / 3.6f * (now - last) / 1000f * 0.12f) % 1f
            last = now
            val cx = W * 0.5f
            // Lane lines: two edges at x = ±0.1 W at the bottom, dashed by depth.
            for (side in listOf(-1f, 1f)) {
                var d = 0f
                while (d < 1f) {
                    val t0 = ((d + offset) % 1f); val t1 = (t0 + 0.06f).coerceAtMost(1f)
                    fun y(t: Float) = horizon + (H - horizon) * t * t
                    fun x(t: Float) = cx + side * (W * 0.006f + W * 0.1f * t * t)
                    val wd0 = 1f + 5f * t0 * t0; val wd1 = 1f + 5f * t1 * t1
                    val q = Path()
                    q.moveTo(x(t0) - wd0, y(t0)); q.lineTo(x(t0) + wd0, y(t0)); q.lineTo(x(t1) + wd1, y(t1)); q.lineTo(x(t1) - wd1, y(t1)); q.close()
                    c.drawPath(q, line)
                    d += 0.16f
                }
            }
            if (running && speedKmh > 0.5f) postInvalidateOnAnimation() else last = 0L
        }

        fun kick() { if (speedKmh > 0.5f) postInvalidateOnAnimation() }
    }

    /** A dark street-grid look behind the nav card (the real map app covers it on the car). */
    private class MapTexture(ctx: android.content.Context) : android.graphics.drawable.Drawable() {
        private val bg = Paint().apply { color = Color.parseColor("#0E3156") }
        private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2C6AA6"); strokeWidth = 3f }
        private val main = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4F8FD0"); strokeWidth = 6f }
        private val r = 18f * ctx.resources.displayMetrics.density
        override fun draw(c: Canvas) {
            val b = bounds
            c.save()
            val clip = Path().apply { addRoundRect(RectF(b), r, r, Path.Direction.CW) }
            c.clipPath(clip)
            c.drawRect(b, bg)
            var x = b.left - b.height().toFloat()
            while (x < b.right) { c.drawLine(x, b.bottom.toFloat(), x + b.height() * 0.6f, b.top.toFloat(), st); x += 46f }
            var y = b.top.toFloat()
            while (y < b.bottom) { c.drawLine(b.left.toFloat(), y, b.right.toFloat(), y + b.width() * 0.25f, st); y += 52f }
            c.drawLine(b.left + b.width() * 0.2f, b.bottom.toFloat(), b.left + b.width() * 0.75f, b.top.toFloat(), main)
            c.restore()
        }
        override fun getOutline(outline: android.graphics.Outline) { outline.setRoundRect(bounds, r) }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
    }

    fun onSpeedChanged() = backdrop.kick()
}
