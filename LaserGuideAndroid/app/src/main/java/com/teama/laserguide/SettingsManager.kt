package com.teama.laserguide

import android.content.Context

data class LaserSettings(
    val lang: String = "ar",
    val sMin: Int = 170,
    val minArea: Int = 20,
    val aspectMin: Float = 0.45f,
    val filterShape: Boolean = true,
    val roiRadius: Int = 330,
    val centerTol: Int = 5,
    val centerX: Int = 480,
    val centerY: Int = 360
)

class SettingsManager(context: Context) {
    private val prefs = context.getSharedPreferences("laser_guide_prefs", Context.MODE_PRIVATE)

    fun load(): LaserSettings {
        return LaserSettings(
            lang = prefs.getString("lang", "ar") ?: "ar",
            sMin = prefs.getInt("s_min", 170),
            minArea = prefs.getInt("min_area", 20),
            aspectMin = prefs.getFloat("aspect_min", 0.45f),
            filterShape = prefs.getBoolean("filter_shape", true),
            roiRadius = prefs.getInt("roi_radius", 330),
            centerTol = prefs.getInt("center_tol", 5),
            centerX = prefs.getInt("center_x", 480),
            centerY = prefs.getInt("center_y", 360)
        )
    }

    fun save(s: LaserSettings) {
        prefs.edit()
            .putString("lang", s.lang)
            .putInt("s_min", s.sMin)
            .putInt("min_area", s.minArea)
            .putFloat("aspect_min", s.aspectMin)
            .putBoolean("filter_shape", s.filterShape)
            .putInt("roi_radius", s.roiRadius)
            .putInt("center_tol", s.centerTol)
            .putInt("center_x", s.centerX)
            .putInt("center_y", s.centerY)
            .apply()
    }
}
