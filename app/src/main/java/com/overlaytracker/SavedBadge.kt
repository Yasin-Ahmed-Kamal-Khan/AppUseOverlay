package com.overlaytracker

import android.view.View

/**
 * Briefly shows the "✓ Saved" badge (layout/saved_badge.xml) after an
 * autosave: fades in, stays for [HOLD_MS], then fades out. Calling [show]
 * again while it's visible restarts the hold timer, so rapid changes keep
 * it on screen instead of making it flicker.
 */
class SavedBadge(private val badge: View) {

    private companion object {
        const val FADE_MS = 150L
        const val HOLD_MS = 1500L
    }

    private val hide = Runnable {
        badge.animate().alpha(0f).setDuration(FADE_MS)
            .withEndAction { badge.visibility = View.INVISIBLE }
    }

    fun show() {
        badge.removeCallbacks(hide)
        badge.animate().cancel()
        badge.visibility = View.VISIBLE
        badge.animate().alpha(1f).setDuration(FADE_MS)
        badge.postDelayed(hide, HOLD_MS)
    }
}
