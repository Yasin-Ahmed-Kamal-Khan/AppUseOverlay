package com.overlaytracker

import android.content.Context
import android.content.Intent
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
        private const val KEY_HIDDEN_APPS = "hidden_apps"
        private const val KEY_SORT_BY_USAGE = "choose_apps_sort_by_usage"

        /** Tells a running OverlayService to re-read its settings. */
        fun notifyChanged(context: Context) = context.sendBroadcast(
            Intent(ACTION_SETTINGS_CHANGED).setPackage(context.packageName)
        )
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

    /**
     * Packages the overlay is hidden in. Any app not in this set shows the
     * overlay, so newly installed apps are shown by default.
     * Stored separately from [config] so "Reset" doesn't wipe app choices.
     */
    var hiddenApps: Set<String>
        // getStringSet's returned set must not be modified, so copy it.
        get() = prefs.getStringSet(KEY_HIDDEN_APPS, emptySet())!!.toSet()
        set(value) = prefs.edit().putStringSet(KEY_HIDDEN_APPS, value.toSet()).apply()

    /** Choose Apps sort order: true = most used today first, false = by name. */
    var sortByUsage: Boolean
        get() = prefs.getBoolean(KEY_SORT_BY_USAGE, false)
        set(value) = prefs.edit().putBoolean(KEY_SORT_BY_USAGE, value).apply()

    fun reset() {
        config = OverlayConfig()
    }
}
