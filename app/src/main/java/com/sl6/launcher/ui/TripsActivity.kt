package com.sl6.launcher.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Modules 9 and 10 on screen: the trip log and the charging log that core records. */
class TripsActivity : ScaledActivity() {
    private lateinit var link: CarLink
    private lateinit var tripsCol: LinearLayout
    private lateinit var chargesCol: LinearLayout
    private lateinit var summary: TextView
    private var shown = ""
    private val vi = Locale("vi", "VN")
    private val fmt = SimpleDateFormat("EEE dd/MM · HH:mm", vi)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val accent = Prefs(this).accent
        val root = vbox(20).apply { setPadding(dp(40), dp(28), dp(40), dp(28)) }
        root.addView(topBar(this, "Hành trình và sạc") { finish() }, lp(MATCH, WRAP))
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        summary = text("", 18, C.MUTED)
        top.addView(summary, lp(0, WRAP, 1f))
        top.addView(pressable(text("Xoá lịch sử", 17, C.TEXT, 600), C.CARD, 18) { confirmClear() }
            .apply { setPadding(dp(18), dp(10), dp(18), dp(10)) }, lp(WRAP, dp(48)))
        root.addView(top, lp(MATCH, WRAP))
        val cols = LinearLayout(this)
        tripsCol = vbox(12); chargesCol = vbox(12)
        cols.addView(column("Hành trình", accent, tripsCol), lp(0, MATCH, 1.25f))
        cols.addView(View(this), lp(dp(24), 1))
        cols.addView(column("Phiên sạc", C.AMBER, chargesCol), lp(0, MATCH, 1f))
        root.addView(cols, lp(MATCH, 0, 1f))
        root.addView(text("Số kWh là ước tính từ % pin thay đổi × 18,3 kWh dung lượng dùng được; hành trình kết thúc khi xe về P quá 20 giây.", 14, C.FAINT), lp(MATCH, WRAP))
        setContentView(root)
        link = CarLink(this) { _, _, x -> render(x) }
    }

    override fun onResume() { super.onResume(); applySystemBars(); link.start() }
    override fun onPause() { super.onPause(); link.stop() }
    override fun onDestroy() { link.release(); super.onDestroy() }

    private var clearArmed = 0L
    private fun confirmClear() {
        val now = System.currentTimeMillis()
        if (now - clearArmed < 4000) { link.clearHistory(); clearArmed = 0; android.widget.Toast.makeText(this, "Đã xoá lịch sử", android.widget.Toast.LENGTH_SHORT).show() }
        else { clearArmed = now; android.widget.Toast.makeText(this, "Bấm lần nữa để xoá toàn bộ lịch sử", android.widget.Toast.LENGTH_SHORT).show() }
    }

    private fun column(title: String, color: Int, body: LinearLayout): View {
        val c = vbox(14).apply { background = round(C.CARD, 28); setPadding(dp(24), dp(20), dp(24), dp(20)) }
        c.addView(text(title, 24, color, 600, display = true))
        c.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }, lp(MATCH, 0, 1f))
        return c
    }

    private fun d(o: JSONObject, k: String): Double? = if (!o.has(k) || o.isNull(k)) null else o.optDouble(k)
    private fun n1(v: Double?) = v?.let { String.format(vi, "%.1f", it) } ?: "—"

    private fun render(x: JSONObject) {
        val trips = x.optJSONArray("trips") ?: JSONArray()
        val charges = x.optJSONArray("charges") ?: JSONArray()
        val cur = x.optJSONObject("trip")
        val key = "${trips.length()}/${charges.length()}/${cur?.optDouble("km")}"
        if (key == shown) return
        shown = key
        var km = 0.0; var kwh = 0.0
        for (i in 0 until trips.length()) { val t = trips.getJSONObject(i); km += d(t, "km") ?: 0.0; kwh += d(t, "kwh") ?: 0.0 }
        var added = 0.0
        for (i in 0 until charges.length()) added += d(charges.getJSONObject(i), "kwh") ?: 0.0
        summary.text = "${trips.length()} hành trình · ${n1(km)} km · ${n1(kwh)} kWh đã dùng   |   ${charges.length()} lần sạc · ${n1(added)} kWh đã nạp" +
            if (x.optBoolean("simulated")) "   (dữ liệu mô phỏng)" else ""

        tripsCol.removeAllViews()
        if (cur != null) tripsCol.addView(tripRow(cur, live = true))
        for (i in trips.length() - 1 downTo 0) tripsCol.addView(tripRow(trips.getJSONObject(i), live = false))
        if (cur == null && trips.length() == 0) tripsCol.addView(text("Chưa có hành trình nào. Launcher tự ghi khi xe rời số P.", 17, C.MUTED))

        chargesCol.removeAllViews()
        for (i in charges.length() - 1 downTo 0) chargesCol.addView(chargeRow(charges.getJSONObject(i)))
        if (charges.length() == 0) chargesCol.addView(text("Chưa có phiên sạc nào. Launcher tự ghi khi xe báo đang sạc.", 17, C.MUTED))
    }

    private fun tile(title: String, line1: String, line2: String, tag: String? = null, tagColor: Int = C.TEXT): View {
        val t = vbox(4).apply { background = round(C.TILE, 16); setPadding(dp(18), dp(14), dp(18), dp(14)) }
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        r.addView(text(title, 16, C.MUTED), lp(0, WRAP, 1f))
        if (tag != null) r.addView(text(tag, 14, C.BG, 700).apply { background = round(tagColor, 8); setPadding(dp(8), dp(3), dp(8), dp(3)) })
        t.addView(r, lp(MATCH, WRAP))
        t.addView(text(line1, 24, weight = 600, display = true))
        t.addView(text(line2, 16, C.MUTED))
        return t
    }

    private fun tripRow(o: JSONObject, live: Boolean): View {
        val start = o.optLong("start")
        val title = fmt.format(Date(start)).replaceFirstChar { it.uppercase() }
        val line1 = "${n1(d(o, "km"))} km · ${d(o, "min")?.toInt() ?: "—"} phút"
        val soc = if (d(o, "socStart") != null && d(o, "socEnd") != null) " · pin ${d(o, "socStart")!!.toInt()}→${d(o, "socEnd")!!.toInt()}%" else ""
        val line2 = "TB ${n1(d(o, "avgKmh"))} km/h · tối đa ${d(o, "maxKmh")?.toInt() ?: "—"} km/h · ${n1(d(o, "kwh"))} kWh · ${d(o, "whKm")?.toInt() ?: "—"} Wh/km$soc"
        return tile(title, line1, line2, if (live) "ĐANG ĐI" else null, Prefs(this).accent).also { lpGap(it) }
    }

    private fun chargeRow(o: JSONObject): View {
        val title = fmt.format(Date(o.optLong("start"))).replaceFirstChar { it.uppercase() }
        val line1 = "${d(o, "socStart")?.toInt() ?: "—"}% → ${d(o, "socEnd")?.toInt() ?: "—"}% · +${n1(d(o, "kwh"))} kWh"
        val line2 = "${d(o, "min")?.toInt() ?: "—"} phút · tối đa ${n1(d(o, "maxKw"))} kW · TB ${n1(d(o, "avgKw"))} kW"
        return tile(title, line1, line2, if (o.optBoolean("dc")) "DC" else "AC", if (o.optBoolean("dc")) C.AMBER else C.MUTED).also { lpGap(it) }
    }

    private fun lpGap(v: View) { v.layoutParams = lp(MATCH, WRAP) }
}
