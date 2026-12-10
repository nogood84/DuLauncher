package com.sl6.launcher.ui

import com.overdrive.app.overlay.glass.GlassBatteryView
import com.overdrive.app.overlay.glass.GlassChargingView
import com.overdrive.app.overlay.glass.GlassPowerView
import com.overdrive.app.overlay.glass.GlassTripView
import com.overdrive.app.overlay.glass.GlassWidgetView
import com.overdrive.glasskit.GlassSpan
import com.overdrive.glasskit.card.CardBattery
import com.overdrive.glasskit.card.CardCharge
import com.overdrive.glasskit.card.CardKeys
import com.overdrive.glasskit.card.CardTyres
import com.overdrive.glasskit.card.NONE
import com.overdrive.glasskit.card.NO
import com.overdrive.glasskit.card.YES
import com.overdrive.glasskit.GlassDataBoard
import com.overdrive.glasskit.GlassHost
import com.overdrive.glasskit.GlassNightSource
import com.overdrive.rails.VehicleCommand
import com.overdrive.rails.VehicleSnapshot
import com.sl6.launcher.R
import com.sl6.launcher.cluster.ClusterCast
import com.sl6.launcher.core.CoreService
import org.json.JSONObject

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeActivity : ScaledActivity() {
    private lateinit var prefs: Prefs
    private var builtVersion = -1
    private var accent = 0

    private lateinit var link: CarLink
    private val ui = Handler(Looper.getMainLooper())
    private var state: CarState? = null

    // Module 4: OverDrive's glass widgets (glasskit, MIT), fed from the rails snapshot.
    private val board = GlassDataBoard()
    private var glass: GlassHost? = null
    private var gBattery: GlassWidgetView? = null
    private var gCharging: GlassWidgetView? = null
    private var gTrip: GlassWidgetView? = null
    private var gPower: GlassWidgetView? = null
    private var energySlot: FrameLayout? = null
    private var energyView: View? = null
    private var chargeChip: TextView? = null
    private var tripSlot: GlassBox? = null
    private var powerSlot: FrameLayout? = null
    private var gTyres: GlassWidgetView? = null
    private var showingCharging: Boolean? = null
    private var media: MediaHub? = null

    // Views updated from data
    private lateinit var dateText: TextView
    private lateinit var outsideText: TextView
    private lateinit var netText: TextView
    private lateinit var btIcon: ImageView
    private lateinit var wifiIcon: ImageView
    private lateinit var aqChip: FrameLayout
    private lateinit var aqText: TextView
    private lateinit var aqIcon: ImageView
    private lateinit var totalText: TextView
    private lateinit var gearText: TextView
    private lateinit var plateText: TextView
    private lateinit var doorChip: TextView
    private lateinit var trunkChip: TextView
    private var web: WebView? = null
    private lateinit var evKm: TextView; private lateinit var evPct: TextView; private lateinit var evBar: View
    private lateinit var fuelKm: TextView; private lateinit var fuelPct: TextView; private lateinit var fuelBar: View
    private val tyreValue = arrayOfNulls<TextView>(4)
    private val tyreUnit = arrayOfNulls<TextView>(4)
    private val tyreTemp = arrayOfNulls<TextView>(4)
    private lateinit var doorsTile: TextView; private lateinit var consTile: TextView; private lateinit var odoTile: TextView
    private lateinit var mediaSource: TextView; private lateinit var mediaTitle: TextView; private lateinit var mediaArtist: TextView
    private lateinit var mediaArt: ImageView; private lateinit var mediaPlay: ImageView; private lateinit var mediaBar: View
    private lateinit var mediaBarTrack: FrameLayout
    private lateinit var mapPanel: FrameLayout
    private lateinit var mapChip: TextView
    private lateinit var driverText: TextView; private lateinit var passText: TextView; private lateinit var fanText: TextView
    private lateinit var autoBtn: FrameLayout; private lateinit var autoText: TextView
    private lateinit var acBtn: FrameLayout; private lateinit var acText: TextView
    private var lastCarJs = ""
    private var castBtn: FrameLayout? = null
    private var castIcon: ImageView? = null

    private val minute = object : Runnable {
        override fun run() { renderStatus(); ui.postDelayed(this, 15_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        CoreService.start(this)
        link = CarLink(this) { st, snap, x -> state = st; render(); feedGlass(snap, x) }
        build()
        if (savedInstanceState == null) ClusterCast.recoverAfterBoot(this)
    }

    override fun onResume() {
        super.onResume()
        if (builtVersion != prefs.version) build()
        applySystemBars()
        ClusterCast.listener = { msg -> android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show(); renderCast() }
        renderCast()
        link.start()
        glass?.resume()
        Updater.maybeAutoCheck(this) { r ->
            android.widget.Toast.makeText(this, "DuLauncher có bản mới ${r.versionName}: mở Cài đặt › Cập nhật để cài", android.widget.Toast.LENGTH_LONG).show()
        }
        ui.removeCallbacks(minute); ui.post(minute)
        media?.stop(); media = MediaHub(this) { np, ok -> renderMedia(np, ok) }.also { it.start() }
    }

    override fun onPause() {
        super.onPause()
        link.stop(); glass?.pause()
        ui.removeCallbacks(minute)
        media?.stop(); media = null
        ClusterCast.listener = null
    }

    override fun onDestroy() {
        web?.destroy(); glass?.release(); link.release(); super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { /* launcher: stay home */ }

    override fun onNewIntent(intent: Intent?) { super.onNewIntent(intent) }

    // ───────────────────────────── layout ─────────────────────────────

    private fun build() {
        builtVersion = prefs.version
        initGlass()
        accent = prefs.accent
        web?.destroy(); web = null; lastCarJs = ""
        val root = vbox().apply { background = DigitalBackground(this@HomeActivity, accent) }
        val content = vbox(20).apply { setPadding(dp(28), dp(20), dp(28), 0) }
        content.addView(header(), lp(MATCH, dp(52)))
        val main = hbox(20, Gravity.TOP)
        main.addView(carCard(), lp(dp(384), MATCH))  // 1/5 of the 1920 dp canvas
        val right = vbox(20)
        right.addView(mapCard(), lp(MATCH, 0, 1f))
        main.addView(right, lp(0, MATCH, 1f))
        content.addView(main, lp(MATCH, 0, 1f))
        content.addView(View(this), lp(MATCH, 0))  // trailing gap before dock
        root.addView(content, lp(MATCH, 0, 1f))
        root.addView(dock(), lp(MATCH, dp(128)))
        setContentView(root)
        state?.let { render() }
        renderStatus()
    }

    private fun header(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0) }
        val left = hbox(20, Gravity.BOTTOM)
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"
            textSize = 0f
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dpf(40)); setTextColor(C.TEXT)
            typeface = Fonts.grotesk(context); fontVariationSettings = "'wght' 600"; includeFontPadding = false
            letterSpacing = -0.0125f
        }
        dateText = text("", 20, C.MUTED)
        left.addView(clock); left.addView(dateText)
        row.addView(left, lp(0, WRAP, 1f))

        val right = hbox(28)
        outsideText = text("", 20, C.MUTED)
        right.addView(hbox(8).apply { addView(icon(R.drawable.ic_sun, 26, C.MUTED)); addView(outsideText) })
        aqIcon = icon(R.drawable.ic_air, 24)
        aqText = text("", 18, weight = 600)
        val aqRow = hbox(10).apply { addView(aqIcon); addView(aqText) }
        aqChip = pressable(aqRow, C.CARD, 24) { togglePurifier() }.apply {
            setPadding(dp(16), 0, dp(16), 0)
            contentDescription = "Chất lượng không khí trong xe, bấm để bật hoặc tắt lọc không khí"
        }
        right.addView(aqChip, lp(WRAP, dp(48)))
        netText = text("", 20, C.TEXT, 600)
        right.addView(netText)
        btIcon = icon(R.drawable.ic_bt, 26, C.MUTED)
        wifiIcon = icon(R.drawable.ic_wifi, 26, C.MUTED)
        right.addView(btIcon); right.addView(wifiIcon)
        row.addView(right)
        return row
    }

    private fun carCard(): View {
        val card = vbox(12).apply { background = round(C.CARD, 28); setPadding(dp(18), dp(18), dp(18), dp(18)) }

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(text("Sealion 6", 26, weight = 600, display = true), lp(0, WRAP, 1f))
        totalText = text("", 17, C.MUTED)
        gearText = text("", 18, accent, 600).apply { background = round(C.CHIP, 20); setPadding(dp(16), dp(8), dp(16), dp(8)) }
        top.addView(hbox(12).apply { addView(totalText); addView(gearText) })
        card.addView(top, lp(MATCH, WRAP))

        // 3D model well
        val well = FrameLayout(this).apply { background = round(C.WELL, 20); clipToOutline = true }
        if (prefs.show3d) well.addView(carWebView(), flp(MATCH, MATCH, Gravity.CENTER))
        else well.addView(ImageView(this).apply { setImageResource(R.drawable.car_top); rotation = -90f }, flp(MATCH, MATCH, Gravity.CENTER))
        well.addView(text("Mô hình 3D: Ddiaz Design · CC BY-NC-SA 4.0", 12, C.MUTED),
            flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(12), 0, 0, dp(8)) })
        plateText = text(prefs.plate, 17, Color.parseColor("#111111"), 700, display = true).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#F4F6F8")); cornerRadius = dpf(4); setStroke(dp(2), Color.parseColor("#111111"))
            }
            setPadding(dp(10), dp(3), dp(10), dp(3)); contentDescription = "Biển số xe"
        }
        well.addView(plateText, flp(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(12), dp(14), 0) })
        doorChip = warnChip("Cửa đang mở"); trunkChip = warnChip("Cốp đang mở")
        well.addView(hbox(8).apply { addView(doorChip); addView(trunkChip) },
            flp(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(dp(14), dp(12), 0, 0) })
        card.addView(well, lp(MATCH, 0, 1f).apply { height = 0 })
        (well.layoutParams as LinearLayout.LayoutParams).apply { weight = 1f }
        well.minimumHeight = dp(100)

        // Energy
        val energy = LinearLayout(this)
        val ev = energyBlock("Pin", accent).also { evKm = it.km; evPct = it.pct; evBar = it.bar }
        val fu = energyBlock("Xăng", C.AMBER).also { fuelKm = it.km; fuelPct = it.pct; fuelBar = it.bar }
        energy.addView(ev.root, lp(0, WRAP, 1f)); energy.addView(View(this), lp(dp(26), 1)); energy.addView(fu.root, lp(0, WRAP, 1f))
        energy.background = round(C.TILE, 18); energy.setPadding(dp(14), dp(12), dp(14), dp(12))
        energyView = energy
        chargeChip = text("⚡", 13, C.BG, 700).apply {
            maxLines = 1; isSingleLine = true
            background = round(accent, 8); setPadding(dp(8), dp(2), dp(8), dp(2)); visibility = View.GONE
        }
        // Next to the battery %, so both columns keep % and bar at the same height.
        val evRoot = ev.root as LinearLayout
        val pctRow = hbox(8, Gravity.CENTER_VERTICAL)
        val pctIdx = evRoot.indexOfChild(ev.pct)
        val pctLp = ev.pct.layoutParams
        evRoot.removeView(ev.pct)
        pctRow.addView(ev.pct); pctRow.addView(chargeChip)
        evRoot.addView(pctRow, pctIdx, pctLp)
        // EV/HEV merged into OverDrive's glass battery widget (switches to the charging widget while charging).
        // Horizontal glass battery strip (swaps to the charging strip while charging).
        energySlot = FrameLayout(this)
        card.addView(energySlot, lp(MATCH, dp(122)))

        // Tyres
        val tyres = vbox(10)
        tyres.addView(text("Lốp xe", 18, weight = 600))
        val grid = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val leftCol = vbox(8); val rightCol = vbox(8)
        val names = listOf("Trước trái", "Trước phải", "Sau trái", "Sau phải")
        for (i in listOf(0, 2)) leftCol.addView(tyreTile(i, names[i], false), lp(MATCH, WRAP))
        for (i in listOf(1, 3)) rightCol.addView(tyreTile(i, names[i], true), lp(MATCH, WRAP))
        grid.addView(leftCol, lp(0, WRAP, 1f))
        grid.addView(ImageView(this).apply {
            setImageResource(R.drawable.car_top); contentDescription = "Sơ đồ xe nhìn từ trên với 4 lốp"
        }, lp(dp(100), dp(150)).apply { setMargins(dp(8), 0, dp(8), 0) })
        grid.addView(rightCol, lp(0, WRAP, 1f))
        tyres.addView(grid, lp(MATCH, WRAP))
        // Tyres merged into OverDrive's glass power widget: per-wheel pressure on a chassis, plus live kW.
        // Glass tyres card: top-down car, pressure and temperature at each wheel.
        powerSlot = FrameLayout(this).apply { gTyres?.let { addView(it, flp(MATCH, MATCH, Gravity.CENTER)) } }
        card.addView(powerSlot, lp(MATCH, dp(196)))

        // Stat tiles
        val tiles = LinearLayout(this)
        doorsTile = statTile(tiles, "Cửa xe")
        consTile = statTile(tiles, "Tiêu thụ")
        odoTile = statTile(tiles, "ODO", last = true)
        // The stat tiles gave way to OverDrive's glass trip widget (tap: trip and charging history).
        tripSlot = GlassBox(this).apply {
            gTrip?.let { set(it) }
            setOnClickListener { startActivity(Intent(this@HomeActivity, TripsActivity::class.java)) }
        }
        card.addView(tripSlot, lp(MATCH, dp(132)))
        // Music player sits at the bottom of the left column.
        card.addView(mediaCard(), lp(MATCH, WRAP))
        return card
    }

    private fun warnChip(s: String) = text(s, 15, C.BG, 600).apply {
        background = round(C.AMBER, 10); setPadding(dp(10), dp(4), dp(10), dp(4)); visibility = View.GONE
    }

    private class Energy(val root: View, val km: TextView, val pct: TextView, val bar: View)

    private fun energyBlock(label: String, color: Int): Energy {
        val v = vbox()
        val r = LinearLayout(this)
        r.addView(text(label, 17, color, 600), lp(0, WRAP, 1f))
        val km = text("—", 15, C.MUTED, 600); r.addView(km)
        v.addView(r, lp(MATCH, WRAP))
        val pct = text("—", 30, weight = 600, display = true)
        v.addView(pct, lp(WRAP, WRAP).apply { topMargin = dp(2) })
        val track = FrameLayout(this).apply { background = round(C.TRACK, 5) }
        val bar = View(this).apply { background = round(color, 5); pivotX = 0f }
        track.addView(bar, flp(MATCH, MATCH, Gravity.START))
        v.addView(track, lp(MATCH, dp(10)).apply { topMargin = dp(8) })
        return Energy(v, km, pct, bar)
    }

    private fun tyreTile(i: Int, name: String, right: Boolean): View {
        val g = if (right) Gravity.END else Gravity.START
        val t = vbox(0, g).apply { background = round(C.TILE, 14); setPadding(dp(12), dp(8), dp(12), dp(8)) }
        t.addView(text(name, 14, C.MUTED))
        val row = hbox(6, Gravity.BOTTOM)
        tyreValue[i] = text("—", 24, weight = 600, display = true)
        tyreUnit[i] = text(prefs.tyreUnit, 13, C.MUTED)
        row.addView(tyreValue[i]); row.addView(tyreUnit[i], lp(WRAP, WRAP).apply { bottomMargin = dp(3) })
        t.addView(row, lp(WRAP, dp(32)))
        tyreTemp[i] = text("—", 14); t.addView(tyreTemp[i])
        return t
    }

    private fun statTile(parent: LinearLayout, label: String, last: Boolean = false): TextView {
        val t = vbox(2).apply { background = round(C.TILE, 14); setPadding(dp(14), dp(12), dp(14), dp(12)) }
        t.addView(text(label, 15, C.MUTED))
        val v = text("—", 20, weight = 600); t.addView(v)
        parent.addView(t, lp(0, WRAP, 1f).apply { if (!last) rightMargin = dp(10) })
        return v
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun carWebView(): View {
        val w = WebView(this)
        w.setBackgroundColor(Color.TRANSPARENT)
        w.settings.javaScriptEnabled = true
        w.settings.allowFileAccess = false
        w.isVerticalScrollBarEnabled = false; w.isHorizontalScrollBarEnabled = false
        w.addJavascriptInterface(object {
            @JavascriptInterface fun loaded() { ui.post { lastCarJs = ""; pushCar() } }
        }, "Native")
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
        w.loadUrl("https://appassets.androidplatform.net/car/index.html")
        web = w
        return w
    }

    private fun pushCar() {
        val js = "window.setCar && setCar('${prefs.carColor}', ${state?.lightsOn == true})"
        if (js == lastCarJs) return
        lastCarJs = js
        web?.evaluateJavascript(js, null)
    }

    private fun mediaCard(): View {
        val card = vbox(10).apply { background = round(C.TILE, 22); setPadding(dp(16), dp(14), dp(16), dp(14)) }
        val row = hbox(12)
        mediaArt = ImageView(this).apply {
            background = round(C.TRACK, 14); clipToOutline = true
            setImageResource(R.drawable.ic_music); imageTintList = ColorStateList.valueOf(C.FAINT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE; setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        row.addView(mediaArt, lp(dp(60), dp(60)))
        val info = vbox(2)
        mediaSource = text("BLUETOOTH", 13, accent, 600)
        mediaTitle = text("Không có bài đang phát", 18, weight = 600).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        mediaArtist = text("", 16, C.MUTED).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        info.addView(mediaSource); info.addView(mediaTitle); info.addView(mediaArtist)
        info.setOnClickListener { if (media?.permitted == false) Launch.notificationAccess(this) else Launch.music(this, media?.currentPackage) }
        row.addView(info, lp(0, WRAP, 1f))
        val ctrls = hbox(8)
        ctrls.addView(pressable(icon(R.drawable.ic_prev, 26), Color.TRANSPARENT, 26) { media?.prev() }.apply { contentDescription = "Bài trước" }, lp(dp(52), dp(52)))
        mediaPlay = icon(R.drawable.ic_play, 24, C.BG)
        ctrls.addView(pressable(mediaPlay, C.TEXT, 30) { media?.playPause() }.apply { contentDescription = "Phát hoặc tạm dừng" }, lp(dp(60), dp(60)))
        ctrls.addView(pressable(icon(R.drawable.ic_next, 26), Color.TRANSPARENT, 26) { media?.next() }.apply { contentDescription = "Bài sau" }, lp(dp(52), dp(52)))
        card.addView(row, lp(MATCH, WRAP))
        card.addView(ctrls.apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        mediaBarTrack = FrameLayout(this).apply { background = round(C.TRACK, 3) }
        mediaBar = View(this).apply { background = round(C.TEXT, 3); pivotX = 0f; scaleX = 0f }
        mediaBarTrack.addView(mediaBar, flp(MATCH, MATCH, Gravity.START))
        card.addView(mediaBarTrack, lp(MATCH, dp(6)))
        return card
    }

    private fun mapCard(): View {
        mapPanel = FrameLayout(this).apply {
            background = round(C.WELL, 28); clipToOutline = true
            isClickable = true
            setOnClickListener { openMap() }
            contentDescription = "Mở ứng dụng bản đồ"
        }
        mapPanel.addView(ImageView(this).apply { setImageResource(R.drawable.map_bg); scaleType = ImageView.ScaleType.CENTER_CROP }, flp(MATCH, MATCH, Gravity.CENTER))
        mapChip = text(Prefs.mapLabel(prefs.mapApp), 17, weight = 600)
        val chip = hbox(10).apply {
            background = round(Color.argb(209, 11, 14, 19), 14); setPadding(dp(16), dp(10), dp(16), dp(10))
            addView(icon(R.drawable.ic_map, 22, accent)); addView(mapChip)
        }
        mapPanel.addView(chip, flp(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(dp(20), dp(20), 0, 0) })
        val open = hbox(12).apply {
            background = round(accent, 24); setPadding(dp(28), dp(18), dp(28), dp(18))
            addView(icon(R.drawable.ic_map, 28, C.BG)); addView(text("Mở ${Prefs.mapLabel(prefs.mapApp)}", 22, C.BG, 700))
        }
        mapPanel.addView(open, flp(WRAP, WRAP, Gravity.CENTER))
        mapPanel.addView(text("Chạm để mở bản đồ · đổi ứng dụng trong Cài đặt", 15, C.MUTED, gravity = Gravity.CENTER),
            flp(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(20), 0, dp(20), dp(20)) })
        return mapPanel
    }

    private fun openMap() {
        val loc = IntArray(2); mapPanel.getLocationOnScreen(loc)
        Launch.map(this, Rect(loc[0], loc[1], loc[0] + mapPanel.width, loc[1] + mapPanel.height))
    }

    private fun dock(): View {
        val d = LinearLayout(this).apply { setBackgroundColor(C.DOCK); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(28), 0, dp(28), 0) }
        d.addView(tempGroup("Ghế lái", 1).also { driverText = it.second }.first)
        d.addView(View(this), lp(0, 1, 1f))
        val fan = hbox(10)
        fan.addView(smallBtn(R.drawable.ic_minus, "Giảm tốc độ quạt") { stepFan(-1) }, lp(dp(56), dp(56)))
        fanText = text("—", 34, weight = 600, display = true)
        fan.addView(hbox(8, Gravity.CENTER).apply { addView(icon(R.drawable.ic_fan, 30)); addView(fanText) }, lp(dp(96), WRAP))
        fan.addView(smallBtn(R.drawable.ic_plus, "Tăng tốc độ quạt") { stepFan(+1) }, lp(dp(56), dp(56)))
        autoText = text("AUTO", 18, weight = 700)
        autoBtn = pressable(autoText, C.CARD, 16) { toggleAuto() }
        fan.addView(autoBtn, lp(dp(88), dp(56)))
        acText = text("A/C", 18, weight = 700)
        acBtn = pressable(acText, C.CARD, 16) { toggleAc() }
        fan.addView(acBtn, lp(dp(88), dp(56)))
        d.addView(fan)
        d.addView(View(this), lp(0, 1, 1f))
        val apps = hbox(14)
        apps.addView(dockBtn(R.drawable.ic_home, "Màn hình chính", true) { }, lp(dp(92), dp(92)))
        apps.addView(dockBtn(R.drawable.ic_map, "Bản đồ") { openMap() }, lp(dp(92), dp(92)))
        apps.addView(dockBtn(R.drawable.ic_music, "Âm nhạc") { Launch.music(this, media?.currentPackage) }, lp(dp(92), dp(92)))
        apps.addView(dockBtn(R.drawable.ic_phone, "Điện thoại") { Launch.phone(this) }, lp(dp(92), dp(92)))
        castIcon = icon(R.drawable.ic_cluster, 40)
        castBtn = pressable(castIcon!!, C.CARD, 24) { ClusterCast.toggle(this) }.apply {
            contentDescription = "Cast lên cluster hoặc trả đồng hồ BYD"
            setOnLongClickListener { startActivity(Intent(this@HomeActivity, SettingsActivity::class.java)); true }
        }
        apps.addView(castBtn, lp(dp(92), dp(92)))
        apps.addView(dockBtn(R.drawable.ic_apps, "Tất cả ứng dụng") { startActivity(Intent(this, AppsActivity::class.java)) }, lp(dp(92), dp(92)))
        apps.addView(dockBtn(R.drawable.ic_settings, "Cài đặt") { startActivity(Intent(this, SettingsActivity::class.java)) }, lp(dp(92), dp(92)))
        d.addView(apps)
        d.addView(View(this), lp(0, 1, 1f))
        d.addView(tempGroup("Ghế phụ", 2).also { passText = it.second }.first)
        return d
    }

    private fun smallBtn(res: Int, desc: String, f: () -> Unit) =
        pressable(icon(res, 28), C.CARD, 16, f).apply { contentDescription = desc }

    private fun dockBtn(res: Int, desc: String, active: Boolean = false, f: () -> Unit) =
        pressable(icon(res, 40, if (active) C.BG else C.TEXT), if (active) accent else C.CARD, 24, f).apply { contentDescription = desc }

    private fun tempGroup(label: String, zone: Int): Pair<View, TextView> {
        val g = hbox(8)
        g.addView(smallBtn(R.drawable.ic_minus, "Giảm nhiệt độ $label") { stepTemp(zone, -1) }, lp(dp(56), dp(56)))
        val v = vbox(0, Gravity.CENTER_HORIZONTAL)
        val t = text("—", 38, weight = 600, display = true, gravity = Gravity.CENTER)
        v.addView(t); v.addView(text(label, 15, C.MUTED, gravity = Gravity.CENTER))
        g.addView(v, lp(dp(112), WRAP))
        g.addView(smallBtn(R.drawable.ic_plus, "Tăng nhiệt độ $label") { stepTemp(zone, +1) }, lp(dp(56), dp(56)))
        return g to t
    }

    // ───────────────────────────── actions ─────────────────────────────

    private fun write(optimistic: (CarState) -> CarState, cmd: VehicleCommand) = link.command(cmd, optimistic)

    private fun cmd(type: Int, i: Int = 0, f: Float = Float.NaN) = VehicleCommand(type).apply { intArg = i; floatArg = f }

    private fun stepTemp(zone: Int, d: Int) {
        val s = state ?: return
        val cur = (if (zone == 1) s.driverTemp else s.passTemp) ?: 24
        val t = (cur + d).coerceIn(17, 33)
        write({ if (zone == 1) it.copy(driverTemp = t) else it.copy(passTemp = t) }, cmd(VehicleCommand.CLIMATE_SET_TEMP, zone, t.toFloat()))
    }

    private fun stepFan(d: Int) {
        val s = state ?: return
        val l = ((s.fan ?: 3) + d).coerceIn(1, 7)
        write({ it.copy(fan = l, auto = false) }, cmd(VehicleCommand.CLIMATE_SET_FAN, l))
    }

    private fun toggleAuto() { val on = state?.auto != true; write({ it.copy(auto = on) }, cmd(VehicleCommand.CLIMATE_SET_AUTO, if (on) 1 else 0)) }
    private fun toggleAc() { val on = state?.acOn != true; write({ it.copy(acOn = on) }, cmd(if (on) VehicleCommand.CLIMATE_ON else VehicleCommand.CLIMATE_OFF)) }
    private fun togglePurifier() { val on = state?.purifierOn != true; write({ it.copy(purifierOn = on) }, cmd(VehicleCommand.CLIMATE_SET_PURIFY, if (on) 1 else 0)) }

    // ───────────────────────────── render ─────────────────────────────

    private fun renderStatus() {
        dateText.text = SimpleDateFormat("EEEE, d 'tháng' M", Locale("vi", "VN")).format(Date())
            .replaceFirstChar { it.uppercase() }
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val cell = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        netText.text = if (cell) "4G" else if (wifi) "" else "—"
        netText.visibility = if (netText.text.isEmpty()) View.GONE else View.VISIBLE
        wifiIcon.imageTintList = ColorStateList.valueOf(if (wifi) C.TEXT else C.FAINT)
        val bt = runCatching { BluetoothAdapter.getDefaultAdapter()?.isEnabled == true }.getOrDefault(false)
        btIcon.imageTintList = ColorStateList.valueOf(if (bt) C.TEXT else C.FAINT)
    }

    private fun pctText(v: Int?): CharSequence {
        if (v == null) return "—"
        val sb = SpannableStringBuilder("$v%")
        sb.setSpan(AbsoluteSizeSpan(dp(22)), sb.length - 1, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    private fun render() {
        val s = state ?: return
        outsideText.text = s.outsideC?.let { "$it°C ngoài trời" } ?: "— ngoài trời"
        val pur = s.purifierOn == true
        val pm = s.pm25In
        val level = when { pm == null -> "—"; pm <= 12 -> "Tốt"; pm <= 35 -> "Trung bình"; pm <= 55 -> "Kém"; else -> "Xấu" }
        aqText.text = "Chất lượng không khí · $level · ${pm ?: "—"}"
        aqChip.background = round(if (pur) accent else C.CARD, 24)
        val fg = if (pur) C.BG else C.TEXT
        aqText.setTextColor(fg); aqIcon.imageTintList = ColorStateList.valueOf(fg)

        val total = listOfNotNull(s.evKm, s.fuelKm).takeIf { it.isNotEmpty() }?.sum()
        totalText.text = SpannableStringBuilder("Tổng ").append(
            (total?.let { "$it km" } ?: "—"), ForegroundColorSpan(C.TEXT), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        gearText.text = "Số ${s.gear ?: "—"}"
        doorChip.visibility = if (s.doorsOpen) View.VISIBLE else View.GONE
        trunkChip.visibility = if (s.trunkOpen) View.VISIBLE else View.GONE

        evKm.text = s.evKm?.let { "$it km" } ?: "—"; evPct.text = pctText(s.evPct); evBar.scaleX = (s.evPct ?: 0) / 100f
        chargeChip?.text = if (s.chargeKw != null && s.chargeKw > 0f) "⚡ %.1f kW".format(s.chargeKw) else "⚡ Sạc"
        fuelKm.text = s.fuelKm?.let { "$it km" } ?: "—"; fuelPct.text = pctText(s.fuelPct); fuelBar.scaleX = (s.fuelPct ?: 0) / 100f

        val unit = prefs.tyreUnit
        for (i in 0..3) {
            val k = s.tyreKpa[i]
            tyreValue[i]?.text = k?.let {
                when (unit) { "bar" -> String.format(Locale.US, "%.1f", it / 100f); "psi" -> Math.round(it * 0.145038f).toString(); else -> it.toString() }
            } ?: "—"
            tyreTemp[i]?.text = s.tyreTempC[i]?.let { "$it°C" } ?: "—"
        }
        doorsTile.text = if (s.doorsOpen || s.trunkOpen) "Đang mở" else "Đã đóng"
        doorsTile.setTextColor(if (s.doorsOpen || s.trunkOpen) C.AMBER else C.TEXT)
        consTile.text = s.consumption?.let { String.format(Locale.US, "%.1f kWh", it) } ?: "—"
        odoTile.text = s.odoKm?.let { String.format(Locale("vi", "VN"), "%,d km", it) } ?: "—"

        driverText.text = s.driverTemp?.let { "$it°" } ?: "—"
        passText.text = s.passTemp?.let { "$it°" } ?: "—"
        fanText.text = if (s.auto == true) "A" else s.fan?.toString() ?: "—"
        val autoOn = s.auto == true; val acOn = s.acOn == true
        autoBtn.background = round(if (autoOn) accent else C.CARD, 16); autoText.setTextColor(if (autoOn) C.BG else C.TEXT)
        acBtn.background = round(if (acOn) accent else C.CARD, 16); acText.setTextColor(if (acOn) C.BG else C.TEXT)
        pushCar()
    }

    private fun renderCast() {
        val on = ClusterCast.isActive(this)
        castBtn?.background = round(if (on) accent else C.CARD, 24)
        castIcon?.imageTintList = ColorStateList.valueOf(if (on) C.BG else C.TEXT)
    }

    private fun renderMedia(np: NowPlaying?, permitted: Boolean) {
        if (np == null) {
            mediaSource.text = if (permitted) "ÂM NHẠC" else "CẦN QUYỀN"
            mediaTitle.text = if (permitted) "Không có bài đang phát" else "Bấm để cho phép đọc bài đang phát"
            mediaArtist.text = if (permitted) "" else "Cài đặt › Quyền truy cập thông báo"
            mediaArt.setImageResource(R.drawable.ic_music); mediaArt.imageTintList = ColorStateList.valueOf(C.FAINT)
            mediaArt.scaleType = ImageView.ScaleType.CENTER_INSIDE; mediaArt.setPadding(dp(20), dp(20), dp(20), dp(20))
            mediaPlay.setImageResource(R.drawable.ic_play); mediaBar.scaleX = 0f
            return
        }
        mediaSource.text = np.source
        mediaTitle.text = np.title
        mediaArtist.text = np.artist
        if (np.art != null) {
            mediaArt.setImageBitmap(np.art); mediaArt.imageTintList = null
            mediaArt.scaleType = ImageView.ScaleType.CENTER_CROP; mediaArt.setPadding(0, 0, 0, 0)
        } else {
            mediaArt.setImageResource(R.drawable.ic_music); mediaArt.imageTintList = ColorStateList.valueOf(C.FAINT)
            mediaArt.scaleType = ImageView.ScaleType.CENTER_INSIDE; mediaArt.setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        mediaPlay.setImageResource(if (np.playing) R.drawable.ic_pause else R.drawable.ic_play)
        mediaBar.scaleX = np.progress
    }
    // ───────────────────────────── glass widgets (module 4) ─────────────────────────────

    private fun initGlass() {
        glass?.release()
        val host = GlassHost(this, board, night = GlassNightSource.fixed(true))
        glass = host
        gBattery = host.create("battery", GlassSpan(4, 1)); gCharging = host.create("charging", GlassSpan(4, 1))
        gTrip = host.create("trip"); gTyres = host.create("tyres", GlassSpan(3, 2))
        showingCharging = null
    }

    private fun swapEnergy(charging: Boolean) {
        if (showingCharging == charging) return
        showingCharging = charging
        // Battery and fuel side by side (own view); the glass charging strip while charging.
        chargeChip?.visibility = if (charging) View.VISIBLE else View.GONE
        val v = energyView ?: return
        val slot = energySlot ?: return
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        slot.removeAllViews(); slot.addView(v, flp(MATCH, MATCH, Gravity.CENTER))
    }

    private fun feedGlass(s: VehicleSnapshot, x: JSONObject) {
        val soc = if (s.socPct.isNaN()) null else s.socPct.toInt()
        val charging = s.chargeState == VehicleSnapshot.CHARGE_CHARGING
        board.battery = soc?.let {
            GlassBatteryView.State(it, s.elecRangeKm.takeIf { k -> k != VehicleSnapshot.UNKNOWN }, true,
                if (s.fuelPct.isNaN()) null else s.fuelPct.toInt())
        }
        board.charging = GlassChargingView.State(
            active = charging, socPct = soc ?: 0,
            targetPct = s.chargeTargetPct.takeIf { it != VehicleSnapshot.UNKNOWN },
            etaMin = s.chargeEtaMin.takeIf { it != VehicleSnapshot.UNKNOWN },
            kw = if (s.chargeKw.isNaN()) 0f else s.chargeKw, kwEstimated = false,
            dc = when (s.chargeDc) { VehicleSnapshot.YES -> true; VehicleSnapshot.NO -> false; else -> null },
            socKnown = soc != null)
        val t = x.optJSONObject("trip")
        val last = x.optJSONArray("trips")?.let { if (it.length() > 0) it.optJSONObject(it.length() - 1) else null }
        val tj = t ?: last
        board.trip = tj?.let {
            fun d(k: String) = if (it.isNull(k)) null else it.optDouble(k)
            GlassTripView.State(
                km = (d("km") ?: 0.0).toFloat(), minutes = (d("min") ?: 0.0).toFloat(),
                whPerKm = d("whKm")?.toInt(), live = t != null,
                avgKmh = d("avgKmh")?.toFloat(), topKmh = d("maxKmh")?.toInt(), kwh = d("kwh")?.toFloat(),
                socStart = d("socStart")?.toInt(), socEnd = d("socEnd")?.toInt(), engine = null)
        }
        fun bar(i: Int) = s.tyreKpa[i].takeIf { it != VehicleSnapshot.UNKNOWN }?.let { it / 100f }
        val moving = !s.speedKmh.isNaN() && s.speedKmh > 1f
        board.power = GlassPowerView.State(
            phase = when { charging -> GlassPowerView.Phase.CHARGING; moving || s.ready == VehicleSnapshot.YES -> GlassPowerView.Phase.DRIVING; else -> GlassPowerView.Phase.PARKED },
            kw = if (s.packPowerKw.isNaN()) null else s.packPowerKw, drive = GlassPowerView.Drive.FWD, phev = true,
            soc = (soc ?: 0) / 100f, fl = bar(0), fr = bar(1), rl = bar(2), rr = bar(3),
            loBar = s.tyreLowKpa.takeIf { it != VehicleSnapshot.UNKNOWN }?.let { it / 100f } ?: 2.2f,
            hiBar = s.tyreHighKpa.takeIf { it != VehicleSnapshot.UNKNOWN }?.let { it / 100f } ?: 3.1f)
        fun ni(v: Int) = if (v == VehicleSnapshot.UNKNOWN) NONE else v
        board.setCard(CardKeys.BATTERY, CardBattery(
            socPct = soc ?: NONE, rangeKm = ni(s.rangeKm), phev = true,
            fuelPct = if (s.fuelPct.isNaN()) NONE else s.fuelPct.toInt(), fuelRangeKm = ni(s.fuelRangeKm),
            elecRangeKm = ni(s.elecRangeKm), charging = charging,
            plugged = charging))
        board.setCard(CardKeys.CHARGE, CardCharge(
            active = charging, plugged = charging,
            dc = when (s.chargeDc) { VehicleSnapshot.YES -> YES; VehicleSnapshot.NO -> NO; else -> NONE },
            socPct = soc ?: NONE, targetPct = ni(s.chargeTargetPct),
            kwDeci = if (s.chargeKw.isNaN()) NONE else (s.chargeKw * 10).toInt(), minutesLeft = ni(s.chargeEtaMin)))
        val unit = when (prefs.tyreUnit) { "bar" -> CardTyres.UNIT_BAR; "psi" -> CardTyres.UNIT_PSI; else -> CardTyres.UNIT_KPA }
        board.setCard(CardKeys.TYRES, CardTyres(
            IntArray(4) { ni(s.tyreKpa[it]) }, IntArray(4) { ni(s.tyreTempC[it]) },
            IntArray(4) { when (s.tyreState[it]) {
                VehicleSnapshot.TYRE_CRITICAL -> CardTyres.ALERT
                VehicleSnapshot.TYRE_LOW, VehicleSnapshot.TYRE_HIGH -> CardTyres.WARN
                else -> CardTyres.OK } }, unit))
        board.driving = moving
        board.stale = !s.live
        board.publish()
        if (moving || !s.speedKmh.isNaN()) board.sample(android.os.SystemClock.uptimeMillis(), if (s.speedKmh.isNaN()) 0f else s.speedKmh, if (s.packPowerKw.isNaN()) 0f else s.packPowerKw)
        swapEnergy(charging)
    }
}
