package com.sl6.launcher.core

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.Process
import android.os.RemoteCallbackList
import com.overdrive.rails.IRailsBroker
import com.overdrive.rails.IRailsBrokerListener

/**
 * The bound service RailsClient (OverDrive's launcher-contracts) looks for: it vends [Core.rails]. Core lives in
 * this process, so the rails never change and every listener gets generation 1.
 */
class RailsBrokerService : Service() {
    private val listeners = RemoteCallbackList<IRailsBrokerListener>()

    private val binder = object : IRailsBroker.Stub() {
        private fun allowed() = getCallingUid() == Process.myUid()
        override fun rails(): IBinder? = if (allowed()) Core.rails else null
        override fun listen(listener: IRailsBrokerListener?) {
            if (listener == null || !allowed()) return
            listeners.register(listener)
            runCatching { listener.onRails(Core.rails, 1L) }.onFailure { listeners.unregister(listener) }
        }
        override fun unlisten(listener: IRailsBrokerListener?) { if (listener != null) listeners.unregister(listener) }
    }

    override fun onCreate() { super.onCreate(); Core.start(this) }
    override fun onBind(intent: Intent?): IBinder = binder
}
