package com.sl6.launcher.cluster

import com.sl6.launcher.adb.Adb
import com.sl6.launcher.ui.*

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log

/**
 * Cast to the instrument cluster on DiLink 3, the sequence documented by OverDrive
 * (ClusterProjectionController / ClusterCast, MIT) and DashCast (MIT):
 *   open : AutoContainer sendInfo(1000, size) → 16 (fullscreen projection on) → 35 (Di4 mode,
 *          creates the "fission" VirtualDisplay) → am start --display <fission id>
 *   close: sendInfo 18 (close) → 0 (gauges back) → size profile again.
 * Every command runs as uid 2000 through [Adb]. While cast, BYD's own gauges are hidden, so
 * the launcher draws speed/gear/energy itself in [ClusterActivity].
 */
object ClusterCast {
    private const val TAG = "SL6Cluster"
    private val thread = HandlerThread("cluster").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    @Volatile var busy = false; private set
    @Volatile var displayId = -1; private set
    var listener: ((String) -> Unit)? = null

    /** Emulator / bench test: a secondary display stands in for the cluster (no AutoContainer). */
    @Volatile var mockActive = false; private set

    fun isActive(ctx: Context) = Prefs(ctx).castActive || mockActive

    private fun status(s: String) { Log.i(TAG, s); main.post { listener?.invoke(s) } }

    private fun sendInfo(ctx: Context, op: Int) =
        Adb.shell(ctx, "service call AutoContainer 2 i32 1000 i32 $op s16 ''")

    fun toggle(ctx: Context) { if (mockActive) stopMock(ctx) else if (isActive(ctx)) stop(ctx) else start(ctx) }

    /** First non-default display wider than tall, e.g. an AVD second display or overlay display. */
    fun mockDisplay(ctx: Context): android.view.Display? {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        return dm.displays.firstOrNull { d ->
            if (d.displayId == android.view.Display.DEFAULT_DISPLAY) return@firstOrNull false
            val m = android.util.DisplayMetrics(); @Suppress("DEPRECATION") d.getRealMetrics(m)
            m.widthPixels > m.heightPixels
        }
    }

    private fun startMock(ctx: Context, d: android.view.Display) {
        val prefs = Prefs(ctx)
        val mode = prefs.clusterMode
        val mapPkg = Launch.installedMapPackage(ctx, prefs.mapApp)
        main.post {
            try {
                val opts = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(d.displayId).toBundle()
                val flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                if (mode == Prefs.CL_MAP && mapPkg != null) {
                    val i = ctx.packageManager.getLaunchIntentForPackage(mapPkg)
                    if (i != null) ctx.startActivity(i.addFlags(flags), opts)
                } else {
                    val i = android.content.Intent(ctx, ClusterActivity::class.java)
                        .putExtra("full", mode == Prefs.CL_INFO)
                        .putExtra("mode", mode)
                        .putExtra("mock", true)
                        .addFlags(flags)
                    ctx.startActivity(i, opts)
                }
                mockActive = true
                displayId = d.displayId
                status("Cluster giả lập (màn hình ${d.displayId}): ${Prefs.clusterModeLabel(mode)}")
            } catch (t: Throwable) {
                status("Không mở được cluster giả lập: ${t.message}")
            }
        }
    }

    fun stopMock(ctx: Context) {
        main.post {
            ClusterActivity.current?.finish()
            mockActive = false; displayId = -1
            status("Đã tắt cluster giả lập")
        }
    }

    fun start(ctx: Context) {
        if (busy) return
        busy = true
        val app = ctx.applicationContext
        worker.post {
            try { doStart(app) } catch (t: Throwable) { status("Lỗi: ${t.message}") } finally { busy = false }
        }
    }

    fun stop(ctx: Context, quiet: Boolean = false) {
        if (busy && !quiet) return
        busy = true
        val app = ctx.applicationContext
        worker.post {
            try { doStop(app, quiet) } catch (t: Throwable) { status("Lỗi: ${t.message}") } finally { busy = false }
        }
    }

    private fun doStart(ctx: Context) {
        val prefs = Prefs(ctx)
        val mock = mockDisplay(ctx)
        if (mock != null && (!Adb.portOpen() || !Adb.shell(ctx, "service check AutoContainer").out.contains("found"))) {
            startMock(ctx, mock); return
        }
        if (!Adb.portOpen()) { status("Chưa bật ADB không dây (cổng 5555) trên xe"); return }
        status("Đang kết nối ADB… chọn \"Luôn cho phép\" nếu xe hỏi")
        val probe = Adb.shell(ctx, "id")
        if (!probe.ok || !probe.out.contains("uid=2000")) { status("Không vào được ADB: ${probe.out.take(80)}"); return }
        if (!Adb.shell(ctx, "service check AutoContainer").out.contains("found")) {
            status("Không thấy dịch vụ AutoContainer: xe này không hỗ trợ cast"); return
        }

        status("Đang mở màn hình cluster…")
        prefs.castActive = true          // set first: boot recovery restores gauges if we die mid-way
        if (!sendInfo(ctx, prefs.clusterSize).ok) { status("Xe từ chối lệnh cluster"); doStop(ctx, true); return }
        Thread.sleep(1000)
        sendInfo(ctx, 16); Thread.sleep(3000)
        sendInfo(ctx, 35)

        var id = -1; var size = 1920 to 720
        for (i in 0 until 30) {
            Thread.sleep(250)
            val found = findFission(ctx)
            if (found != null) { id = found.first; size = found.second; break }
        }
        if (id < 0) { status("Cluster không tạo màn hình ảo. Đang trả đồng hồ…"); doStop(ctx, true); return }
        displayId = id
        Log.i(TAG, "fission display $id size $size")

        val mode = prefs.clusterMode
        val mapPkg = Launch.installedMapPackage(ctx, prefs.mapApp)
        val me = ctx.packageName
        if (mode != Prefs.CL_MAP || mapPkg == null) {
            val full = mode == Prefs.CL_INFO || mapPkg == null
            startOn(ctx, "$me/.cluster.ClusterActivity --ez full $full --es mode $mode", id)
        }
        if (mode != Prefs.CL_INFO && mapPkg != null) {
            val comp = ctx.packageManager.getLaunchIntentForPackage(mapPkg)?.component?.flattenToShortString()
            if (comp != null) {
                val split = mode == Prefs.CL_LAYOUT || mode == Prefs.CL_SCENE
                if (split) Thread.sleep(1200)
                startOn(ctx, comp, id)
                prefs.castPkg = mapPkg
                if (split) {
                    Thread.sleep(2000)
                    val (w, h) = size
                    val ok = if (mode == Prefs.CL_SCENE) {
                        val k = h / ClusterScene.H
                        val r = ClusterScene.MAP
                        // The nav card stays visible above the map: start the map below it.
                        placeFreeform(ctx, mapPkg, id, (r.left * k).toInt(), ((r.top + 110f) * k).toInt(), (r.right * k).toInt(), (r.bottom * k).toInt())
                    } else placeFreeform(ctx, mapPkg, id, (w * ClusterActivity.STRIP_FRACTION).toInt(), 0, w, h)
                    if (!ok) status("Không chia được bố cục (cần bật freeform, xem hướng dẫn). Bản đồ đang toàn màn hình.")
                    else status("Đang cast: bố cục riêng")
                    return
                }
            }
        }
        status("Đang cast: ${Prefs.clusterModeLabel(mode)}")
    }

    private fun startOn(ctx: Context, component: String, display: Int) {
        val r = Adb.shell(ctx, "am start --display $display --windowingMode 1 -f 0x10000000 -n $component")
        if (!r.ok || r.out.contains("Error")) Log.w(TAG, "am start failed: ${r.out}")
    }

    /** Freeform needs enable_freeform_support, which ActivityManager reads at boot only. */
    private fun placeFreeform(ctx: Context, pkg: String, display: Int, l: Int, t: Int, r: Int, b: Int): Boolean {
        val cur = Adb.shell(ctx, "settings get global enable_freeform_support").out.trim()
        if (cur != "1") {
            Adb.shell(ctx, "settings put global enable_freeform_support 1")
            Adb.shell(ctx, "settings put global force_resizable_activities 1")
            status("Đã bật freeform. Khởi động lại xe một lần để dùng bố cục riêng.")
            return false
        }
        val apk = Adb.shell(ctx, "pm path ${ctx.packageName}").out.lineSequence()
            .firstOrNull { it.startsWith("package:") }?.removePrefix("package:")?.trim() ?: return false
        val res = Adb.shell(ctx, "CLASSPATH=$apk app_process /system/bin com.sl6.launcher.shell.ShellMain freeform $pkg $display $l $t $r $b")
        return res.out.contains("OK")
    }

    private fun doStop(ctx: Context, quiet: Boolean) {
        val prefs = Prefs(ctx)
        if (!quiet) status("Đang trả đồng hồ BYD…")
        main.post { ClusterActivity.current?.finish() }
        val pkg = prefs.castPkg
        if (pkg.isNotEmpty()) {
            val apk = Adb.shell(ctx, "pm path ${ctx.packageName}").out.lineSequence()
                .firstOrNull { it.startsWith("package:") }?.removePrefix("package:")?.trim()
            if (apk != null) Adb.shell(ctx, "CLASSPATH=$apk app_process /system/bin com.sl6.launcher.shell.ShellMain fullscreen $pkg")
        }
        Thread.sleep(500)
        val closed = sendInfo(ctx, 18).ok
        Thread.sleep(1000)
        sendInfo(ctx, 0)
        Thread.sleep(1000)
        sendInfo(ctx, prefs.clusterSize)
        displayId = -1
        if (closed) { prefs.castActive = false; prefs.castPkg = "" }
        status(if (closed) "Đã trả đồng hồ BYD" else "Chưa trả được đồng hồ, thử lại nút Cluster")
    }

    /** Fission display id and size from `dumpsys display` (SurfaceFlinger assigns the id per open). */
    private fun findFission(ctx: Context): Pair<Int, Pair<Int, Int>>? {
        val out = Adb.shell(ctx, "dumpsys display").out
        for (line in out.lineSequence()) {
            if (!line.contains("fission", ignoreCase = true)) continue
            val id = Regex("(?i)displayid[ =]*(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (id <= 0) continue
            val m = Regex("real (\\d+) x (\\d+)").find(line) ?: Regex("(\\d{3,4}) x (\\d{3,4})").find(line)
            val size = m?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() } ?: (1920 to 720)
            return id to size
        }
        return null
    }

    /** After a reboot with a cast still flagged, gauges may be blank: restore them. */
    fun recoverAfterBoot(ctx: Context) {
        val app = ctx.applicationContext
        // ADB may come up a little after boot: try at 15 s, 45 s and 90 s.
        for (delay in listOf(15_000L, 45_000L, 90_000L)) worker.postDelayed({
            if (Prefs(app).castActive && !busy && Adb.portOpen()) stop(app, quiet = true)
        }, delay)
    }
}
