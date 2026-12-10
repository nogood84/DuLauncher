package com.sl6.launcher.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.sl6.launcher.R
import com.sl6.launcher.ui.HomeActivity

/** Keeps core (feed, trip and charging log) running while another app is in front. */
class CoreService : Service() {
    override fun onCreate() {
        super.onCreate()
        Core.start(this)
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "Dữ liệu xe", NotificationManager.IMPORTANCE_MIN))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
        val n = b.setSmallIcon(R.drawable.ic_launcher).setContentTitle("DuLauncher")
            .setContentText("Đang đọc dữ liệu xe, ghi hành trình và sạc").setContentIntent(pi).setOngoing(true).build()
        runCatching { startForeground(1, n) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CH = "core"
        fun start(ctx: Context) {
            val i = Intent(ctx, CoreService::class.java)
            runCatching { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
        }
    }
}
