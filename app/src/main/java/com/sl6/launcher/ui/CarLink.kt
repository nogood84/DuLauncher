package com.sl6.launcher.ui

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import com.overdrive.rails.CommandResult
import com.overdrive.rails.RailsClient
import com.overdrive.rails.VehicleCommand
import com.overdrive.rails.VehicleSnapshot
import com.sl6.launcher.core.Core
import com.sl6.launcher.core.ISl6Extras
import org.json.JSONObject
import kotlin.math.roundToInt

/** What the screens show, built from the rails snapshot and the sl6.extras extension. null = unknown. */
data class CarState(
    val real: Boolean,
    val speedKmh: Int? = null,
    val evPct: Int? = null, val evKm: Int? = null,
    val fuelPct: Int? = null, val fuelKm: Int? = null,
    val gear: String? = null,
    val outsideC: Int? = null,
    val pm25In: Int? = null,
    val purifierOn: Boolean? = null,
    val lightsOn: Boolean = false,
    val doorsOpen: Boolean = false,
    val trunkOpen: Boolean = false,
    val tyreKpa: List<Int?> = listOf(null, null, null, null),
    val tyreTempC: List<Int?> = listOf(null, null, null, null),
    val odoKm: Int? = null,
    val consumption: Double? = null,
    val driverTemp: Int? = null, val passTemp: Int? = null,
    val fan: Int? = null, val acOn: Boolean? = null, val auto: Boolean? = null,
    val charging: Boolean = false, val chargeKw: Float? = null,
    val driveMode: String? = null,
)

/**
 * A screen's link to core over the rails (module 5): a RailsClient from OverDrive's launcher-contracts for the
 * snapshot and commands, plus this app's sl6.extras extension for odometer, purifier, trips and charging.
 */
class CarLink(private val ctx: Context, private val onState: (CarState, VehicleSnapshot, JSONObject) -> Unit) {
    private val client = RailsClient(ctx)
    private val main = Handler(Looper.getMainLooper())
    private val bgThread = HandlerThread("carlink").apply { start() }
    private val bg = Handler(bgThread.looper)
    @Volatile private var extrasBinder: ISl6Extras? = null
    private var snapshot: VehicleSnapshot? = null
    private var loggedFallback = false
    var extras = JSONObject(); private set
    var state: CarState? = null; private set

    private val snapListener = RailsClient.SnapshotListener { s, _ -> snapshot = s; emit() }
    private val extListener = RailsClient.ExtensionListener { _, b: IBinder? -> extrasBinder = b?.let { ISl6Extras.Stub.asInterface(it) } }
    private val pullExtras = object : Runnable {
        override fun run() {
            // Through the rails extension; core runs in this process, so fall back to it directly until the extension arrives.
            val raw = runCatching { extrasBinder?.extras() }.getOrNull() ?: runCatching { Core.extrasJson() }.getOrNull()
            if (extrasBinder == null && !loggedFallback) { loggedFallback = true; android.util.Log.i("SL6Link", "sl6.extras not attached yet, reading core directly") }
            val json = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (json != null) main.post { extras = json; emit() }
            bg.postDelayed(this, 2000)
        }
    }

    fun start() {
        Core.start(ctx)
        client.addSnapshotListener(snapListener)
        client.addExtensionListener(Core.EXT_EXTRAS, extListener)
        client.connect()
        bg.removeCallbacks(pullExtras); bg.post(pullExtras)
    }

    fun stop() {
        bg.removeCallbacks(pullExtras)
        client.removeSnapshotListener(snapListener)
        client.removeExtensionListener(Core.EXT_EXTRAS, extListener)
        client.disconnect()
    }

    fun release() { stop(); bgThread.quitSafely() }

    fun refreshExtras() { bg.removeCallbacks(pullExtras); bg.post(pullExtras) }

    fun clearHistory() = bg.post { runCatching { extrasBinder?.clearHistory() ?: Core.log.clear() }; bg.post(pullExtras) }

    private fun emit() {
        val s = snapshot ?: return
        val st = toState(s, extras)
        state = st
        onState(st, s, extras)
    }

    /** Sends a command; shows the car's refusal as a toast. [optimistic] is applied to the shown state at once. */
    fun command(c: VehicleCommand, optimistic: ((CarState) -> CarState)? = null) {
        if (optimistic != null) state?.let { val o = optimistic(it); state = o; snapshot?.let { s -> onState(o, s, extras) } }
        client.command(c) { r: CommandResult ->
            if (r.phase == CommandResult.PHASE_REVERTED && extras.optBoolean("simulated", false).not())
                Toast.makeText(ctx, r.reason ?: "Xe không nhận lệnh", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private fun i(v: Int): Int? = if (v == VehicleSnapshot.UNKNOWN) null else v
        private fun f(v: Float): Int? = if (v.isNaN()) null else v.roundToInt()
        private fun b(v: Int): Boolean? = when (v) { VehicleSnapshot.YES -> true; VehicleSnapshot.NO -> false; else -> null }
        private fun optInt(o: JSONObject, k: String): Int? = if (o.isNull(k) || !o.has(k)) null else o.optInt(k)
        private fun optDouble(o: JSONObject, k: String): Double? = if (o.isNull(k) || !o.has(k)) null else o.optDouble(k)
        private fun optBool(o: JSONObject, k: String): Boolean? = if (o.isNull(k) || !o.has(k)) null else o.optBoolean(k)

        fun gearName(g: Int): String? = when (g) {
            VehicleSnapshot.GEAR_P -> "P"; VehicleSnapshot.GEAR_R -> "R"; VehicleSnapshot.GEAR_N -> "N"
            VehicleSnapshot.GEAR_D -> "D"; VehicleSnapshot.GEAR_M -> "M"; VehicleSnapshot.GEAR_S -> "S"; else -> null
        }

        fun toState(s: VehicleSnapshot, x: JSONObject) = CarState(
            real = !x.optBoolean("simulated", false),
            speedKmh = f(s.speedKmh),
            evPct = f(s.socPct), evKm = i(s.elecRangeKm),
            fuelPct = f(s.fuelPct), fuelKm = i(s.fuelRangeKm),
            gear = gearName(s.gear),
            outsideC = f(s.outsideTempC),
            pm25In = i(s.pm25In),
            purifierOn = optBool(x, "purifierOn"),
            lightsOn = x.optBoolean("lightsOn", false) || (s.lamps and VehicleSnapshot.LAMP_LOW_BEAM) != 0 && s.lamps != VehicleSnapshot.UNKNOWN,
            doorsOpen = s.doorsOpen != VehicleSnapshot.UNKNOWN && s.doorsOpen != 0,
            trunkOpen = s.bootOpen == VehicleSnapshot.YES,
            tyreKpa = (0..3).map { i(s.tyreKpa[it]) },
            tyreTempC = (0..3).map { i(s.tyreTempC[it]) },
            odoKm = optInt(x, "odoKm"),
            driveMode = if (x.isNull("driveMode")) null else x.optString("driveMode").ifEmpty { null },
            consumption = optDouble(x, "consumption"),
            driverTemp = f(s.driverTempC), passTemp = f(s.passengerTempC),
            fan = i(s.fanLevel), acOn = b(s.climateOn), auto = b(s.climateAuto),
            charging = s.chargeState == VehicleSnapshot.CHARGE_CHARGING,
            chargeKw = if (s.chargeKw.isNaN()) null else s.chargeKw,
        )
    }
}
