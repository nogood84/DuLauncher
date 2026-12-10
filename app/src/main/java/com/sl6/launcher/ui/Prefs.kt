package com.sl6.launcher.ui

import android.content.Context
import android.graphics.Color

class Prefs(c: Context) {
    private val p = c.getSharedPreferences("sl6", Context.MODE_PRIVATE)

    var mapApp: String get() = p.getString("mapApp", MAP_GOOGLE)!!; set(v) = p.edit().putString("mapApp", v).apply()
    var mapInPanel: Boolean get() = p.getBoolean("mapInPanel", true); set(v) = p.edit().putBoolean("mapInPanel", v).apply()
    var tyreUnit: String get() = p.getString("tyreUnit", "kPa")!!; set(v) = p.edit().putString("tyreUnit", v).apply()
    var plate: String get() = p.getString("plate", "30K-123.45")!!; set(v) = p.edit().putString("plate", v).apply()
    var carColor: String get() = p.getString("carColor", "#8FA3B8")!!; set(v) = p.edit().putString("carColor", v).apply()
    var accentHex: String get() = p.getString("accent", "#4C9EFF")!!; set(v) = p.edit().putString("accent", v).apply()
    var hideSystemBars: Boolean get() = p.getBoolean("hideBars", true); set(v) = p.edit().putBoolean("hideBars", v).apply()
    var forceSim: Boolean get() = p.getBoolean("forceSim", false); set(v) = p.edit().putBoolean("forceSim", v).apply()
    var show3d: Boolean get() = p.getBoolean("show3d", true); set(v) = p.edit().putBoolean("show3d", v).apply()
    var clusterMode: String get() = p.getString("clusterMode", CL_SCENE)!!; set(v) = p.edit().putString("clusterMode", v).apply()
    var clusterSize: Int get() = p.getInt("clusterSize", 30); set(v) = p.edit().putInt("clusterSize", v).apply()
    var castActive: Boolean get() = p.getBoolean("castActive", false); set(v) = p.edit().putBoolean("castActive", v).commit().let { }
    var castPkg: String get() = p.getString("castPkg", "")!!; set(v) = p.edit().putString("castPkg", v).commit().let { }
    var updateRepo: String get() = p.getString("updRepo", DEFAULT_UPDATE_REPO)!!.let { if (it == OLD_PRIVATE_REPO || it.isBlank()) DEFAULT_UPDATE_REPO else it }; set(v) = p.edit().putString("updRepo", v.trim()).apply()
    var updateToken: String get() = p.getString("updToken", "")!!; set(v) = p.edit().putString("updToken", v.trim()).apply()
    var lastUpdateCheck: Long get() = p.getLong("updLast", 0L); set(v) = p.edit().putLong("updLast", v).apply()
    var version: Int get() = p.getInt("ver", 0); set(v) = p.edit().putInt("ver", v).apply()

    val accent: Int get() = runCatching { Color.parseColor(accentHex) }.getOrDefault(Color.parseColor("#4C9EFF"))

    fun bump() { version = version + 1 }

    companion object {
        /** Public repo: its Releases are read without a token. */
        const val DEFAULT_UPDATE_REPO = "nogood84/DuLauncher"
        const val OLD_PRIVATE_REPO = "nogood84/DuLauncher-releases"  // 1.1.6 default, never created
        const val CL_LAYOUT = "layout"
        const val CL_MAP = "map"
        const val CL_INFO = "info"
        const val CL_SCENE = "scene"
        fun clusterModeLabel(k: String) = when (k) { CL_MAP -> "Chỉ bản đồ"; CL_INFO -> "Chỉ thông tin"; CL_SCENE -> "Toàn cảnh"; else -> "Bố cục riêng" }
        /** AutoContainer size-profile opcodes (OverDrive): 29 = 8.8", 30 = 12.3", 31 = 10.25". */
        val CLUSTER_SIZES = listOf(30 to "12,3\"", 31 to "10,25\"", 29 to "8,8\"")
        const val MAP_GOOGLE = "google"
        const val MAP_VIETMAP = "vietmap"
        val MAP_PACKAGES = mapOf(
            MAP_GOOGLE to listOf("com.google.android.apps.maps"),
            MAP_VIETMAP to listOf("vn.vietmap.live", "vn.vietmap.live.v2"),
        )
        fun mapLabel(k: String) = if (k == MAP_VIETMAP) "Vietmap Live" else "Google Maps"
        val CAR_COLORS = listOf("#8FA3B8", "#E8E8EC", "#1A1A1E", "#1E3A5F")
        val ACCENTS = listOf("#4C9EFF", "#3DD6C6", "#F5A524", "#E8ECF2")
    }
}
