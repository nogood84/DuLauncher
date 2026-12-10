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
    private lateinit var drive: TextView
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
    private lateinit var fuelFill: View
    private lateinit var fuelKm: TextView

    private class ERow(val root: View, val pct: TextView, val fill: View, val km: TextView)

    private fun Activity.energyRow(label: String, color: Int): ERow {
        val r = hbox(12)
        r.addView(text(label, 17, C.MUTED, 700), lp(dp(58), WRAP))
        val track = FrameLayout(this).apply { background = round(C.TRACK, 4) }
        val fill = View(this).apply { background = round(color, 4); pivotX = 0f; scaleX = 0f }
        track.addView(fill, FrameLayout.LayoutParams(MATCH, MATCH))
        r.addView(track, lp(dp(140), dp(8)))
        val pct = text("—%", 24, color, 700, display = true)
        r.addView(pct, lp(dp(80), WRAP))
        val km = text("— km", 24, C.TEXT, 600, display = true)
        r.addView(km)
        return ERow(r, pct, fill, km)
    }
    private lateinit var kw: TextView
    private lateinit var odo: TextView
    lateinit var navDist: TextView; private set
    lateinit var navText: TextView; private set
    lateinit var navIcon: ImageView; private set
    private var lastSpeed = -1
    private var web: WebView? = null
    private var lastJs = ""
    var carColor = "#8FA3B8"

    private fun Activity.at(v: View, x: Float, y: Float, w: Int, h: Int): FrameLayout.LayoutParams =
        FrameLayout.LayoutParams(w, h).apply { leftMargin = dp(x); topMargin = dp(y) }

    fun build(mock: Boolean): View = with(a) {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        // Full-screen WebGL scene: procedural road, terrain, ridges and sky with fog, plus the 3D car from behind.
        root.addView(carWeb(), FrameLayout.LayoutParams(MATCH, MATCH))

        // ── top bar ──
        val clock = TextClock(this).apply {
            format24Hour = "dd/MM/yyyy  HH:mm"; format12Hour = "dd/MM/yyyy  HH:mm"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dpf(26)); setTextColor(C.TEXT)
            typeface = Fonts.grotesk(context); includeFontPadding = false
        }
        root.addView(clock, at(root, 300f, 40f, WRAP, WRAP))
        leaf = icon(R.drawable.ic_leaf, 30, Color.parseColor("#7CF0B0"))
        root.addView(leaf, at(root, 560f, 84f, dp(32), dp(32)))
        ready = text("OK", 26, Color.parseColor("#5BE38F"), 700, display = true)
        root.addView(ready, at(root, 605f, 82f, WRAP, WRAP))
        lowBeam = icon(R.drawable.ic_low_beam, 30, Color.parseColor("#5BE38F"))
        highBeam = icon(R.drawable.ic_high_beam, 30, Color.parseColor("#4C9EFF"))
        root.addView(lowBeam, at(root, 660f, 84f, dp(34), dp(34)))
        root.addView(highBeam, at(root, 705f, 84f, dp(34), dp(34)))

        val speedBox = vbox(0, Gravity.CENTER_HORIZONTAL)
        speed = text("0", 88, C.TEXT, 600, display = true, gravity = Gravity.CENTER).apply { includeFontPadding = false }
        speedBox.addView(speed, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        speedBox.addView(text("km/h", 22, C.MUTED, 500, gravity = Gravity.CENTER), lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        root.addView(speedBox, FrameLayout.LayoutParams(dp(260), WRAP).apply { leftMargin = dp(830f); topMargin = dp(28f) })

        gear = text("P", 44, C.TEXT, 700, display = true)
        root.addView(gear, at(root, 1110f, 48f, WRAP, WRAP))
        mode = text("EV", 26, Color.parseColor("#5BE38F"), 700, display = true)
        root.addView(mode, at(root, 1190f, 60f, WRAP, WRAP))
        drive = text("", 24, Color.parseColor("#4C9EFF"), 700, display = true)
        root.addView(drive, at(root, 1190f, 96f, WRAP, WRAP))
        outside = text("—°C", 26, C.TEXT, 600, display = true)
        root.addView(outside, at(root, 1330f, 60f, WRAP, WRAP))

        // ── tyres, left ──
        // Glass panels keep the tyre and energy text readable over the scene.
        root.addView(View(this).apply { background = round(Color.parseColor("#990A1A30"), 22) }, at(root, 110f, 236f, dp(480), dp(230)))
        root.addView(View(this).apply { background = round(Color.parseColor("#990A1A30"), 18) }, at(root, 186f, 518f, dp(450), dp(92)))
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

        // ── bottom left: battery and fuel, each with %, bar and range ──
        val energy = vbox(8)
        val ev = energyRow("PIN", Color.parseColor("#5BE38F")); socText = ev.pct; socFill = ev.fill; range = ev.km
        val fu = energyRow("XĂNG", Color.parseColor("#FFB547")); fuel = fu.pct; fuelFill = fu.fill; fuelKm = fu.km
        energy.addView(ev.root); energy.addView(fu.root)
        root.addView(energy, at(root, 200f, 530f, WRAP, WRAP))

        root.addView(View(this).apply { background = round(Color.parseColor("#990A1A30"), 18) }, at(root, 1360f, 588f, dp(400), dp(64)))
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
        w.loadUrl("https://appassets.androidplatform.net/car/scene.html")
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
        mode.text = when (v.energyMode) { VehicleSnapshot.ENERGY_MODE_HEV -> "HEV"; VehicleSnapshot.ENERGY_MODE_EV -> "EV"; else -> "EV" }
        drive.text = when (s.driveMode) { "ECO" -> "ECO"; "SPORT" -> "SPORT"; "NORMAL" -> "NORMAL"; "SNOW" -> "TUYẾT"; else -> "" }
        drive.setTextColor(when (s.driveMode) { "SPORT" -> Color.parseColor("#FF6B5A"); "ECO" -> Color.parseColor("#5BE38F"); else -> Color.parseColor("#4C9EFF") })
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
        fuel.text = s.fuelPct?.let { "$it%" } ?: "—%"
        fuelFill.scaleX = (s.fuelPct ?: 0) / 100f
        fuelKm.text = s.fuelKm?.let { "$it km" } ?: "— km"
        kw.text = if (v.packPowerKw.isNaN()) "— kW" else "${v.packPowerKw.roundToInt()} kW"
        odo.text = s.odoKm?.let { "ODO  $it km" } ?: "ODO —"
        val sp = s.speedKmh ?: 0
        if (sp != lastSpeed) { lastSpeed = sp; web?.evaluateJavascript("window.setSpeed && setSpeed($sp)", null) }
        push(s.lightsOn, v.brake == VehicleSnapshot.YES)
    }

    fun release() { web?.destroy(); web = null }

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

}
