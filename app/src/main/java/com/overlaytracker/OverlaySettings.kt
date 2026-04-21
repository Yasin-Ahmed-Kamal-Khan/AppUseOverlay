package com.overlaytracker

import android.content.Context
import android.content.SharedPreferences

data class OverlayConfig(
    val opacity: Float = 0.85f,
    val sizeScale: Float = 1.0f,
    val posX: Int = 50,
    val posY: Int = 100,
    val showAppName: Boolean = true,
    val darkTheme: Boolean = true
)

class OverlaySettings(context: Context) {

    companion object {
        const val ACTION_SETTINGS_CHANGED = "com.overlaytracker.SETTINGS_CHANGED"
        private const val PREFS_NAME = "overlay_prefs"
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var config: OverlayConfig
        get() = OverlayConfig(
            opacity = prefs.getFloat("opacity", 0.85f),
            sizeScale = prefs.getFloat("size_scale", 1.0f),
            posX = prefs.getInt("pos_x", 50),
            posY = prefs.getInt("pos_y", 100),
            showAppName = prefs.getBoolean("show_app_name", true),
            darkTheme = prefs.getBoolean("dark_theme", true)
        )
        set(value) {
            try {
                prefs.edit().apply {
                    putFloat("opacity", value.opacity)
                    putFloat("size_scale", value.sizeScale)
                    putInt("pos_x", value.posX)
                    putInt("pos_y", value.posY)
                    putBoolean("show_app_name", value.showAppName)
                    putBoolean("dark_theme", value.darkTheme)
                }.apply()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

    fun reset() {
        config = OverlayConfig()
    }
}
