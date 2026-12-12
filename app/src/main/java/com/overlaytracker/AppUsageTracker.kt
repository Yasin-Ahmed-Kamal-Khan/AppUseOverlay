package com.overlaytracker

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.util.Calendar

class AppUsageTracker(private val context: Context) {

    private val usm: UsageStatsManager by lazy {
        context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    }

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val op = AppOpsManager.OPSTR_GET_USAGE_STATS
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(op, Process.myUid(), context.packageName)
        } else {
            // Replacement above is API 29+; the old call is still correct on 26-28.
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(op, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Returns the package name of the app currently in the foreground,
     * excluding our own overlay package.
     */
    fun getCurrentForegroundApp(): String? {
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 5 * 60_000L, now)
        val event = UsageEvents.Event()
        var lastApp: String? = null

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                && event.packageName != context.packageName
            ) {
                lastApp = event.packageName
            }
        }

        // Fallback: most recently used app from stats
        if (lastApp == null) {
            lastApp = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, now - 3_600_000L, now
            ).filter { it.packageName != context.packageName }
                .maxByOrNull { it.lastTimeUsed }
                ?.packageName
        }

        return lastApp
    }

    // Note: ACTIVITY_RESUMED / ACTIVITY_PAUSED are the API 29 names for the old
    // MOVE_TO_FOREGROUND / MOVE_TO_BACKGROUND events. They have the same values
    // (1 and 2) and are inlined at compile time, so they work on API 26+ too.

    /** Total foreground time today for [packageName], in milliseconds. */
    fun getTodayUsageTime(packageName: String): Long =
        getTodayUsageTimes()[packageName] ?: 0L

    /**
     * Total foreground time today for every app that has been used, in
     * milliseconds, keyed by package name. Makes a single pass over today's
     * UsageEvents and includes any session that is still live.
     */
    fun getTodayUsageTimes(): Map<String, Long> {
        val now = System.currentTimeMillis()
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val events = usm.queryEvents(startOfDay, now)
        val event = UsageEvents.Event()

        val totals = HashMap<String, Long>()
        val fgStart = HashMap<String, Long>() // apps currently in the foreground

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> fgStart[pkg] = event.timeStamp

                UsageEvents.Event.ACTIVITY_PAUSED -> fgStart.remove(pkg)?.let { start ->
                    totals[pkg] = (totals[pkg] ?: 0L) + (event.timeStamp - start)
                }
            }
        }

        // Add sessions that are still live
        for ((pkg, start) in fgStart) {
            totals[pkg] = (totals[pkg] ?: 0L) + (now - start)
        }
        return totals
    }

    fun formatTime(millis: Long): String {
        val s = millis / 1000
        return "%02d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
    }

    fun getAppLabel(packageName: String): String = try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    } catch (e: Exception) {
        packageName.substringAfterLast(".")
    }
}
