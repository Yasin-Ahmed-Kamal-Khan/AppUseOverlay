package com.overlaytracker

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.util.Calendar

/** An app's usage over some period. */
data class AppUsage(
    /** Total on-screen time in milliseconds. */
    val timeMs: Long = 0L,
    /** Times opened (visits); see AppUsageTracker.getUsageSince. */
    val opens: Int = 0,
)

class AppUsageTracker(private val context: Context) {

    companion object {
        /** Returning to an app within this gap continues the same visit. */
        const val MERGE_GAP_MS = 30_000L

        /** Finished visits shorter than this don't count as an open. */
        const val MIN_VISIT_MS = 1_000L
    }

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

    /** Usage today for [packageName]: on-screen time and times opened. */
    fun getTodayUsage(packageName: String): AppUsage =
        getTodayUsage()[packageName] ?: AppUsage()

    /** Usage today (since midnight) for every app; see [getUsageSince]. */
    fun getTodayUsage(): Map<String, AppUsage> = getUsageSince(startOfToday())

    /**
     * Usage over the last 7 days for every app: today plus the previous 6
     * full days, i.e. since midnight 6 days ago (as Digital Wellbeing counts
     * it). See [getUsageSince]. Staying within 7 calendar days keeps
     * inside the ~week of history Android retains.
     */
    fun getLast7DaysUsage(): Map<String, AppUsage> = getUsageSince(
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
     * On-screen time and number of opens since [startMs] for every app that
     * has been used, keyed by package name. Makes a single pass over the
     * UsageEvents in that range and includes any session that is still live.
     *
     * Sessions: an app is in use while any of its screens (activities) is
     * open. A session ends when its last screen closes, or when the screen
     * turns off, the phone locks, shuts down or starts up.
     *
     * Opens: sessions are grouped into visits. A session starting within
     * [MERGE_GAP_MS] of the previous one ending continues the same visit
     * (e.g. popping out to an authenticator or the share sheet and back).
     * A finished visit counts as an open only if it lasted at least
     * [MIN_VISIT_MS], which ignores accidental taps and apps that flash up on
     * their way to another. A visit still in progress always counts.
     * Unlocking more than [MERGE_GAP_MS] after the screen went off therefore
     * counts as a new open.
     *
     * Android keeps these events for about a week, so ranges much longer than
     * that will undercount.
     */
    fun getUsageSince(startMs: Long): Map<String, AppUsage> {
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(startMs, now)
        val event = UsageEvents.Event()

        val timeMs = HashMap<String, Long>()
        val opens = HashMap<String, Int>()
        // Open screens per app ("activities"), and when each app's current
        // session began, i.e. when its first screen opened.
        val openActivities = HashMap<String, MutableSet<String>>()
        val sessionStart = HashMap<String, Long>()
        // Current visit per app: on-screen time so far, and when its last
        // session ended (absent while a session is in progress).
        val visitMs = HashMap<String, Long>()
        val lastSessionEnd = HashMap<String, Long>()

        fun finishVisit(pkg: String) {
            val duration = visitMs.remove(pkg) ?: return
            lastSessionEnd.remove(pkg)
            if (duration >= MIN_VISIT_MS) opens[pkg] = (opens[pkg] ?: 0) + 1
        }

        fun startSession(pkg: String, at: Long) {
            sessionStart[pkg] = at
            val lastEnd = lastSessionEnd[pkg]
            if (lastEnd != null && at - lastEnd <= MERGE_GAP_MS) {
                lastSessionEnd.remove(pkg) // quick return: same visit continues
            } else {
                finishVisit(pkg) // previous visit (if any) is over
                visitMs[pkg] = 0L
            }
        }

        fun endSession(pkg: String, at: Long) {
            openActivities.remove(pkg)
            val start = sessionStart.remove(pkg) ?: return
            val duration = at - start
            timeMs[pkg] = (timeMs[pkg] ?: 0L) + duration
            visitMs[pkg] = (visitMs[pkg] ?: 0L) + duration
            lastSessionEnd[pkg] = at
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName
            val activity = event.className ?: ""
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    val open = openActivities.getOrPut(pkg) { mutableSetOf() }
                    if (open.isEmpty()) startSession(pkg, event.timeStamp)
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

        // Sessions still open now are apps currently on screen: count their
        // time up to now, and count their visit as an open whatever its length.
        for ((pkg, start) in sessionStart) {
            timeMs[pkg] = (timeMs[pkg] ?: 0L) + (now - start)
            opens[pkg] = (opens[pkg] ?: 0) + 1
            visitMs.remove(pkg)
        }
        // Finish the remaining (ended) visits.
        for (pkg in visitMs.keys.toList()) finishVisit(pkg)

        return timeMs.mapValues { (pkg, ms) -> AppUsage(ms, opens[pkg] ?: 0) }
    }

    /** e.g. "Opened 1 time", "Opened 12 times". */
    fun formatOpens(opens: Int): String =
        if (opens == 1) "Opened 1 time" else "Opened $opens times"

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
