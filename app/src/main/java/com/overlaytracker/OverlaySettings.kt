package com.overlaytracker

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences

data class OverlayConfig(
    val opacity: Float = 0.85f,
    val sizeScale: Float = 1.0f,
    /**
     * Position as a fraction (0-1) of the space the overlay can move in:
     * 0 = left/top edge, 1 = right/bottom edge of the safe area. Keeps the
     * overlay in the equivalent place after rotation, and always on screen.
     */
    val posXFrac: Float = 0f,
    val posYFrac: Float = 0.1f,
    val showAppName: Boolean = true,
    /** Show how many times the app has been opened today. */
    val showOpens: Boolean = true,
    val darkTheme: Boolean = true
)

/** Sort orders for the Choose Apps list. Usage sorts are most-used first. */
enum class AppSort { NAME, TODAY, LAST_7_DAYS }

class OverlaySettings(context: Context) {

    companion object {
        const val ACTION_SETTINGS_CHANGED = "com.overlaytracker.SETTINGS_CHANGED"
        private const val PREFS_NAME = "overlay_prefs"
        private const val KEY_HIDDEN_APPS = "hidden_apps"
        private const val KEY_SORT = "choose_apps_sort"
        private const val KEY_SORT_BY_USAGE_OLD = "choose_apps_sort_by_usage" // old on/off setting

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
            posXFrac = prefs.getFloat("pos_x_frac", 0f),
            posYFrac = prefs.getFloat("pos_y_frac", 0.1f),
            showAppName = prefs.getBoolean("show_app_name", true),
            showOpens = prefs.getBoolean("show_opens", true),
            darkTheme = prefs.getBoolean("dark_theme", true)
        )
        set(value) {
            try {
                prefs.edit().apply {
                    putFloat("opacity", value.opacity)
                    putFloat("size_scale", value.sizeScale)
                    putFloat("pos_x_frac", value.posXFrac)
                    putFloat("pos_y_frac", value.posYFrac)
                    remove("pos_x") // old pixel position, no longer used
                    remove("pos_y")
                    putBoolean("show_app_name", value.showAppName)
                    putBoolean("show_opens", value.showOpens)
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

    /** Choose Apps sort order. */
    var appSort: AppSort
        get() = prefs.getString(KEY_SORT, null)
            ?.let { name -> AppSort.entries.firstOrNull { it.name == name } }
            // Carry over the old on/off setting (on = most used today).
            ?: if (prefs.getBoolean(KEY_SORT_BY_USAGE_OLD, false)) AppSort.TODAY else AppSort.NAME
        set(value) = prefs.edit()
            .putString(KEY_SORT, value.name)
            .remove(KEY_SORT_BY_USAGE_OLD)
            .apply()

    fun reset() {
        config = OverlayConfig()
    }
}
