package com.sl6.launcher.core

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Process
import android.util.Log
import com.overdrive.rails.CommandResult
import com.overdrive.rails.RailsContract
import com.overdrive.rails.RailsServer
import com.overdrive.rails.VehicleCommand
import com.overdrive.rails.VehicleSnapshot
import com.sl6.launcher.data.CarLog
import com.sl6.launcher.ui.Prefs
import org.json.JSONObject

/**
 * The launcher's core: one feed thread polls the [VehicleFeed], keeps the latest [VehicleSnapshot], records trips
 * and charging ([CarLog]) and serves it all over OverDrive's rails contract (module 5): [rails] is an
 * ILauncherRails, vended by [RailsBrokerService]. The UI and the cluster screen are rails clients
 * (RailsClient), so the core could move to a separate app or a shell-UID process later without touching them.
 */
object Core {
    private const val TAG = "SL6Core"
    const val EXT_EXTRAS = "sl6.extras"

    private val thread = HandlerThread("core-feed").apply { start() }
    val handler = Handler(thread.looper)

    private lateinit var app: Context
    @Volatile lateinit var feed: VehicleFeed; private set
    lateinit var log: CarLog; private set
    private val snap = VehicleSnapshot()
    private val sent = VehicleSnapshot()
    private val extras = Extras()
    @Volatile private var started = false
    private var seq = 0L

    @Synchronized
    fun start(ctx: Context) {
        if (started) return
        app = ctx.applicationContext
        feed = VehicleFeed.create(app, Prefs(app).forceSim)
        log = CarLog(app)
        started = true
        Log.i(TAG, "core started, real=${feed.real}")
        handler.post(poll)
    }

    /** Settings changed the simulation switch. */
    fun reloadFeed() = handler.post {
        feed = VehicleFeed.create(app, Prefs(app).forceSim)
        snap.reset(); sent.reset()
        poll.run()
    }

    private val poll: Runnable = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            try {
                snap.resetGroups(VehicleSnapshot.GROUPS_ALL)
                feed.read(snap, extras)
                snap.seq = ++seq
                val groups = snap.differingGroups(sent)
                rails.publish(snap, groups)
                synchronized(sent) { sent.copyFrom(snap, VehicleSnapshot.GROUPS_ALL) }
                log.onSample(snap, extras.odoKm)
            } catch (t: Throwable) {
                Log.w(TAG, "poll failed", t)
            }
            val moving = !snap.speedKmh.isNaN() && snap.speedKmh > 0.5f
            handler.postDelayed(this, if (moving) 500L else 1000L)
        }
    }

    fun extrasJson(): String = JSONObject()
        .put("simulated", started && !feed.real)
        .put("odoKm", extras.odoKm ?: JSONObject.NULL)
        .put("consumption", extras.consumption ?: JSONObject.NULL)
        .put("purifierOn", extras.purifierOn ?: JSONObject.NULL)
        .put("lightsOn", extras.lightsOn)
        .put("driveMode", extras.driveMode ?: JSONObject.NULL)
        .put("trip", (if (started) log.current() else null) ?: JSONObject.NULL)
        .put("trips", if (started) log.trips() else org.json.JSONArray())
        .put("charges", if (started) log.charges() else org.json.JSONArray())
        .toString()

    private val extrasBinder = object : ISl6Extras.Stub() {
        override fun extras(): String {
            if (getCallingUid() != Process.myUid()) return "{}"
            return extrasJson()
        }
        override fun clearHistory() {
            if (getCallingUid() != Process.myUid()) return
            if (started) log.clear()
        }
    }

    /** OverDrive's RailsServer (MIT, unchanged) with this app's data, commands and caller check. */
    val rails = CoreRails()

    class CoreRails : RailsServer() {
        // Only this app (same UID) may use the rails.
        override fun authorize(uid: Int, pid: Int, call: String) = uid == Process.myUid()

        override fun onAttached(client: Client, refresh: Boolean) {
            handler.post { sendSnapshot(client, sent, VehicleSnapshot.GROUPS_ALL) }
        }

        override fun onClientsChanged(snapshotClients: Int, trafficClients: Int) {}

        override fun onCommand(client: Client, command: VehicleCommand): Int {
            handler.post {
                sendCommandResult(client, CommandResult.of(command, CommandResult.PHASE_REQUESTED, CommandResult.REASON_OK, null))
                val ok = try { feed.command(command) } catch (t: Throwable) { Log.w(TAG, "command ${command.type}", t); false }
                val r = when (ok) {
                    true -> CommandResult.of(command, CommandResult.PHASE_CONFIRMED, CommandResult.REASON_OK, null)
                        .apply { evidence = CommandResult.EVIDENCE_ACCEPTED }
                    false -> CommandResult.of(command, CommandResult.PHASE_REVERTED, CommandResult.REASON_FAILED, "Xe không nhận lệnh")
                    null -> CommandResult.of(command, CommandResult.PHASE_REVERTED, CommandResult.REASON_UNSUPPORTED, "Chưa hỗ trợ trên xe này")
                }
                sendCommandResult(client, r)
                handler.postDelayed(poll, 400)
            }
            return RailsContract.STATUS_OK
        }

        override fun fullSnapshot(): VehicleSnapshot = synchronized(sent) { sent.copy() }

        override fun onExtension(name: String): IBinder? = if (name == EXT_EXTRAS) extrasBinder else null

        fun publish(s: VehicleSnapshot, groups: Int) { broadcastSnapshot(s, groups) }
    }
}
