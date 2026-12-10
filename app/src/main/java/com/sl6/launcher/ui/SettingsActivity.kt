package com.sl6.launcher.ui

import com.sl6.launcher.BuildConfig
import com.sl6.launcher.R
import com.sl6.launcher.adb.Adb
import com.sl6.launcher.cluster.ClusterCast
import com.sl6.launcher.core.BydFeed
import com.sl6.launcher.core.Core

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class SettingsActivity : ScaledActivity() {
    companion object { private const val REQ_TOKEN_FILE = 41 }
    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        render()
    }

    override fun onResume() { super.onResume(); applySystemBars() }

    private fun changed() { prefs.bump(); render() }

    private fun render() {
        val root = vbox(24).apply { setPadding(dp(40), dp(28), dp(40), dp(28)) }
        root.addView(topBar(this, "Cài đặt launcher") { finish() }, lp(MATCH, dp(64)))
        list = vbox(16)
        val accent = prefs.accent

        section("Bản đồ")
        row("Ứng dụng bản đồ", choice(listOf(Prefs.MAP_GOOGLE to "Google Maps", Prefs.MAP_VIETMAP to "Vietmap Live"), prefs.mapApp, accent) { prefs.mapApp = it; changed() })
        val installed = Launch.installedMapPackage(this, prefs.mapApp)
        note(if (installed != null) "Đã cài: $installed" else "Chưa cài ${Prefs.mapLabel(prefs.mapApp)} trên máy này.")
        row("Mở bản đồ trong khung bên phải (thử nghiệm)", toggle(prefs.mapInPanel, accent) { prefs.mapInPanel = it; changed() })
        note("Chỉ có tác dụng nếu DiLink hỗ trợ cửa sổ tự do (freeform). Nếu không, bản đồ mở toàn màn hình.")

        section("Cast lên cluster")
        row("Nội dung trên cluster", choice(listOf(Prefs.CL_SCENE to "Toàn cảnh", Prefs.CL_LAYOUT to "Bố cục riêng", Prefs.CL_MAP to "Chỉ bản đồ", Prefs.CL_INFO to "Chỉ thông tin"), prefs.clusterMode, accent) { prefs.clusterMode = it; changed() })
        note("Bố cục riêng: dải trái hiện tốc độ, số, pin/xăng và hướng rẽ; bản đồ ở phần còn lại (cần bật freeform và khởi động lại xe một lần). Khi cast, đồng hồ gốc của BYD bị ẩn.")
        row("Kích thước màn hình cluster", choice(Prefs.CLUSTER_SIZES.map { it.first.toString() to it.second }, prefs.clusterSize.toString(), accent) { prefs.clusterSize = it.toInt(); changed() })
        note("Sealion 6 được đoán là 12,3\". Nếu hình bị méo, chọn 10,25\".")
        row("Trạng thái", button(if (prefs.castActive) "Trả đồng hồ" else "Cast") { ClusterCast.toggle(this); list.postDelayed({ render() }, 400) })
        note(if (Adb.portOpen()) "ADB không dây: đang bật (cổng 5555)." else "ADB không dây: CHƯA bật. Bật Wireless ADB trong cài đặt nhà phát triển của DiLink.")

        section("Xe")
        row("Đơn vị áp suất lốp", choice(listOf("kPa" to "kPa", "bar" to "bar", "psi" to "psi"), prefs.tyreUnit, accent) { prefs.tyreUnit = it; changed() })
        row("Biển số", plateInput())
        row("Màu xe (mô hình 3D)", swatches(Prefs.CAR_COLORS, prefs.carColor) { prefs.carColor = it; changed() })
        row("Hiện mô hình 3D", toggle(prefs.show3d, accent) { prefs.show3d = it; changed() })
        row("Chế độ mô phỏng (dữ liệu giả)", toggle(prefs.forceSim, accent) { prefs.forceSim = it; Core.reloadFeed(); changed() })
        note(if (BydFeed.available()) "Đã tìm thấy thư viện BYDAuto trên máy: đang đọc dữ liệu xe thật." else "Không thấy thư viện BYDAuto (không phải DiLink): launcher dùng dữ liệu mô phỏng.")

        section("Giao diện")
        row("Màu nhấn", swatches(Prefs.ACCENTS, prefs.accentHex) { prefs.accentHex = it; changed() })
        row("Ẩn thanh hệ thống", toggle(prefs.hideSystemBars, accent) { prefs.hideSystemBars = it; changed() })

        section("Hệ thống")
        row("Cho phép đọc bài đang phát", button("Mở") { Launch.notificationAccess(this) })
        row("Chọn launcher mặc định", button("Mở") { Launch.homeSettings(this) })
        row("Cài đặt Android", button("Mở") { Launch.systemSettings(this) })

        section("Cập nhật")
        row("Repo GitHub", textInput(prefs.updateRepo, false) { prefs.updateRepo = it })
        row("Token (không bắt buộc)", tokenInput())
        tokenStatus?.let { list.addView(it, lp(MATCH, WRAP)) }
        note("Dán token: bấm \"Dán\" (lấy từ clipboard) hoặc \"Tệp\" (chọn tệp .txt chứa token, ví dụ kéo tệp vào cửa sổ giả lập để nó vào thư mục Download).")
        note("Bản cập nhật lấy từ repo công khai ${Prefs.DEFAULT_UPDATE_REPO}, không cần token. Chỉ nhập token nếu đổi sang repo riêng tư.")
        val status = text(Updater.available?.let { "Có bản mới ${it.versionName}." } ?: "Đang dùng ${BuildConfig.VERSION_NAME}.", 18, C.TEXT)
        row("Kiểm tra cập nhật", button("Kiểm tra") {
            status.text = "Đang kiểm tra…"
            Updater.check(this) { r ->
                status.text = when (r) {
                    is Updater.Check.Newer -> "Có bản mới ${r.r.versionName}. Bấm \"Cài đặt\" để cập nhật."
                    is Updater.Check.Current -> "Đã là bản mới nhất (${BuildConfig.VERSION_NAME})."
                    is Updater.Check.Failed -> r.why
                }
            }
        })
        row("Cài bản mới", button("Cài đặt") {
            val r = Updater.available
            if (r == null) status.text = "Chưa có bản mới, bấm Kiểm tra trước."
            else Updater.downloadAndInstall(this, r) { status.text = it }
        })
        list.addView(status, lp(MATCH, WRAP))

        section("Giấy phép")
        note("Từ OverDrive (github.com/yash-srivastava/Overdrive-release), MIT License, Copyright (c) 2026 Yash Srivastava: stubs-bydauto, glasskit (widget kính, phông Barlow theo OFL) và launcher-contracts (AIDL, RailsClient/RailsServer; đã đổi tên gói core trong RailsContract). Tên hàm đọc dữ liệu tham khảo BydDataCollector. Toàn văn giấy phép nằm trong APK: assets/LICENSE-OverDrive-MIT.txt.")
        note("Mô hình 3D Seal U DM-i: Ddiaz Design, CC BY-NC-SA 4.0 (ghi công, phi thương mại, chia sẻ tương tự).")
        note("Cast cluster: trình tự lệnh tham khảo OverDrive (MIT) và DashCast, github.com/Kiroha/byd-dashcast (MIT, © 2026 Cedric Carre). Kết nối ADB: thư viện dadb (Apache-2.0).")
        note("Hiển thị 3D: model-viewer, Google LLC, BSD-3-Clause. Phông chữ Inter và Space Grotesk: SIL Open Font License 1.1.")
        note("DuLauncher ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · launcher cho BYD Sealion 6 · bản thử nghiệm cá nhân, không thương mại.")

        root.addView(ScrollView(this).apply { addView(list); isVerticalScrollBarEnabled = false }, lp(MATCH, 0, 1f))
        setContentView(root)
    }

    private fun section(t: String) = list.addView(text(t, 24, weight = 600, display = true), lp(MATCH, WRAP).apply { topMargin = dp(16) })
    private fun note(t: String) = list.addView(text(t, 16, C.MUTED), lp(MATCH, WRAP))

    private fun row(label: String, control: View) {
        val r = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = round(C.CARD, 20); setPadding(dp(24), dp(14), dp(24), dp(14))
        }
        r.addView(text(label, 20), lp(0, WRAP, 1f))
        r.addView(control)
        list.addView(r, lp(MATCH, dp(84)))
    }

    private fun choice(opts: List<Pair<String, String>>, cur: String, accent: Int, f: (String) -> Unit): View {
        val g = hbox(10)
        for ((k, l) in opts) {
            val on = k == cur
            g.addView(pressable(text(l, 18, if (on) C.BG else C.TEXT, 600), if (on) accent else C.TILE, 14) { f(k) }
                .apply { setPadding(dp(20), 0, dp(20), 0) }, lp(WRAP, dp(52)))
        }
        return g
    }

    private fun toggle(on: Boolean, accent: Int, f: (Boolean) -> Unit): View =
        pressable(text(if (on) "Bật" else "Tắt", 18, if (on) C.BG else C.TEXT, 600), if (on) accent else C.TILE, 14) { f(!on) }
            .apply { layoutParams = lp(dp(110), dp(52)) }

    private fun button(l: String, f: () -> Unit): View =
        pressable(text(l, 18, C.TEXT, 600), C.TILE, 14, f).apply { layoutParams = lp(dp(110), dp(52)) }

    private fun swatches(colors: List<String>, cur: String, f: (String) -> Unit): View {
        val g = hbox(12)
        for (hex in colors) {
            val c = Color.parseColor(hex)
            val v = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(c)
                    setStroke(dp(if (hex.equals(cur, true)) 4 else 2), if (hex.equals(cur, true)) C.TEXT else C.FAINT)
                }
                isClickable = true; setOnClickListener { f(hex) }; contentDescription = hex
            }
            g.addView(v, lp(dp(48), dp(48)))
        }
        return g
    }

    private fun textInput(value: String, secret: Boolean, f: (String) -> Unit): View = EditText(this).apply {
        setText(value); setTextColor(C.TEXT); setTextSize(TypedValue.COMPLEX_UNIT_PX, dpf(18))
        background = round(C.TILE, 14); setPadding(dp(16), 0, dp(16), 0); isSingleLine = true
        if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        layoutParams = lp(dp(560), dp(52))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { f(s.toString()) }
        })
    }

    private var tokenField: EditText? = null
    private var tokenStatus: TextView? = null

    private fun setToken(raw: String?, from: String) {
        val t = raw?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }.orEmpty()
        if (t.isEmpty()) { tokenStatus?.text = "$from: không có nội dung."; return }
        tokenField?.setText(t)
        prefs.updateToken = t
        tokenStatus?.text = "Đã lưu token ($from, ${t.length} ký tự)."
    }

    private fun tokenInput(): View {
        val g = hbox(10)
        val f = textInput(prefs.updateToken, true) {
            prefs.updateToken = it.trim()
            tokenStatus?.text = if (it.isBlank()) "Chưa có token (không bắt buộc)." else "Đã có token (${it.trim().length} ký tự)."
        } as EditText
        f.layoutParams = lp(dp(330), dp(52))
        f.isLongClickable = true
        tokenField = f
        g.addView(f)
        g.addView(button("Dán") {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = cm.primaryClip
            val txt = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
            if (txt.isNullOrBlank()) tokenStatus?.text = "Clipboard của máy đang trống. Trên giả lập, thử bấm Tệp."
            else setToken(txt, "clipboard")
        })
        g.addView(button("Tệp") {
            val i = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("text/*")
            try { startActivityForResult(i, REQ_TOKEN_FILE) }
            catch (e: Exception) { tokenStatus?.text = "Không mở được trình chọn tệp." }
        })
        tokenStatus = text(if (prefs.updateToken.isBlank()) "Chưa có token." else "Đã có token (${prefs.updateToken.length} ký tự).", 16, C.MUTED)
        return g
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_TOKEN_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val txt = try { contentResolver.openInputStream(uri)?.use { it.readBytes().take(4096).toByteArray().toString(Charsets.UTF_8) } } catch (e: Exception) { null }
        setToken(txt, "tệp")
    }

    private fun plateInput(): View = EditText(this).apply {
        setText(prefs.plate); setTextColor(C.TEXT); setTextSize(TypedValue.COMPLEX_UNIT_PX, dpf(20))
        background = round(C.TILE, 14); setPadding(dp(16), 0, dp(16), 0); isSingleLine = true
        layoutParams = lp(dp(260), dp(52))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { prefs.plate = s.toString(); prefs.bump() }
        })
    }
}
