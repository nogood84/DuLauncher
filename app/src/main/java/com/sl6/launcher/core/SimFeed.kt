package com.sl6.launcher.core

import android.os.SystemClock
import com.overdrive.rails.VehicleCommand
import com.overdrive.rails.VehicleSnapshot
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A simulated Sealion 6 DM-i for phones and emulators: it loops park (40 s), drive (4 min), park (40 s) and
 * AC charge (3 min), time-compressed, so the trip and charging logs and every widget have something to show.
 * Climate commands work on it.
 */
class SimFeed : VehicleFeed {
    override val real = false
    private val t0 = SystemClock.elapsedRealtime()
    private var lastMs = t0
    private var soc = 78.0
    private var fuel = 64.0
    private var odo = 12480.0
    private var driverT = 24; private var passT = 24; private var fan = 3
    private var auto = false; private var acOn = true; private var purifier = true

    private enum class Phase { PARK, DRIVE, PARK2, CHARGE }

    private fun phase(sec: Double): Pair<Phase, Double> {
        val c = sec % 500.0
        return when {
            c < 40 -> Phase.PARK to c
            c < 280 -> Phase.DRIVE to c - 40
            c < 320 -> Phase.PARK2 to c - 280
            else -> Phase.CHARGE to c - 320
        }
    }

    @Synchronized
    override fun read(s: VehicleSnapshot, x: Extras) {
        val now = SystemClock.elapsedRealtime()
        val dt = (now - lastMs) / 1000.0; lastMs = now
        val (ph, inPhase) = phase((now - t0) / 1000.0)
        x.driveMode = listOf("NORMAL", "ECO", "SPORT")[(((now - t0) / 60_000L) % 3).toInt()]
        val u = VehicleSnapshot.UNKNOWN
        s.live = true; s.atMs = System.currentTimeMillis()
        s.modelId = "sealion6"; s.modelName = "BYD Sealion 6 (giả lập)"; s.phev = VehicleSnapshot.YES

        var kmh = 0.0
        var kw = 0.0
        when (ph) {
            Phase.DRIVE -> {
                kmh = max(0.0, 55 + 35 * sin(inPhase / 240.0 * 2 * PI * 3) - if (inPhase < 8 || inPhase > 232) 50.0 else 0.0)
                // 30x time compression on distance so a 4-minute drive is a real-looking trip
                val km = kmh / 3600.0 * dt * 30
                odo += km
                soc = max(5.0, soc - km * 0.16)
                kw = 8 + kmh * 0.18
            }
            Phase.CHARGE -> { soc = min(100.0, soc + dt * 0.12); kw = -7.0 }
            else -> {}
        }
        val driving = ph == Phase.DRIVE
        s.speedKmh = kmh.toFloat()
        s.gear = if (driving) VehicleSnapshot.GEAR_D else VehicleSnapshot.GEAR_P
        s.powerLevel = if (driving) VehicleSnapshot.POWER_OK else VehicleSnapshot.POWER_ON
        s.ready = if (driving) VehicleSnapshot.YES else VehicleSnapshot.NO
        s.acc = VehicleSnapshot.YES
        s.packPowerKw = kw.toFloat()
        s.socPct = soc.toFloat()
        s.elecRangeKm = (soc * 1.05).toInt()
        s.fuelPct = fuel.toFloat(); s.fuelRangeKm = (fuel * 10.8).toInt()
        s.rangeKm = s.elecRangeKm + s.fuelRangeKm
        s.energyMode = VehicleSnapshot.ENERGY_MODE_EV
        s.aux12V = 13.4f
        val charging = ph == Phase.CHARGE
        s.chargeState = if (charging) VehicleSnapshot.CHARGE_CHARGING else VehicleSnapshot.CHARGE_UNPLUGGED
        s.chargeKw = if (charging) 6.9f else Float.NaN
        s.chargeDc = if (charging) VehicleSnapshot.NO else u
        s.chargeTargetPct = if (charging) 90 else u
        s.chargeEtaMin = if (charging) ((90 - soc).coerceAtLeast(0.0) * 12.6).toInt() else u
        s.doorsKnown = 0xF; s.doorsOpen = if (ph == Phase.PARK2 && inPhase < 15) 1 else 0
        s.bootOpen = VehicleSnapshot.NO; s.locked = u
        s.tyreLowKpa = 220; s.tyreHighKpa = 310
        val kpa = intArrayOf(250, 250, 240, 250); val tc = intArrayOf(32, 33, 30, 31)
        for (i in 0..3) {
            s.tyreKpa[i] = kpa[i] + if (driving) 8 else 0
            s.tyreTempC[i] = tc[i] + if (driving) 6 else 0
            s.tyreState[i] = VehicleSnapshot.TYRE_OK
        }
        s.climateZones = 2
        s.climateOn = if (acOn) VehicleSnapshot.YES else VehicleSnapshot.NO
        s.climateAuto = if (auto) VehicleSnapshot.YES else VehicleSnapshot.NO
        s.driverTempC = driverT.toFloat(); s.passengerTempC = passT.toFloat(); s.fanLevel = fan
        s.outsideTempC = 28f; s.cabinTempC = 25f
        s.pm25In = if (purifier) 12 else 38
        s.lampsKnown = VehicleSnapshot.LAMP_LOW_BEAM; s.lamps = 0

        x.odoKm = odo.toInt(); x.consumption = 15.8; x.purifierOn = purifier; x.lightsOn = false
    }

    @Synchronized
    override fun command(c: VehicleCommand): Boolean? {
        when (c.type) {
            VehicleCommand.CLIMATE_SET_TEMP -> {
                val t = c.floatArg.toInt().coerceIn(17, 33)
                if (c.intArg != 2) driverT = t
                if (c.intArg != 1) passT = t
            }
            VehicleCommand.CLIMATE_SET_FAN -> { fan = c.intArg.coerceIn(1, 7); auto = false }
            VehicleCommand.CLIMATE_SET_AUTO -> auto = c.intArg == 1
            VehicleCommand.CLIMATE_ON -> acOn = true
            VehicleCommand.CLIMATE_OFF -> acOn = false
            VehicleCommand.CLIMATE_SET_PURIFY -> purifier = c.intArg == 1
            else -> return null
        }
        return true
    }
}
