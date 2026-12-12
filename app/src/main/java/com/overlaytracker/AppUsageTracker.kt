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
    // The other event types used below (screen off, lock screen, shutdown,
    // startup, activity stopped) are newer (API 28-29); on older versions they
    // simply never appear, and counting falls back to resumed/paused pairs.

    /** Total foreground time today for [packageName], in milliseconds. */
    fun getTodayUsageTime(packageName: String): Long =
        getTodayUsageTimes()[packageName] ?: 0L

    /** Usage today (since midnight) for every app; see [getUsageTimesSince]. */
    fun getTodayUsageTimes(): Map<String, Long> = getUsageTimesSince(startOfToday())

    /**
     * Usage over the last 7 days for every app: today plus the previous 6
     * full days, i.e. since midnight 6 days ago (as Digital Wellbeing counts
     * it). See [getUsageTimesSince]. Staying within 7 calendar days keeps
     * inside the ~week of history Android retains.
     */
    fun getLast7DaysUsageTimes(): Map<String, Long> = getUsageTimesSince(
        Calendar.getInstance().apply {
            timeInMillis = startOfToday()
            add(Calendar.DAY_OF_YEAR, -6)
        }.timeInMillis
    )

    private fun startOfToday(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /**
     * Total foreground time since [startMs] for every app that has been used,
     * in milliseconds, keyed by package name. Makes a single pass over the
     * UsageEvents in that range and includes any session that is still live.
     *
     * Android keeps these events for about a week, so ranges much longer than
     * that will undercount.
     */
    fun getUsageTimesSince(startMs: Long): Map<String, Long> {
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(startMs, now)
        val event = UsageEvents.Event()

        val totals = HashMap<String, Long>()
        // Open screens per app ("activities"), and when each app's session
        // began, i.e. when its first screen opened. An app is in use while any
        // of its screens is open, so multi-screen apps are counted correctly.
        val openActivities = HashMap<String, MutableSet<String>>()
        val sessionStart = HashMap<String, Long>()

        fun endSession(pkg: String, at: Long) {
            openActivities.remove(pkg)
            sessionStart.remove(pkg)?.let { start ->
                totals[pkg] = (totals[pkg] ?: 0L) + (at - start)
            }
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName
            val activity = event.className ?: ""
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    val open = openActivities.getOrPut(pkg) { mutableSetOf() }
                    if (open.isEmpty()) sessionStart[pkg] = event.timeStamp
                    open += activity
                }

                // STOPPED is a backup for when an app's PAUSED event is missing.
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val open = openActivities[pkg] ?: continue
                    open -= activity
                    if (open.isEmpty()) endSession(pkg, event.timeStamp)
                }

                // Nothing can be in use past these points. Closing every open
                // session here stops a missing close event (e.g. the app's
                // process was killed) from counting until now, potentially days.
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.KEYGUARD_SHOWN,
                UsageEvents.Event.DEVICE_SHUTDOWN,
                UsageEvents.Event.DEVICE_STARTUP -> {
                    for (open in sessionStart.keys.toList()) endSession(open, event.timeStamp)
                }
            }
        }

        // Sessions still open now are apps currently on screen: count them up to now.
        for ((pkg, start) in sessionStart) {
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
