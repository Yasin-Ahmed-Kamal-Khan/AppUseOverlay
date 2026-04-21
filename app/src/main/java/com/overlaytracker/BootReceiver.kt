package com.overlaytracker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val tracker = AppUsageTracker(context)
        if (Settings.canDrawOverlays(context) && tracker.hasUsageStatsPermission()) {
            OverlayService.start(context)
        }
    }
}
