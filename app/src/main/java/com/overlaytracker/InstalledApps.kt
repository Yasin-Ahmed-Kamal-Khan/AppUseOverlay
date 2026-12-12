package com.overlaytracker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator

/** One row in the "Choose apps" list. */
data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable,
    /** Foreground time today in milliseconds (0 if not used today). */
    val todayUsageMs: Long,
    /** Foreground time over the last 7 days in milliseconds. */
    val last7DaysUsageMs: Long,
    /** True for the home-screen (launcher) app. */
    val isHome: Boolean,
)

/**
 * Builds the list of apps the user can show/hide the overlay for: every app
 * with a launcher icon, plus the default home-screen app. Our own app is left
 * out because the overlay never tracks it.
 *
 * Visibility of other apps relies on the <queries> block in the manifest.
 */
object InstalledApps {

    /**
     * Loads the list off the main thread (label and icon loading is slow).
     * Sorted alphabetically by label, ignoring case and accents.
     */
    suspend fun load(context: Context): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val tracker = AppUsageTracker(context)
        val todayUsage = tracker.getTodayUsage()
        val last7DaysUsage = tracker.getLast7DaysUsage()

        val launcherPackages = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).map { it.activityInfo.packageName }

        val homePackage = defaultHomePackage(pm)

        (launcherPackages + listOfNotNull(homePackage))
            .distinct()
            .filter { it != context.packageName }
            .mapNotNull { pkg ->
                val info = try {
                    pm.getApplicationInfo(pkg, 0)
                } catch (e: PackageManager.NameNotFoundException) {
                    return@mapNotNull null // uninstalled while we were loading
                }
                val appLabel = pm.getApplicationLabel(info).toString()
                val isHome = pkg == homePackage
                AppEntry(
                    packageName = pkg,
                    label = if (isHome) "Home screen ($appLabel)" else appLabel,
                    icon = pm.getApplicationIcon(info),
                    todayUsageMs = todayUsage[pkg]?.timeMs ?: 0L,
                    last7DaysUsageMs = last7DaysUsage[pkg]?.timeMs ?: 0L,
                    isHome = isHome,
                )
            }
            .sortedWith(compareBy(Collator.getInstance()) { it.label })
    }

    /**
     * The package of the current default home-screen app, or null if there is
     * none (Android returns its "choose an app" screen, package "android").
     */
    private fun defaultHomePackage(pm: PackageManager): String? =
        pm.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName?.takeIf { it != "android" }
}
