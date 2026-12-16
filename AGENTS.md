# AGENTS.md

Guidance for AI coding agents working in this repository.

## Project

**Screen Time Overlay** (application ID `uk.co.yasink.screen_time_overlay`; Kotlin package and `namespace` still `com.overlaytracker`) is an Android app that draws a small floating
overlay over whatever app is in the foreground. The overlay shows how long that app
has been used today (counted from midnight) and, optionally, how many times it has
been opened today. Both come from `UsageStatsManager` events.

Features:
- **Per-app visibility:** the overlay can be hidden in chosen apps ("Choose Apps" screen),
  with search, Select all / Deselect all, and sorting by name, today's usage or the
  last 7 days.
- **Appearance settings:** opacity, 10 size presets (60–150%), app name on/off,
  times opened on/off, and dark/light theme. There is a live preview, and changes
  autosave with a brief "✓ Saved" badge.
- **Position:** the overlay is dragged by hand, stays on screen and clear of the
  system bars and camera cutout, and keeps its relative position across rotation.

Toolchain:
- Language: Kotlin, with XML views (no Compose)
- `minSdk` 26, `targetSdk`/`compileSdk` 36 (Google Play's minimum for new apps; the app is drawn edge-to-edge)
- Gradle 9.7.1, AGP 9.4.1 with built-in Kotlin (2.2.10, no separate Kotlin plugin), daemon on JDK 21 (see `gradle/gradle-daemon-jvm.properties`)
- Dependencies: AndroidX core, appcompat (1.7+, needed for edge-to-edge), Material 1.11 (`MaterialComponents` theme, so
  use `SwitchMaterial` and not Material 3 widgets), cardview, recyclerview,
  `lifecycle-runtime-ktx` (coroutines / `lifecycleScope`)
- There are no automated tests yet
- The build should have zero warnings; keep it that way (check with `./gradlew assembleDebug --warning-mode=all`)

## Layout

All source files are in `app/src/main/java/com/overlaytracker/`:

| File | Role |
|---|---|
| `MainActivity.kt` | Permission status, grant buttons, start/stop tracker, links to Overlay Settings and Choose Apps |
| `OverlayService.kt` | Foreground service that owns the overlay window: the 1 s tick (paused while the screen is off), hiding in hidden apps, dragging, positioning, and the notification |
| `AppUsageTracker.kt` | Finds the foreground app; `getUsageSince()` turns `UsageEvents` into per-app `AppUsage` (time + opens) |
| `InstalledApps.kt` | Loads launcher apps plus the home screen app, with today's and the last 7 days' usage, in the background (`AppEntry`) |
| `ChooseAppsActivity.kt` | Choose Apps screen: per-app switches, search, bulk select, sort |
| `SettingsActivity.kt` | Overlay Settings screen: appearance options and live preview |
| `OverlaySettings.kt` | `OverlayConfig` plus `hiddenApps` and `appSort`, persisted in SharedPreferences; `notifyChanged()` tells the service to reload |
| `OverlayStyle.kt` | `applyOverlayStyle()`: the single place that styles and sizes the overlay; used by both the real overlay and the preview |
| `ScreenArea.kt` | `overlaySafeArea()`: the screen minus system bars and cutout, plus an 8dp margin |
| `SystemBarInsets.kt` | `padContentForSystemBars()`: keeps each screen's content clear of the system bars and action bar (edge-to-edge) |
| `SavedBadge.kt` | Fade-in/out "✓ Saved" badge shown after autosaves |
| `BootReceiver.kt` | Restarts the service after a reboot if both permissions are granted |

Resources:
- `layout/overlay_view.xml`: the overlay itself (CardView root `cardOverlay`). It is also `<include>`d as the preview in `activity_settings.xml`.
- `layout/saved_badge.xml`: include it in a `FrameLayout`; it floats top-end.
- Launcher icon: an adaptive icon (`mipmap-anydpi-v26/`) with the `@color/colorPrimary` background and PNG foregrounds (`mipmap-*/ic_launcher_foreground.png`) made from `art/hourglass.svg` (a public domain drawing) by `art/make-icons.sh`, which also makes the Play Store icon and feature graphic (`play-store/`). Edit the SVG or script and rerun it; don't edit the PNGs by hand. The notification's small icon is still `drawable/ic_timer`, as it must be a simple one-colour shape.
- `values/ids.xml`: `tag_base_dims`, the view-tag key that `OverlayStyle.kt` uses to store original sizes.
- The manifest `<queries>` block (LAUNCHER + HOME intents) is what makes other apps visible on Android 11+.

Saved settings (SharedPreferences `overlay_prefs`):
- `opacity`, `size_scale`, `show_app_name`, `show_opens`, `dark_theme`
- `pos_x_frac`, `pos_y_frac`
- `hidden_apps` (string set)
- `choose_apps_sort`

`hidden_apps` and `choose_apps_sort` are deliberately outside `OverlayConfig`, so "Reset to Defaults" doesn't clear them. Changing a key or its meaning needs a migration (see how `appSort` carries over the old `choose_apps_sort_by_usage` boolean).

## How it works

### Usage counting (`AppUsageTracker.getUsageSince`)

All usage figures (the overlay, Choose Apps, today and the last 7 days) come from this one function, in a single pass over the events.

- **Sessions:**
  - An app is in use while **any** of its activities is resumed.
  - `ACTIVITY_PAUSED` or `ACTIVITY_STOPPED` close an activity.
  - `SCREEN_NON_INTERACTIVE`, `KEYGUARD_SHOWN`, `DEVICE_SHUTDOWN` and `DEVICE_STARTUP` close **every** open session.
  - Don't simplify this back to per-package resume/pause pairs. A missing pause event then counted until "now" (one app showed 130 h instead of 35 min).
- **Opens (visits):**
  - A session that starts within `MERGE_GAP_MS` (30 s) of the previous one ending continues the same visit.
  - A finished visit shorter than `MIN_VISIT_MS` (1 s) isn't counted.
  - A visit still in progress always counts.
  - Unlocking into an app more than 30 s after the screen went off is a new open.
- **The in-app explanation must match.** The rules are described to the user in `activity_settings.xml`, in the text under "Show Times Opened". If the rules or constants change, update that text too.
- **"Last 7 days" means today plus the previous 6 days, from midnight.** Android keeps raw events for only about a week, so don't extend ranges past 7 calendar days.

### Overlay tick (`OverlayService.tick`)

- Runs every second while the screen is on. A screen off/on receiver stops and restarts it, and a restart forces a fresh sync.
- Resyncs usage (time and opens) every 30 s or when the foreground app changes. In between, it counts the time up locally.
- In a hidden app, and in this app's own screens, the root view is `GONE`, which also makes the window untouchable. `getCurrentForegroundApp()` therefore includes the app's own package; don't filter it out again, or the overlay shows the previous app (e.g. the launcher) while you're in the app.

### Sizing (`OverlayStyle.kt`)

- The size setting resizes the overlay's **contents**: text sizes, padding, margins, fixed sizes, min sizes and corner radius, all multiplied from their original values (stored in `tag_base_dims`). This makes the window really grow and shrink.
- Don't use `scaleX`/`scaleY`. They only stretch the drawing, so the window keeps its size: large sizes get clipped and small sizes leave an invisible margin that blocks taps.
- New views added to `overlay_view.xml` are scaled automatically. Style them (colours, visibility) in `applyOverlayStyle()`, so the preview matches.

### Positioning (`OverlayService`, `ScreenArea.kt`)

- The position is saved as fractions (0–1) of the space the overlay can move in within `overlaySafeArea()`, **not** pixels. That keeps it in the equivalent place after rotation and always on screen.
- `placeOverlay()` re-applies the position after rotation, after size changes and after settings changes. Dragging is clamped to the safe area.
- On Android 11+, the overlay lives in a **window context** (`createWindowContext`), so window metrics are correct. The window uses `FLAG_LAYOUT_IN_SCREEN`, `fitInsetsTypes = 0` and cutout mode `ALWAYS`, so x/y are plain screen coordinates. Don't re-add `FLAG_LAYOUT_NO_LIMITS`: it let the overlay sit off-screen.
- The Android 8–10 safe area is an approximation, from the system bar dimension resources.

### Settings screens

- Every change autosaves, calls `OverlaySettings.notifyChanged()` and shows the `SavedBadge`.
- Sliders save on release, but update the preview live while dragging.
- The Choose Apps sort is a viewing preference: it is saved but deliberately shows no badge.
- RecyclerView rows are recycled. Clear a switch's listener before setting `isChecked` (see `ChooseAppsActivity`), or flips fire for the wrong app.

## Build and run

```bash
./gradlew assembleDebug                                   # build
adb install -r app/build/outputs/apk/debug/app-debug.apk  # install, keeping data and permissions
adb logcat -d | grep -iE 'overlaytracker|FATAL|AndroidRuntime'  # check for crashes
```

- **Release build:** `./gradlew bundleRelease` gives the signed `.aab` for Play (`app/build/outputs/bundle/release/`), plus `mapping/release/mapping.txt` to upload alongside it. Signing reads `keystore.properties` in the project root (gitignored; the keystore lives outside the repo). Release builds use R8, so after code changes test the release build too: `./gradlew assembleRelease`, then install `app/build/outputs/apk/release/app-release.apk`. Debug and release builds are signed with different keys, so switching between them on the phone means an uninstall first (ask before uninstalling).
- A physical phone (a Pixel on Android 17) is usually connected over adb.
  - If adb reports `device unauthorized`, ask the user to accept the USB debugging prompt on the phone.
  - Installing stops the tracker, so it has to be restarted from the app.
- `OverlayService`, `SettingsActivity` and `ChooseAppsActivity` aren't exported, so adb can't start them. The service has to be started from the app's "Start Tracker" button.
- Never uninstall the app from the device without asking. Uninstalling wipes its granted permissions and settings.
- **Checking usage numbers:** `adb shell dumpsys usagestats` contains the last 24 h of raw events and Android's own daily totals (`totalTimeUsed`). Model the counting rules in a script over those events and compare.
- **Battery:** `adb shell dumpsys batterystats --charged uk.co.yasink.screen_time_overlay` (look for the app's `UID u0aNNN` line).

## Android pitfalls (these have caused breakages before)

- **Foreground service type:** the manifest declares `foregroundServiceType="specialUse"` together with the `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` property. The type passed to `startForeground()` must match it; a mismatch crashes the service. Don't switch back to `dataSync`: on Android 15+ it is limited to about 6 h a day and can't start from `BOOT_COMPLETED`.
- **Manifest component names** must match the real class names. Watch for placeholders pasted from docs or snippets, such as `.YourServiceName`.
- **Layout and code must agree on view types.** If a view's class changes in XML, update every `findViewById<T>` that refers to it, or the app throws a `ClassCastException` at runtime.
- **Permissions:** the app needs `SYSTEM_ALERT_WINDOW` (overlay) and `PACKAGE_USAGE_STATS` (usage access). The user grants both from system settings, not through runtime prompts.
- **`SharedPreferences.getStringSet()`** returns a set that must not be modified. Copy it (see `hiddenApps`).
- **The real overlay's root view** has `WindowManager.LayoutParams` as its layout params. Edit them in place and call `requestLayout()`; don't reassign `layoutParams` on it.
- **Newer API constants** (e.g. `ACTIVITY_RESUMED`, `SCREEN_NON_INTERACTIVE`) are inlined at compile time and safe to reference on `minSdk` 26. The events just never occur on older versions. Calls to newer *methods* still need `Build.VERSION` checks.
- **Edge-to-edge (targetSdk 35+):** every screen is drawn behind the status bar, action bar and gesture bar. Each activity calls `padContentForSystemBars()` right after `setContentView()`; new activities must too. AppCompat 1.6 swallowed the top inset, leaving content hidden under the action bar, so keep AppCompat at 1.7 or later. `window.statusBarColor` is ignored from API 35; the status bar strip gets its colour from the window background (`SystemBarInsets.kt` copies the action bar's).
- A successful build doesn't mean the app works. After any change to the service, manifest or layout, verify on the device.

## Working with the user

- Work in small steps. For anything non-trivial, discuss the options and give a recommendation **before** implementing, then do it one step at a time so the user can test each step on the phone.
- After each step, explain what changed and why, give testing steps, and suggest the commit.

## Git workflow

- **Agents must not run `git commit` or `git push`.** You may stage files with `git add` or `git rm`. After that, suggest commits for the user to run: the exact `git add` commands plus a commit message.
- Use Conventional Commit prefixes: `feat:`, `fix:`, `build:`, `chore:`, `docs:`, `refactor:`, `perf:`.
- Keep commits small and focused: one feature or fix each, and each one should build.
- **Check what is already staged** (`git status`) before suggesting a commit. Anything staged earlier goes into the next commit, which once folded a `perf:` change into a `feat:` commit by accident.
- **Splitting two changes in the same file:** the `-p`/`-i` flags are interactive and unavailable, so stage an intermediate version of the file directly. Write it with `git hash-object -w --stdin`, stage it with `git update-index --cacheinfo 100644,<hash>,<path>`, and leave the rest of the change unstaged.
- Never stage `local.properties`, `build/`, `.gradle/`, `.kotlin/`, `.idea/`, APK/AAB files, or keystores (all covered by `.gitignore`).
