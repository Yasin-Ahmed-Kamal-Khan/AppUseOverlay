package com.overlaytracker

import android.content.Context
import android.content.res.Configuration
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager

/**
 * The area of the screen the overlay may occupy, in screen pixels: the whole
 * display minus the status bar, navigation bar and camera cutout, inset by a
 * small margin so the overlay never sits flush against an edge.
 *
 * Bars are excluded even while hidden (e.g. full-screen video), so the
 * overlay's position doesn't jump when they appear and disappear.
 */
fun overlaySafeArea(context: Context, wm: WindowManager): Rect {
    val area = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val metrics = wm.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        )
        Rect(metrics.bounds).apply {
            left += insets.left; top += insets.top
            right -= insets.right; bottom -= insets.bottom
        }
    } else {
        legacySafeArea(context, wm)
    }

    val margin = (8 * context.resources.displayMetrics.density).toInt()
    area.inset(margin, margin)
    return area
}

/**
 * Android 8-10 fallback: there's no insets API for a service here, so use the
 * system's own status/navigation bar sizes. The navigation bar is at the
 * bottom in portrait and on the side in landscape on most phones.
 */
@Suppress("DEPRECATION", "DiscouragedApi", "InternalInsetResource")
private fun legacySafeArea(context: Context, wm: WindowManager): Rect {
    val size = Point().also { wm.defaultDisplay.getRealSize(it) }
    val res = context.resources
    fun systemDimen(name: String): Int {
        val id = res.getIdentifier(name, "dimen", "android")
        return if (id > 0) res.getDimensionPixelSize(id) else 0
    }
    val statusBar = systemDimen("status_bar_height")
    val navBar = systemDimen("navigation_bar_height")
    val landscape = res.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    return if (landscape) Rect(0, statusBar, size.x - navBar, size.y)
    else Rect(0, statusBar, size.x, size.y - navBar)
}
