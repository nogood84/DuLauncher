package com.sl6.launcher.ui

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

object Launch {
    fun installedMapPackage(ctx: Context, key: String): String? =
        Prefs.MAP_PACKAGES[key].orEmpty().firstOrNull { ctx.packageManager.getLaunchIntentForPackage(it) != null }

    /** Opens the chosen map app; with [bounds] it asks for a window over the map panel (needs freeform support). */
    fun map(ctx: Context, bounds: Rect?) {
        val prefs = Prefs(ctx)
        val pkg = installedMapPackage(ctx, prefs.mapApp)
        if (pkg == null) {
            Toast.makeText(ctx, "Chưa cài ${Prefs.mapLabel(prefs.mapApp)}", Toast.LENGTH_LONG).show()
            val id = Prefs.MAP_PACKAGES[prefs.mapApp]!!.first()
            start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")))
            return
        }
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opts = ActivityOptions.makeBasic()
        if (bounds != null && prefs.mapInPanel) opts.setLaunchBounds(bounds)
        try { ctx.startActivity(i, opts.toBundle()) } catch (e: Exception) { start(ctx, i) }
    }

    fun music(ctx: Context, currentPkg: String?) {
        val i = currentPkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
            ?: Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        start(ctx, i)
    }

    fun phone(ctx: Context) = start(ctx, Intent(Intent.ACTION_DIAL))
    fun notificationAccess(ctx: Context) = start(ctx, Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
    fun homeSettings(ctx: Context) = start(ctx, Intent(Settings.ACTION_HOME_SETTINGS))
    fun systemSettings(ctx: Context) = start(ctx, Intent(Settings.ACTION_SETTINGS))
    fun appInfo(ctx: Context, pkg: String) =
        start(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))

    fun start(ctx: Context, i: Intent) {
        try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: ActivityNotFoundException) { Toast.makeText(ctx, "Không mở được trên xe này", Toast.LENGTH_SHORT).show() }
        catch (e: SecurityException) { Toast.makeText(ctx, "Không có quyền mở", Toast.LENGTH_SHORT).show() }
    }
}
