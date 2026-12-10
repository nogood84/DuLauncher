package com.sl6.launcher.cluster

import com.sl6.launcher.R
import com.sl6.launcher.ui.CarLink
import com.sl6.launcher.ui.CarState
import com.sl6.launcher.ui.NavState
import com.sl6.launcher.ui.Prefs
import com.sl6.launcher.ui.*

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shown on the cluster's "fission" display while cast. BYD's gauges are hidden during a cast,
 * so this draws speed, gear, energy and the next turn. In the layout mode it fills the left
 * [STRIP_FRACTION] of the panel and the map app floats over the rest in freeform.
 * Designed on a 720 dp tall canvas (the panel is assumed 1920x720; real size is measured).
 */
class ClusterActivity : Activity() {
    companion object {
        const val STRIP_FRACTION = 0.36f
        @Volatile var current: ClusterActivity? = null
    }

    private lateinit var link: CarLink
    private var scene: ClusterScene? = null
    private val ui = Handler(Looper.getMainLooper())
    private val worker = HandlerThread("cluster-car").apply { start() }
    private val bg = Handler(worker.looper)
    private var accent = 0

    private lateinit var speed: TextView
    private lateinit var gear: TextView
    private lateinit var evText: TextView; private lateinit var evBar: View
    private lateinit var fuelText: TextView; private lateinit var fuelBar: View
    private lateinit var navDist: TextView; private lateinit var navText: TextView; private lateinit var navIcon: ImageView
    private lateinit var navCard: View
    private lateinit var warn: TextView

    private val navListener: (NavState.Guidance?) -> Unit = { renderNav(it) }

    override fun attachBaseContext(newBase: Context) {
        val wm = newBase.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val m = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
        val h = minOf(m.widthPixels, m.heightPixels).toFloat()
        val cfg = Configuration(newBase.resources.configuration)
        cfg.densityDpi = max(60, (h / 720f * 160f).roundToInt())
        cfg.fontScale = 1f
        super.attachBaseContext(newBase.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        val prefs = Prefs(this)
        accent = prefs.accent
        val sceneMode = intent.getStringExtra("mode") == Prefs.CL_SCENE
        if (sceneMode) scene = ClusterScene(this, accent).also { it.carColor = prefs.carColor }
        val unit = prefs.tyreUnit
        link = CarLink(this) { s, v, _ -> scene?.render(s, v, unit) ?: render(s) }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val mock = intent.getBooleanExtra("mock", false)
        val sc = scene
        if (sc != null) {
            setContentView(sc.build(mock))
            navDist = sc.navDist; navText = sc.navText; navIcon = sc.navIcon
        } else build(intent.getBooleanExtra("full", false), mock)
    }

    override fun onResume() {
        super.onResume()
        NavState.listen(navListener); renderNav(NavState.current)
        link.start()
    }

    override fun onPause() {
        super.onPause()
        NavState.unlisten(navListener); link.stop()
    }

    override fun onDestroy() {
        if (current === this) current = null
        scene?.release(); link.release(); worker.quitSafely(); super.onDestroy()
    }

    private fun build(full: Boolean, mock: Boolean = false) {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        // Speed block
        val speedBlock = vbox(4, Gravity.CENTER_HORIZONTAL)
        gear = text("P", 34, accent, 700, display = true, gravity = Gravity.CENTER).apply {
            background = round(C.CHIP, 18); setPadding(dp(22), dp(8), dp(22), dp(8))
        }
        speed = text("0", 180, C.TEXT, 600, display = true, gravity = Gravity.CENTER)
        speedBlock.addView(gear, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        speedBlock.addView(speed)
        speedBlock.addView(text("km/h", 30, C.MUTED, 500, gravity = Gravity.CENTER))
        warn = text("", 24, C.BG, 700, gravity = Gravity.CENTER).apply {
            background = round(C.AMBER, 14); setPadding(dp(16), dp(6), dp(16), dp(6)); visibility = View.GONE
        }
        speedBlock.addView(warn)

        // Energy block
        val energy = vbox(16)
        energy.addView(bar("EV", accent).also { evText = it.second; evBar = it.third }.first, lp(MATCH, WRAP))
        energy.addView(bar("Xăng", C.AMBER).also { fuelText = it.second; fuelBar = it.third }.first, lp(MATCH, WRAP))

        // Navigation card
        val nav = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = round(C.CARD, 26); setPadding(dp(22), dp(18), dp(22), dp(18))
        }
        navIcon = ImageView(this).apply { setImageResource(R.drawable.ic_map); imageTintList = android.content.res.ColorStateList.valueOf(accent) }
        nav.addView(navIcon, lp(dp(72), dp(72)).apply { rightMargin = dp(18) })
        val navTexts = vbox(4)
        navDist = text("", 40, C.TEXT, 700, display = true)
        navText = text("", 24, C.MUTED).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        navTexts.addView(navDist); navTexts.addView(navText)
        nav.addView(navTexts, lp(0, WRAP, 1f))
        navCard = nav

        val clock = TextClock(this).apply {
            format24Hour = "dd/MM  HH:mm"; format12Hour = "dd/MM  HH:mm"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dpf(30)); setTextColor(C.MUTED)
            typeface = Fonts.grotesk(context); includeFontPadding = false
        }

        if (!full) {
            // Real Sealion 6 frame cuts the top corners diagonally: keep the clock centred, pad the sides.
            val strip = vbox(22).apply { setPadding(dp(96), dp(28), dp(36), dp(96)); setBackgroundColor(C.BG) }
            strip.addView(clock, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
            strip.addView(speedBlock, lp(MATCH, WRAP))
            strip.addView(energy, lp(MATCH, WRAP))
            strip.addView(View(this), lp(MATCH, 0, 1f))
            strip.addView(navCard, lp(MATCH, WRAP))
            root.addView(strip, FrameLayout.LayoutParams(0, MATCH).also { lpStrip ->
                root.post { lpStrip.width = (root.width * STRIP_FRACTION).toInt(); strip.layoutParams = lpStrip }
            })
            // Right side stays black: the map app floats over it in freeform.
            root.addView(text(if (mock) "Vùng bản đồ\n(trên xe: Google Maps / Vietmap nổi ở đây)" else "Đang mở bản đồ…", 26, C.FAINT, gravity = Gravity.CENTER).apply {
                    if (mock) background = round(C.WELL, 0)
                },
                FrameLayout.LayoutParams(MATCH, MATCH).also { lpHint ->
                    root.post { lpHint.leftMargin = (root.width * STRIP_FRACTION).toInt(); }
                })
        } else {
            val row = hbox(0, Gravity.CENTER_VERTICAL).apply { setPadding(dp(130), dp(36), dp(130), dp(36)); setBackgroundColor(C.BG) }
            val leftCol = vbox(20).apply { addView(clock); addView(energy, lp(MATCH, WRAP)) }
            row.addView(leftCol, lp(0, WRAP, 1f))
            row.addView(speedBlock, lp(0, WRAP, 1f))
            row.addView(navCard, lp(0, WRAP, 1.2f))
            root.addView(row, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        if (mock) root.addView(ClusterFrameMask(this), FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
    }

    private fun bar(label: String, color: Int): Triple<View, TextView, View> {
        val v = vbox(8)
        val r = LinearLayout(this)
        r.addView(text(label, 24, color, 600), lp(0, WRAP, 1f))
        val value = text("—", 24, C.TEXT, 600); r.addView(value)
        v.addView(r, lp(MATCH, WRAP))
        val track = FrameLayout(this).apply { background = round(C.TRACK, 6) }
        val fill = View(this).apply { background = round(color, 6); pivotX = 0f; scaleX = 0f }
        track.addView(fill, FrameLayout.LayoutParams(MATCH, MATCH))
        v.addView(track, lp(MATCH, dp(12)))
        return Triple(v, value, fill)
    }

    private fun render(s: CarState) {
        speed.text = s.speedKmh?.toString() ?: "—"
        gear.text = s.gear ?: "—"
        evText.text = listOfNotNull(s.evPct?.let { "$it%" }, s.evKm?.let { "$it km" }).joinToString(" · ").ifEmpty { "—" }
        evBar.scaleX = (s.evPct ?: 0) / 100f
        fuelText.text = listOfNotNull(s.fuelPct?.let { "$it%" }, s.fuelKm?.let { "$it km" }).joinToString(" · ").ifEmpty { "—" }
        fuelBar.scaleX = (s.fuelPct ?: 0) / 100f
        val w = listOfNotNull(if (s.doorsOpen) "Cửa đang mở" else null, if (s.trunkOpen) "Cốp đang mở" else null)
        warn.text = w.joinToString(" · "); warn.visibility = if (w.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun renderNav(g: NavState.Guidance?) {
        if (g == null) {
            navDist.text = "Không có chỉ đường"; navText.text = "Mở Google Maps và bắt đầu dẫn đường"
            navIcon.setImageResource(R.drawable.ic_map)
            navIcon.imageTintList = android.content.res.ColorStateList.valueOf(accent)
            return
        }
        navDist.text = g.title; navText.text = g.text
        if (g.icon != null) { navIcon.setImageDrawable(g.icon); navIcon.imageTintList = null }
    }
}
