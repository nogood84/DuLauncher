package com.sl6.launcher.adb

import android.content.Context
import android.util.Log
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Shell access (uid 2000) through the head unit's own ADB over TCP on localhost:5555, the same
 * route OverDrive and DashCast use (dadb, Apache-2.0). The first connection makes DiLink show
 * "Allow USB debugging?" for this launcher's key; the user must accept with "Always allow".
 */
object Adb {
    private const val TAG = "SL6Adb"
    private const val PORT = 5555
    private var conn: Dadb? = null

    class Result(val ok: Boolean, val out: String)

    fun portOpen(): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", PORT), 800); true }
    } catch (t: Throwable) { false }

    private fun keyPair(ctx: Context): AdbKeyPair {
        val priv = File(ctx.filesDir, "adbkey"); val pub = File(ctx.filesDir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    @Synchronized
    fun shell(ctx: Context, cmd: String): Result {
        for (attempt in 0..1) {
            try {
                val d = conn ?: Dadb.create("127.0.0.1", PORT, keyPair(ctx), 3000, 30_000).also { conn = it }
                val r = d.shell(cmd)
                Log.i(TAG, "$ $cmd -> ${r.exitCode} ${r.allOutput.take(300)}")
                return Result(r.exitCode == 0, r.allOutput)
            } catch (t: Throwable) {
                Log.w(TAG, "shell failed ($attempt): $t")
                runCatching { conn?.close() }; conn = null
                if (attempt == 1) return Result(false, t.message ?: t.toString())
            }
        }
        return Result(false, "")
    }

    /** Installs [apk] over this app as uid 2000 (pm install -r), without the system installer dialog. */
    @Synchronized
    fun install(ctx: Context, apk: File): Result = try {
        val d = conn ?: Dadb.create("127.0.0.1", PORT, keyPair(ctx), 3000, 120_000).also { conn = it }
        d.install(apk, "-r")
        Result(true, "installed")
    } catch (t: Throwable) {
        Log.w(TAG, "install failed: $t"); runCatching { conn?.close() }; conn = null
        Result(false, t.message ?: t.toString())
    }
}
