package com.overlaytracker

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.cardview.widget.CardView
import kotlin.math.roundToInt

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
    val tvOpens = root.findViewById<TextView>(R.id.tvOpens)

    root.alpha = cfg.opacity
    scaleViewTree(root, cfg.sizeScale)
    tvAppName.visibility = if (cfg.showAppName) View.VISIBLE else View.GONE
    tvOpens.visibility = if (cfg.showOpens) View.VISIBLE else View.GONE

    if (cfg.darkTheme) {
        card.setCardBackgroundColor(0xCC1A1A2E.toInt())
        tvTime.setTextColor(0xFF4FC3F7.toInt())
        tvAppName.setTextColor(0xFFFFFFFF.toInt())
        tvOpens.setTextColor(0xB3FFFFFF.toInt())
    } else {
        card.setCardBackgroundColor(0xCCF8F9FA.toInt())
        tvTime.setTextColor(0xFF1565C0.toInt())
        tvAppName.setTextColor(0xFF212121.toInt())
        tvOpens.setTextColor(0xB3212121.toInt())
    }
}

// ── Sizing ────────────────────────────────────────────────────────
//
// The size setting resizes the overlay's contents (text, padding, margins,
// fixed sizes, corner radius) rather than using View.scaleX/scaleY. Scaling
// only stretches the drawing: the window stays at its original size, so large
// sizes get cut off and small sizes leave an invisible, touch-blocking margin.
// Resizing the contents makes the window genuinely grow and shrink.

/** A view's original (100%) sizes, in pixels, as inflated from the layout. */
private class BaseDims(
    val textSize: Float?, // null for non-text views
    val padding: IntArray, // start, top, end, bottom
    val width: Int, // >0 only for fixed sizes; WRAP/MATCH_PARENT are negative
    val height: Int,
    val margins: IntArray?, // start, top, end, bottom; null if no margins
    val minWidth: Int,
    val minHeight: Int,
    val cornerRadius: Float?, // CardView only
)

/** Resizes [view] and all its children to [scale] × their original sizes. */
private fun scaleViewTree(view: View, scale: Float) {
    // Record the original sizes the first time, so every later call scales
    // from those rather than from an already-scaled size.
    val base = view.getTag(R.id.tag_base_dims) as? BaseDims
        ?: captureBaseDims(view).also { view.setTag(R.id.tag_base_dims, it) }

    fun px(v: Int) = (v * scale).roundToInt()

    base.textSize?.let { (view as TextView).setTextSize(TypedValue.COMPLEX_UNIT_PX, it * scale) }
    view.setPaddingRelative(
        px(base.padding[0]), px(base.padding[1]), px(base.padding[2]), px(base.padding[3])
    )
    view.minimumWidth = px(base.minWidth)
    view.minimumHeight = px(base.minHeight)
    base.cornerRadius?.let { (view as CardView).radius = it * scale }

    view.layoutParams?.let { lp ->
        if (base.width > 0) lp.width = px(base.width)
        if (base.height > 0) lp.height = px(base.height)
        if (lp is ViewGroup.MarginLayoutParams && base.margins != null) {
            lp.marginStart = px(base.margins[0])
            lp.topMargin = px(base.margins[1])
            lp.marginEnd = px(base.margins[2])
            lp.bottomMargin = px(base.margins[3])
        }
    }
    // Edited in place rather than reassigned: on the real overlay the root's
    // layoutParams are the window's own WindowManager.LayoutParams.
    view.requestLayout()

    if (view is ViewGroup) {
        for (i in 0 until view.childCount) scaleViewTree(view.getChildAt(i), scale)
    }
}

private fun captureBaseDims(view: View): BaseDims {
    val lp = view.layoutParams
    val mlp = lp as? ViewGroup.MarginLayoutParams
    return BaseDims(
        textSize = (view as? TextView)?.textSize,
        padding = intArrayOf(
            view.paddingStart, view.paddingTop, view.paddingEnd, view.paddingBottom
        ),
        width = lp?.width ?: 0,
        height = lp?.height ?: 0,
        margins = mlp?.let {
            intArrayOf(it.marginStart, it.topMargin, it.marginEnd, it.bottomMargin)
        },
        minWidth = view.minimumWidth,
        minHeight = view.minimumHeight,
        cornerRadius = (view as? CardView)?.radius,
    )
}
