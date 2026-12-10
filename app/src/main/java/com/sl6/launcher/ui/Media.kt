package com.sl6.launcher.ui

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

/**
 * Notification access unlocks media sessions; it also lets the cluster show the next turn
 * from the navigation app's ongoing notification (title = distance, text = instruction).
 */
class MediaListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification) {
        if (sbn.packageName !in NavState.NAV_PACKAGES) return
        val n = sbn.notification
        if (n.flags and android.app.Notification.FLAG_ONGOING_EVENT == 0) return
        val ex = n.extras
        val title = ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = ex.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
        val icon = runCatching { n.getLargeIcon()?.loadDrawable(this) }.getOrNull()
        NavState.update(NavState.Guidance(sbn.packageName, title, text, icon))
    }

    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification) {
        if (sbn.packageName == NavState.current?.pkg) NavState.update(null)
    }
}

object NavState {
    val NAV_PACKAGES = setOf("com.google.android.apps.maps", "vn.vietmap.live", "vn.vietmap.live.v2", "com.waze")
    data class Guidance(val pkg: String, val title: String, val text: String, val icon: android.graphics.drawable.Drawable?)
    @Volatile var current: Guidance? = null; private set
    private val listeners = mutableSetOf<(Guidance?) -> Unit>()
    fun update(g: Guidance?) {
        current = g
        Handler(Looper.getMainLooper()).post { listeners.toList().forEach { it(g) } }
    }
    fun listen(f: (Guidance?) -> Unit) { listeners += f }
    fun unlisten(f: (Guidance?) -> Unit) { listeners -= f }
}

data class NowPlaying(
    val source: String, val title: String, val artist: String, val art: Bitmap?,
    val playing: Boolean, val progress: Float, val pkg: String?,
)

class MediaHub(private val ctx: Context, private val onChange: (NowPlaying?, Boolean) -> Unit) {
    private val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val listenerName = ComponentName(ctx, MediaListenerService::class.java)
    private var controller: MediaController? = null
    private val main = Handler(Looper.getMainLooper())
    var permitted = false; private set

    private val cb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = push()
        override fun onMetadataChanged(metadata: MediaMetadata?) = push()
        override fun onSessionDestroyed() { refresh() }
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }
    private val ticker = object : Runnable {
        override fun run() { push(); main.postDelayed(this, 1000) }
    }

    fun start() {
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, listenerName, main)
            permitted = true
            refresh()
        } catch (e: SecurityException) {
            permitted = false
            onChange(null, false)
        }
        main.post(ticker)
    }

    fun stop() {
        main.removeCallbacks(ticker)
        runCatching { msm.removeOnActiveSessionsChangedListener(sessionsListener) }
        controller?.unregisterCallback(cb)
    }

    private fun refresh() = pick(runCatching { msm.getActiveSessions(listenerName) }.getOrNull())

    private fun pick(list: List<MediaController>?) {
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(cb)
            controller = next
            next?.registerCallback(cb, main)
        }
        push()
    }

    private fun push() {
        val c = controller
        if (c == null) { onChange(null, permitted); return }
        val md = c.metadata
        val st = c.playbackState
        val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        var pos = st?.position ?: 0L
        if (st?.state == PlaybackState.STATE_PLAYING && st.lastPositionUpdateTime > 0)
            pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        val label = runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrDefault(c.packageName)
        onChange(
            NowPlaying(
                source = label.uppercase(),
                title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Không có bài đang phát",
                artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
                art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART),
                playing = st?.state == PlaybackState.STATE_PLAYING,
                progress = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
                pkg = c.packageName,
            ), permitted,
        )
    }

    fun prev() { controller?.transportControls?.skipToPrevious() ?: key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
    fun next() { controller?.transportControls?.skipToNext() ?: key(KeyEvent.KEYCODE_MEDIA_NEXT) }
    fun playPause() {
        val c = controller
        if (c == null) { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); return }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }
    val currentPackage: String? get() = controller?.packageName

    private fun key(code: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
