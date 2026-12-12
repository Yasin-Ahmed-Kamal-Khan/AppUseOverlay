# AGENTS.md

Guidance for AI coding agents working in this repository.

## Project

**UsageTracker** (`com.overlaytracker`) is an Android app that draws a small floating
overlay over whatever app is in the foreground. The overlay shows how long that app
has been used today (counted from midnight), using `UsageStatsManager`.

- Language: Kotlin, with XML views (no Compose)
- `minSdk` 26, `targetSdk`/`compileSdk` 34
- Gradle 9.7.1, AGP 9.4.1 with built-in Kotlin (2.2.10, no separate Kotlin plugin), daemon on JDK 21 (see `gradle/gradle-daemon-jvm.properties`)
- There are no automated tests yet
- The build should have zero warnings; keep it that way (check with `./gradlew assembleDebug --warning-mode=all`)

## Layout

All source files are in `app/src/main/java/com/overlaytracker/`:

| File | Role |
|---|---|
| `MainActivity.kt` | Permission status, grant buttons, start/stop tracker |
| `OverlayService.kt` | Foreground service that owns the overlay window: dragging, the 1 s tick, and the notification |
| `AppUsageTracker.kt` | Finds the foreground app and adds up today's usage from `UsageEvents` |
| `OverlaySettings.kt` | `OverlayConfig` data class, persisted in SharedPreferences |
| `SettingsActivity.kt` | Opacity, size, theme and app-name settings; sends `ACTION_SETTINGS_CHANGED` |
| `BootReceiver.kt` | Restarts the service after a reboot if both permissions are granted |

- The overlay layout is `app/src/main/res/layout/overlay_view.xml`.
- The tick refreshes from `UsageStatsManager` every 30 s or when the foreground app changes. In between, it counts up locally.

## Build and run

```bash
./gradlew assembleDebug                                   # build
adb install -r app/build/outputs/apk/debug/app-debug.apk  # install, keeping data and permissions
adb logcat -d | grep -iE 'overlaytracker|FATAL|AndroidRuntime'  # check for crashes
```

- A physical phone is usually connected over adb.
- `OverlayService` is not exported, so `adb shell am start-foreground-service` is rejected. The service has to be started from the app's "Start Tracker" button.
- Never uninstall the app from the device without asking. Uninstalling wipes its granted permissions and settings.

## Android pitfalls (these have caused breakages before)

- **Foreground service type:** the manifest declares `foregroundServiceType="specialUse"` together with the `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` property. The type passed to `startForeground()` must match it; a mismatch crashes the service. Don't switch back to `dataSync`: on Android 15+ it is limited to about 6 h a day and can't start from `BOOT_COMPLETED`.
- **Manifest component names** must match the real class names. Watch for placeholders pasted from docs or snippets, such as `.YourServiceName`.
- **Layout and code must agree on view types.** If a view's class changes in XML, update every `findViewById<T>` that refers to it, or the app throws a `ClassCastException` at runtime.
- **Permissions:** the app needs `SYSTEM_ALERT_WINDOW` (overlay) and `PACKAGE_USAGE_STATS` (usage access). The user grants both from system settings, not through runtime prompts.
- A successful build doesn't mean the app works. After any change to the service, manifest or layout, verify on the device.

## Git workflow

- **Agents must not run `git commit` or `git push`.** You may stage files with `git add` or `git rm`. After that, suggest commits for the user to run: the exact `git add` commands plus a commit message.
- Use Conventional Commit prefixes: `feat:`, `fix:`, `build:`, `chore:`, `docs:`, `refactor:`.
- Keep commits small and focused: one feature or fix each, and each one should build.
- Never stage `local.properties`, `build/`, `.gradle/`, `.kotlin/`, `.idea/`, APK/AAB files, or keystores (all covered by `.gitignore`).
