package com.sl6.launcher.core

import android.content.Context
import android.hardware.bydauto.instrument.BYDAutoInstrumentDevice
import android.hardware.bydauto.light.BYDAutoLightDevice
import android.hardware.bydauto.statistic.BYDAutoStatisticDevice
import android.util.Log
import com.overdrive.rails.VehicleCommand
import com.overdrive.rails.VehicleSnapshot
import kotlin.math.roundToInt

/**
 * Module 1, the real car on DiLink 3, through the head unit's android.hardware.bydauto framework classes.
 * Compiled against OverDrive's stubs-bydauto (MIT); getters it lacks are called by name, with the names and
 * arguments OverDrive's BydDataCollector uses (MIT). Return types differ between DiLink builds, so every getter
 * is read as a Number and range-checked. Anything that fails stays unknown.
 *
 * Not read on purpose: door lock state (OverDrive: user-UID apps get INVALID on Sealion 6, lock comes from BYD
 * cloud), and no body commands (lock, windows, boot) are sent: only climate.
 */
class BydFeed(private val ctx: Context) : VehicleFeed {
    override val real = true

    private val statistic: BYDAutoStatisticDevice? = tryGet { BYDAutoStatisticDevice.getInstance(ctx) }
    private val instrument: BYDAutoInstrumentDevice? = tryGet { BYDAutoInstrumentDevice.getInstance(ctx) }
    private val light: BYDAutoLightDevice? = tryGet { BYDAutoLightDevice.getInstance(ctx) }
    private val ac = instance("android.hardware.bydauto.ac.BYDAutoAcDevice")
    private val tyre = instance("android.hardware.bydauto.tyre.BYDAutoTyreDevice")
    private val body = instance("android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice")
    private val gearbox = instance("android.hardware.bydauto.gearbox.BYDAutoGearboxDevice")
    private val pm25 = instance("android.hardware.bydauto.pm2p5.BYDAutoPM2p5Device")
    private val speed = instance("android.hardware.bydauto.speed.BYDAutoSpeedDevice")
    private val charging = instance("android.hardware.bydauto.charging.BYDAutoChargingDevice")
    private val power = instance("android.hardware.bydauto.power.BYDAutoPowerDevice")
    private val energy = instance("android.hardware.bydauto.energy.BYDAutoEnergyDevice")

    private fun <T> tryGet(f: () -> T?): T? = try { f() } catch (t: Throwable) { Log.w(TAG, "getInstance: $t"); null }

    private fun instance(cls: String): Any? = try {
        Class.forName(cls).getMethod("getInstance", Context::class.java).invoke(null, ctx)
    } catch (t: Throwable) { Log.w(TAG, "no $cls: $t"); null }

    private fun call(obj: Any?, name: String, vararg args: Any): Any? {
        if (obj == null) return null
        return try {
            val m = obj.javaClass.methods.firstOrNull { m ->
                m.name == name && m.parameterTypes.size == args.size &&
                    m.parameterTypes.all { it == Int::class.javaPrimitiveType }
            } ?: return null
            m.invoke(obj, *args)
        } catch (t: Throwable) { Log.d(TAG, "$name failed: $t"); null }
    }

    private fun num(obj: Any?, name: String, vararg args: Any): Number? = call(obj, name, *args) as? Number
    private fun int(obj: Any?, name: String, vararg args: Any): Int? = num(obj, name, *args)?.toInt()
    private fun ok(r: Any?) = r is Number && r.toInt() == 0
    private fun yn(b: Boolean?) = when (b) { true -> VehicleSnapshot.YES; false -> VehicleSnapshot.NO; null -> VehicleSnapshot.UNKNOWN }

    override fun read(s: VehicleSnapshot, x: Extras) {
        val u = VehicleSnapshot.UNKNOWN
        s.live = true
        s.atMs = System.currentTimeMillis()
        s.modelId = "sealion6"; s.modelName = "BYD Sealion 6"; s.phev = VehicleSnapshot.YES

        // DRIVE
        s.speedKmh = num(speed, "getCurrentSpeed")?.toFloat()?.takeIf { it in 0f..300f } ?: Float.NaN
        // getGearboxAutoModeType: 1 = P (OverDrive); 2 R / 3 N / 4 D assumed, which is also the contract's numbering.
        s.gear = int(gearbox, "getGearboxAutoModeType")?.takeIf { it in 1..6 } ?: u
        s.powerLevel = int(body, "getPowerLevel")?.takeIf { it in 0..3 } ?: u
        s.ready = if (s.powerLevel == u) u else yn(s.powerLevel == VehicleSnapshot.POWER_OK)
        s.acc = if (s.powerLevel == u) u else yn(s.powerLevel >= VehicleSnapshot.POWER_ACC)

        // ENERGY
        val ev = num(statistic, "getElecPercentageValue")?.toFloat()?.takeIf { it in 0f..100f }
        val evKm = int(statistic, "getElecDrivingRangeValue")?.takeIf { it in 0..2000 }
        val fuel = int(statistic, "getFuelPercentageValue")?.takeIf { it in 0..100 }
        val fuelKm = int(statistic, "getFuelDrivingRangeValue")?.takeIf { it in 0..2000 }
        s.socPct = ev ?: Float.NaN
        s.elecRangeKm = evKm ?: u
        s.fuelPct = fuel?.toFloat() ?: Float.NaN
        s.fuelRangeKm = fuelKm ?: u
        s.rangeKm = if (evKm == null && fuelKm == null) u else (evKm ?: 0) + (fuelKm ?: 0)
        s.energyMode = int(energy, "getEnergyMode")?.takeIf { it == 1 || it == 2 } ?: u
        s.aux12V = num(body, "getBatteryPowerValue")?.toFloat()?.takeIf { it in 8f..16f } ?: Float.NaN
        val isCharging = when (val v = call(power, "isCharging")) {
            is Boolean -> v
            is Number -> when (v.toInt()) { 1 -> true; 0 -> false; else -> null }
            else -> null
        }
        val kw = num(charging, "getChargingPower")?.toFloat()?.takeIf { it > 0f && it < 400f }
        s.chargeState = when {
            isCharging == true || kw != null -> VehicleSnapshot.CHARGE_CHARGING
            isCharging == false -> VehicleSnapshot.CHARGE_UNPLUGGED
            else -> u
        }
        s.chargeKw = kw ?: Float.NaN
        s.chargeDc = if (kw == null) u else yn(kw > 11.5f)   // guess: above the 11 kW AC on-board charger means DC

        // BODY: door areas (OverDrive BodyworkConstants) 1-4 = doors, 6 = boot; state 1 = open.
        var doors = 0; var known = 0
        for (a in 1..4) when (int(body, "getDoorState", a)) { 1 -> { doors = doors or (1 shl (a - 1)); known = known or (1 shl (a - 1)) }; 0 -> known = known or (1 shl (a - 1)) }
        s.doorsOpen = doors; s.doorsKnown = known
        s.bootOpen = when (int(body, "getDoorState", 6)) { 1 -> VehicleSnapshot.YES; 0 -> VehicleSnapshot.NO; else -> u }
        s.locked = u

        // TYRES: areas 1..4 = FL, FR, RL, RR (guess); DiLink 3 reports kPa.
        s.tyreLowKpa = 220; s.tyreHighKpa = 310
        for (i in 0..3) {
            val k = int(tyre, "getTyrePressureValue", i + 1)?.takeIf { it in 100..500 }
            s.tyreKpa[i] = k ?: u
            s.tyreTempC[i] = int(tyre, "getTyreTemperatureValue", i + 1)?.takeIf { it in -40..150 } ?: u
            s.tyreState[i] = when { k == null -> u; k < 180 -> VehicleSnapshot.TYRE_CRITICAL; k < s.tyreLowKpa -> VehicleSnapshot.TYRE_LOW; k > s.tyreHighKpa -> VehicleSnapshot.TYRE_HIGH; else -> VehicleSnapshot.TYRE_OK }
        }

        // CLIMATE
        s.climateZones = 2
        s.climateOn = int(ac, "getAcStartState")?.let { yn(it == 1) } ?: u
        s.climateAuto = int(ac, "getAcControlMode")?.let { if (it == 0) VehicleSnapshot.YES else if (it == 1) VehicleSnapshot.NO else u } ?: u
        s.driverTempC = int(ac, "getTemprature", 1)?.takeIf { it in 10..90 }?.toFloat() ?: Float.NaN
        s.passengerTempC = int(ac, "getTemprature", 2)?.takeIf { it in 10..90 }?.toFloat() ?: Float.NaN
        s.fanLevel = int(ac, "getAcWindLevel")?.takeIf { it in 0..7 } ?: u
        s.outsideTempC = int(instrument, "getOutCarTemperature")?.takeIf { it in -50..80 }?.toFloat() ?: Float.NaN
        s.pm25In = (call(pm25, "getPM2p5Value") as? IntArray)?.getOrNull(0)?.takeIf { it in 0..999 } ?: u

        // LAMPS
        val low = tryGet { light?.getLightStatus(BYDAutoLightDevice.LIGHT_LOW_BEAM) == BYDAutoLightDevice.LIGHT_STATE_ON } ?: false
        val side = tryGet { light?.getLightStatus(BYDAutoLightDevice.LIGHT_SIDE) == BYDAutoLightDevice.LIGHT_STATE_ON } ?: false
        s.lampsKnown = VehicleSnapshot.LAMP_LOW_BEAM
        s.lamps = if (low) VehicleSnapshot.LAMP_LOW_BEAM else 0

        x.lightsOn = low || side
        x.odoKm = num(statistic, "getTotalMileageValue")?.toInt()?.takeIf { it > 0 }
        x.consumption = num(instrument, "getLast50KmPowerConsume")?.toDouble()?.takeIf { it > 0 && it < 100 }
        x.purifierOn = int(ac, "getAutoCleanAirState")?.let { it == 1 }
        // Drive mode, DiLink 3 getter axis as OverDrive's BydDataCollector reads it: 2 = sport, 3 = normal,
        // 4 or road surface 2 = snow, 1 = eco (on some cars 1 also means normal; unverified on Sealion 6).
        val op = int(energy, "getOperationMode")
        val surface = int(energy, "getRoadSurfaceMode")
        x.driveMode = when {
            surface == 2 || op == 4 -> "SNOW"
            op == 2 -> "SPORT"
            op == 3 -> "NORMAL"
            op == 1 -> "ECO"
            else -> null
        }
    }

    override fun command(c: VehicleCommand): Boolean? = when (c.type) {
        VehicleCommand.CLIMATE_SET_TEMP -> {
            val t = c.floatArg.takeIf { !it.isNaN() }?.roundToInt()?.coerceIn(17, 33)
            if (t == null) false else {
                val unit = int(ac, "getTemperatureUnit") ?: 1
                val zones = if (c.intArg == 0) listOf(1, 2) else listOf(c.intArg)
                zones.all { ok(call(ac, "setAcTemperature", it, t, 0, unit)) }
            }
        }
        VehicleCommand.CLIMATE_SET_FAN -> if (c.intArg !in 1..7) false else
            ok(call(ac, "setAcWindLevel", 0, c.intArg)) || setFeatures(intArrayOf(feature("AC_WIND_LEVEL_SET", 0x1DE0000C)), intArrayOf(c.intArg))
        VehicleCommand.CLIMATE_SET_AUTO -> {
            val mode = if (c.intArg == 1) 0 else 1
            ok(call(ac, "setAcControlMode", 0, mode)) || setFeatures(
                intArrayOf(feature("AC_CTRL_MODE_SET", 0x1DE00018), feature("AC_CTRL_SOURCE_SET", 0x1DE00015)), intArrayOf(mode, 0))
        }
        VehicleCommand.CLIMATE_ON -> ok(call(ac, "start", 0))
        VehicleCommand.CLIMATE_OFF -> ok(call(ac, "stop", 0))
        VehicleCommand.CLIMATE_SET_PURIFY -> ok(call(ac, "setAutoCleanAirState", if (c.intArg == 1) 1 else 2))
        else -> null
    }

    /** Feature id by name from the framework's BYDAutoFeatureIds (any nested class), else the OverDrive fallback. */
    private fun feature(name: String, fallback: Int): Int = try {
        val root = Class.forName("android.hardware.bydauto.BYDAutoFeatureIds")
        (listOf(root) + root.declaredClasses).firstNotNullOfOrNull { c -> runCatching { c.getField(name).getInt(null) }.getOrNull() } ?: fallback
    } catch (t: Throwable) { fallback }

    private fun setFeatures(ids: IntArray, values: IntArray): Boolean {
        val dev = ac ?: return false
        return try {
            val type = (dev.javaClass.getMethod("getDevicetype").invoke(dev) as Number).toInt()
            val m = dev.javaClass.getMethod("set", Int::class.javaPrimitiveType, IntArray::class.java, IntArray::class.java)
            ((m.invoke(dev, type, ids, values) as? Number)?.toInt() ?: -1) >= 0
        } catch (t: Throwable) { Log.d(TAG, "set features failed: $t"); false }
    }

    companion object {
        private const val TAG = "SL6Byd"
        fun available(): Boolean = try {
            Class.forName("android.hardware.bydauto.statistic.BYDAutoStatisticDevice"); true
        } catch (t: Throwable) { false }
    }
}
