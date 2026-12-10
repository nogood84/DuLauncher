package com.sl6.launcher.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.FileProvider
import com.sl6.launcher.BuildConfig
import com.sl6.launcher.adb.Adb
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Updates from the GitHub Releases that CI publishes (.github/workflows/release.yml). The release APK is named
 * DuLauncher-<versionName>-<versionCode>.apk; a release is newer when its versionCode is higher.
 * The repository is private, so the app needs a read-only token (Settings › Cập nhật). Installs through local
 * ADB (pm install -r, no dialog) when the car's wireless ADB is on, otherwise through the system installer.
 */
object Updater {
    private const val TAG = "SL6Update"
    private val main = Handler(Looper.getMainLooper())

    data class Release(val tag: String, val versionCode: Int, val versionName: String, val notes: String, val assetUrl: String, val size: Long)

    sealed class Check {
        data class Newer(val r: Release) : Check()
        object Current : Check()
        data class Failed(val why: String) : Check()
    }

    @Volatile var available: Release? = null; private set
    private val nameRx = Regex("""(?:DuLauncher|Sealion6Launcher)-(.+)-(\d+)\.apk""")

    private fun open(url: String, token: String?, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false; connectTimeout = 15_000; readTimeout = 60_000
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "sl6-launcher")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer ${token.trim()}")
        }

    fun check(ctx: Context, done: (Check) -> Unit) {
        val prefs = Prefs(ctx)
        thread(name = "update-check") {
            val r: Check = try {
                val c = open("https://api.github.com/repos/${prefs.updateRepo}/releases/latest", prefs.updateToken, "application/vnd.github+json")
                when (val code = c.responseCode) {
                    200 -> {
                        val j = JSONObject(c.inputStream.bufferedReader().readText())
                        val assets = j.optJSONArray("assets")
                        var rel: Release? = null
                        for (i in 0 until (assets?.length() ?: 0)) {
                            val a = assets!!.getJSONObject(i)
                            val m = nameRx.matchEntire(a.optString("name")) ?: continue
                            rel = Release(j.optString("tag_name"), m.groupValues[2].toInt(), m.groupValues[1],
                                j.optString("body"), a.optString("url"), a.optLong("size"))
                        }
                        prefs.lastUpdateCheck = System.currentTimeMillis()
                        when {
                            rel == null -> Check.Failed("Bản phát hành mới nhất không có file APK")
                            rel.versionCode > BuildConfig.VERSION_CODE -> Check.Newer(rel)
                            else -> Check.Current
                        }
                    }
                    401, 403 -> Check.Failed("Token không hợp lệ hoặc thiếu quyền đọc (mã $code)")
                    404 -> Check.Failed(if (prefs.updateToken.isBlank()) "Repo riêng tư: cần nhập token đọc" else "Không thấy repo hoặc chưa có bản phát hành")
                    else -> Check.Failed("GitHub trả lỗi $code")
                }
            } catch (t: Throwable) { Check.Failed("Không kết nối được: ${t.message}") }
            available = (r as? Check.Newer)?.r
            Log.i(TAG, "check -> $r")
            main.post { done(r) }
        }
    }

    /** Checks at most every 6 hours; [onNewer] runs on the main thread. */
    fun maybeAutoCheck(ctx: Context, onNewer: (Release) -> Unit) {
        val p = Prefs(ctx)
        if (p.updateToken.isBlank() && p.updateRepo == Prefs.DEFAULT_UPDATE_REPO) return
        if (System.currentTimeMillis() - p.lastUpdateCheck < 6 * 3_600_000L) { available?.let(onNewer); return }
        check(ctx) { if (it is Check.Newer) onNewer(it.r) }
    }

    fun downloadAndInstall(ctx: Context, r: Release, status: (String) -> Unit) {
        val app = ctx.applicationContext
        val token = Prefs(app).updateToken
        thread(name = "update-download") {
            try {
                main.post { status("Đang tải ${r.versionName}…") }
                val dir = File(app.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val out = File(dir, "DuLauncher-${r.versionName}.apk")
                // The asset API answers with a redirect to signed storage, which must be fetched without the token.
                var c = open(r.assetUrl, token, "application/octet-stream")
                var hops = 0
                while (c.responseCode in 300..399 && hops++ < 5) {
                    val next = c.getHeaderField("Location"); c.disconnect()
                    c = open(next, null, "application/octet-stream")
                }
                if (c.responseCode != 200) throw IllegalStateException("tải lỗi ${c.responseCode}")
                c.inputStream.use { inp -> out.outputStream().use { inp.copyTo(it) } }
                if (r.size > 0 && out.length() != r.size) throw IllegalStateException("file tải về không đủ")
                if (Adb.portOpen()) {
                    main.post { status("Đang cài qua ADB…") }
                    val res = Adb.install(app, out)
                    if (res.ok) { main.post { status("Đã cài ${r.versionName}") }; return@thread }
                    Log.w(TAG, "adb install failed, falling back: ${res.out}")
                }
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", out)
                val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                main.post { status("Mở trình cài đặt…"); Launch.start(app, i) }
            } catch (t: Throwable) {
                Log.w(TAG, "update failed", t)
                main.post { status("Cập nhật lỗi: ${t.message}") }
            }
        }
    }
}
