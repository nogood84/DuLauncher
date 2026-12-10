package com.sl6.launcher.ui

import com.sl6.launcher.cluster.ClusterCast
import com.sl6.launcher.core.CoreService

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** If a cast was still flagged when the car switched off, put BYD's gauges back after boot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        CoreService.start(ctx)
        if (Prefs(ctx).castActive) ClusterCast.recoverAfterBoot(ctx)
    }
}
