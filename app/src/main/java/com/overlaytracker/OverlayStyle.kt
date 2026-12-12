package com.overlaytracker

import android.view.View
import android.widget.TextView
import androidx.cardview.widget.CardView

/**
 * Applies [cfg] (opacity, size, app-name visibility, theme colours) to an
 * inflated overlay_view layout. Shared by the real overlay in OverlayService
 * and the preview in SettingsActivity, so the two always look the same.
 *
 * [root] is the layout's root view, which is the CardView itself.
 */
fun applyOverlayStyle(root: View, cfg: OverlayConfig) {
    val card = root as CardView
    val tvAppName = root.findViewById<TextView>(R.id.tvAppName)
    val tvTime = root.findViewById<TextView>(R.id.tvTime)

    root.alpha = cfg.opacity
    root.scaleX = cfg.sizeScale
    root.scaleY = cfg.sizeScale
    tvAppName.visibility = if (cfg.showAppName) View.VISIBLE else View.GONE

    if (cfg.darkTheme) {
        card.setCardBackgroundColor(0xCC1A1A2E.toInt())
        tvTime.setTextColor(0xFF4FC3F7.toInt())
        tvAppName.setTextColor(0xFFFFFFFF.toInt())
    } else {
        card.setCardBackgroundColor(0xCCF8F9FA.toInt())
        tvTime.setTextColor(0xFF1565C0.toInt())
        tvAppName.setTextColor(0xFF212121.toInt())
    }
}
