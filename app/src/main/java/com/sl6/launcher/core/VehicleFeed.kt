package com.sl6.launcher.core

import android.content.Context
import android.util.Log
import com.overdrive.rails.VehicleCommand
import com.overdrive.rails.VehicleSnapshot

/** What VehicleSnapshot (OverDrive's contract) has no field for. Null: unknown. */
class Extras {
    @Volatile var odoKm: Int? = null
    @Volatile var consumption: Double? = null   // kWh/100 km, the car's last 50 km
    @Volatile var purifierOn: Boolean? = null
    @Volatile var lightsOn: Boolean = false
    /** "ECO", "NORMAL", "SPORT", "SNOW" or null. */
    @Volatile var driveMode: String? = null
}

/** Module 1: one source of car data. Reads run on core's feed thread; commands on a binder thread. */
interface VehicleFeed {
    val real: Boolean
    /** Fills [s] (every field it knows; the rest stays UNKNOWN/NaN) and [x]. */
    fun read(s: VehicleSnapshot, x: Extras)
    /** true: the car accepted it, false: refused, null: this feed has no such command. */
    fun command(c: VehicleCommand): Boolean?

    companion object {
        private const val TAG = "SL6Feed"
        fun create(ctx: Context, forceSim: Boolean): VehicleFeed {
            if (!forceSim && BydFeed.available()) {
                runCatching { return BydFeed(ctx.applicationContext) }
                    .onFailure { Log.w(TAG, "BYD init failed, using simulation", it) }
            }
            return SimFeed()
        }
    }
}
