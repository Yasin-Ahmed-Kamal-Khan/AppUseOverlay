package com.overlaytracker

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams

/**
 * Keeps the screen's content clear of the status bar, action bar, navigation
 * bar and camera cutout. Call it right after setContentView().
 *
 * From targetSdk 35 every activity is drawn edge-to-edge: the content starts
 * at the very top of the screen, behind the status bar and action bar, and
 * runs down behind the gesture bar. (This needs AppCompat 1.7+; 1.6 swallowed
 * the top inset, leaving the content under the action bar.)
 *
 * - Top: a margin, so the layout's light background doesn't show behind the
 *   status bar. The window behind it gets the action bar's background, so the
 *   status bar and action bar look like one bar, as they did before.
 * - Bottom and sides: padding (added to the layout's own), so the layout's
 *   background still fills the area behind the navigation bar.
 */
fun Activity.padContentForSystemBars() {
    val root = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
    val left = root.paddingLeft
    val right = root.paddingRight
    val bottom = root.paddingBottom

    findViewById<View>(androidx.appcompat.R.id.action_bar_container)
        ?.background?.constantState?.newDrawable()
        ?.let { window.decorView.background = it }

    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        view.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = bars.top }
        view.setPadding(left + bars.left, view.paddingTop, right + bars.right, bottom + bars.bottom)
        insets
    }
}
