package com.sl6.launcher.data

import android.content.Context
import android.util.Log
import com.overdrive.rails.VehicleSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max

/**
 * Modules 9 and 10: trips and charging sessions, recorded from core's samples (feed thread) and kept as JSON in
 * the app's files. Rebuilt independently after OverDrive's trips/charging ideas; no OverDrive code.
 *
 * A trip starts when the car leaves P and ends after it has stood in P (or powered off) for [TRIP_END_MS].
 * A charging session starts when the car reports charging and ends after [CHARGE_END_MS] without it.
 * kWh figures come from the SOC change times the pack's usable capacity [PACK_KWH] (an estimate).
 */
class CarLog(ctx: Context) {
    companion object {
        private const val TAG = "SL6Log"
        const val PACK_KWH = 18.3          // Sealion 6 DM-i Blade pack, usable (estimate)
        private const val TRIP_END_MS = 20_000L
        private const val CHARGE_END_MS = 30_000L
        private const val KEEP = 200
    }

    private val tripsFile = File(ctx.filesDir, "trips.json")
    private val chargesFile = File(ctx.filesDir, "charges.json")
    private val trips = load(tripsFile)
    private val charges = load(chargesFile)

    private class Trip(val startMs: Long, val startOdo: Int?, val startSoc: Float, val startFuel: Float) {
        var lastMs = startMs; var parkedSince = 0L
        var km = 0.0; var movingMs = 0L; var maxKmh = 0f; var endOdo: Int? = startOdo
        var endSoc = startSoc; var endFuel = startFuel
    }
    private class Charge(val startMs: Long, val startSoc: Float, var dc: Boolean) {
        var lastSeen = startMs; var endSoc = startSoc; var maxKw = 0f; var kwSum = 0.0; var kwN = 0
    }

    private var trip: Trip? = null
    private var charge: Charge? = null

    @Synchronized
    fun onSample(s: VehicleSnapshot, odoKm: Int?) {
        val now = System.currentTimeMillis()
        val moving = (s.gear != VehicleSnapshot.UNKNOWN && s.gear != VehicleSnapshot.GEAR_P) ||
            (!s.speedKmh.isNaN() && s.speedKmh > 2f)
        val off = s.powerLevel == VehicleSnapshot.POWER_OFF

        // trips
        var t = trip
        if (t == null && moving && !off) {
            t = Trip(now, odoKm, s.socPct, s.fuelPct); trip = t
            Log.i(TAG, "trip start odo=$odoKm soc=${s.socPct}")
        }
        if (t != null) {
            val dt = now - t.lastMs; t.lastMs = now
            if (!s.speedKmh.isNaN()) {
                if (s.speedKmh > 2f) { t.movingMs += dt; t.km += s.speedKmh * dt / 3_600_000.0 }
                t.maxKmh = max(t.maxKmh, s.speedKmh)
            }
            if (odoKm != null) t.endOdo = odoKm
            if (!s.socPct.isNaN()) t.endSoc = s.socPct
            if (!s.fuelPct.isNaN()) t.endFuel = s.fuelPct
            if (moving && !off) t.parkedSince = 0L
            else if (t.parkedSince == 0L) t.parkedSince = now
            if (t.parkedSince != 0L && (off || now - t.parkedSince >= TRIP_END_MS)) { finishTrip(t, t.parkedSince); trip = null }
        }

        // charging
        val charging = s.chargeState == VehicleSnapshot.CHARGE_CHARGING
        var c = charge
        if (c == null && charging) { c = Charge(now, s.socPct, s.chargeDc == VehicleSnapshot.YES); charge = c; Log.i(TAG, "charge start soc=${s.socPct}") }
        if (c != null) {
            if (charging) {
                c.lastSeen = now
                if (!s.socPct.isNaN()) c.endSoc = s.socPct
                if (!s.chargeKw.isNaN()) { c.maxKw = max(c.maxKw, s.chargeKw); c.kwSum += s.chargeKw; c.kwN++ }
                if (s.chargeDc == VehicleSnapshot.YES) c.dc = true
            } else if (now - c.lastSeen >= CHARGE_END_MS) { finishCharge(c); charge = null }
        }
    }

    private fun finishTrip(t: Trip, endMs: Long) {
        val odoKm = if (t.startOdo != null && t.endOdo != null) (t.endOdo!! - t.startOdo).toDouble() else null
        val km = odoKm?.takeIf { it > 0 } ?: t.km
        if (km < 0.1) return
        val socUsed = if (t.startSoc.isNaN() || t.endSoc.isNaN()) null else (t.startSoc - t.endSoc).toDouble()
        val kwh = socUsed?.takeIf { it > 0 }?.let { it / 100.0 * PACK_KWH }
        val o = JSONObject()
            .put("start", t.startMs).put("end", endMs).put("km", r1(km))
            .put("min", r1((endMs - t.startMs) / 60_000.0))
            .put("avgKmh", if (t.movingMs > 0) r1(t.km / (t.movingMs / 3_600_000.0)) else JSONObject.NULL)
            .put("maxKmh", t.maxKmh.toInt())
            .put("socStart", nanNull(t.startSoc)).put("socEnd", nanNull(t.endSoc))
            .put("kwh", kwh?.let { r1(it) } ?: JSONObject.NULL)
            .put("whKm", kwh?.let { (it * 1000 / km).toInt() } ?: JSONObject.NULL)
            .put("fuelStart", nanNull(t.startFuel)).put("fuelEnd", nanNull(t.endFuel))
        add(trips, o, tripsFile)
        Log.i(TAG, "trip saved $o")
    }

    private fun finishCharge(c: Charge) {
        if (c.endSoc.isNaN() || c.startSoc.isNaN() || c.lastSeen - c.startMs < 60_000L && c.endSoc - c.startSoc < 1f) return
        val added = max(0f, c.endSoc - c.startSoc)
        val o = JSONObject()
            .put("start", c.startMs).put("end", c.lastSeen)
            .put("min", r1((c.lastSeen - c.startMs) / 60_000.0))
            .put("socStart", c.startSoc.toDouble()).put("socEnd", c.endSoc.toDouble())
            .put("kwh", r1(added / 100.0 * PACK_KWH))
            .put("maxKw", r1(c.maxKw.toDouble())).put("avgKw", if (c.kwN > 0) r1(c.kwSum / c.kwN) else JSONObject.NULL)
            .put("dc", c.dc)
        add(charges, o, chargesFile)
        Log.i(TAG, "charge saved $o")
    }

    /** The trip in progress, as the trip widget wants it, or null. */
    @Synchronized
    fun current(): JSONObject? {
        val t = trip ?: return null
        val now = System.currentTimeMillis()
        val odoKm = if (t.startOdo != null && t.endOdo != null) (t.endOdo!! - t.startOdo).toDouble() else null
        val km = odoKm?.takeIf { it > 0 } ?: t.km
        val socUsed = if (t.startSoc.isNaN() || t.endSoc.isNaN()) null else (t.startSoc - t.endSoc).toDouble()
        val kwh = socUsed?.takeIf { it > 0 }?.let { it / 100.0 * PACK_KWH }
        return JSONObject().put("start", t.startMs).put("km", r1(km)).put("min", r1((now - t.startMs) / 60_000.0))
            .put("avgKmh", if (t.movingMs > 0) r1(t.km / (t.movingMs / 3_600_000.0)) else JSONObject.NULL)
            .put("maxKmh", t.maxKmh.toInt()).put("kwh", kwh?.let { r1(it) } ?: JSONObject.NULL)
            .put("whKm", if (kwh != null && km > 0.5) (kwh * 1000 / km).toInt() else JSONObject.NULL)
            .put("socStart", nanNull(t.startSoc)).put("socEnd", nanNull(t.endSoc))
    }

    @Synchronized fun trips(): JSONArray = JSONArray(trips.toString())
    @Synchronized fun charges(): JSONArray = JSONArray(charges.toString())

    @Synchronized
    fun clear() {
        while (trips.length() > 0) trips.remove(0)
        while (charges.length() > 0) charges.remove(0)
        tripsFile.delete(); chargesFile.delete()
    }

    private fun add(a: JSONArray, o: JSONObject, f: File) {
        a.put(o)
        while (a.length() > KEEP) a.remove(0)
        runCatching { val tmp = File(f.path + ".tmp"); tmp.writeText(a.toString()); tmp.renameTo(f) }
            .onFailure { Log.w(TAG, "save ${f.name}: $it") }
    }

    private fun load(f: File): JSONArray = runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
    private fun r1(v: Double) = Math.round(v * 10) / 10.0
    private fun nanNull(v: Float): Any = if (v.isNaN()) JSONObject.NULL else Math.round(v * 10) / 10.0
}
