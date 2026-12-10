// Sl6 Launcher's own rails extension (ILauncherRails.extension("sl6.extras")): what VehicleSnapshot doesn't carry.
package com.sl6.launcher.core;

interface ISl6Extras {
    /** JSON: odoKm, consumption, purifierOn, lightsOn, simulated, trip (current), trips[], charges[]. */
    String extras();
    /** Clears the trip and charging history. */
    void clearHistory();
}
