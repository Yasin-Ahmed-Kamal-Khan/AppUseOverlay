# Google Play listing and Play Console answers

Text to paste into Play Console. Keep it in step with the app: if features or
permissions change, update this file, the privacy policy (`docs/privacy-policy.md`)
and the Play Console forms together.

## Store listing (Grow → Store presence → Main store listing)

**App name** (max 30): Screen Time Overlay

**Short description** (max 80):

> See how long you've used the app in front of you today, right on top of it.

**Full description** (max 4000):

> Screen Time Overlay puts a small floating timer on top of whatever app you're
> using. It shows how long you've spent in that app today, so you notice the
> minutes adding up while it's happening, not at the end of the week.
>
> FEATURES
> • Live timer for the app on screen, counted from midnight
> • Optional count of how many times you've opened the app today
> • Choose which apps show the overlay: search your apps, select or deselect all,
>   and sort by name, today's usage or the last 7 days
> • Make it yours: opacity, 10 sizes, dark or light theme, and show or hide the
>   app name and times opened, with a live preview
> • Drag it anywhere. It stays clear of the status bar, navigation bar and camera
>   cutout, and keeps its place when you rotate your phone
> • Starts again automatically after your phone restarts
> • Light on battery: it pauses while the screen is off
>
> PRIVATE BY DESIGN
> The app has no internet access, no ads, no analytics and no account. Your usage
> information is read from Android on your phone and never leaves it.
>
> PERMISSIONS
> • Display over other apps: to show the overlay
> • Usage access: to read how long each app has been used
> Both are granted in Android's settings, and the app walks you through it.

**App category:** Productivity
**Contact email:** yasinakkhan04@gmail.com
**Privacy policy URL:** https://yasin-ahmed-kamal-khan.github.io/AppUseOverlay/privacy-policy.html

### Graphics
- App icon: `icon-512.png` (512 × 512, 32-bit PNG)
- Feature graphic: `feature-graphic.png` (1024 × 500)
- Phone screenshots: `screenshots/1-overlay.png`, `2-main.png`, `3-settings.png`
  (1080 × 1920). Play allows 2–8 and rejects images more than twice as tall as
  they are wide, so a full phone screenshot (e.g. 1080 × 2340) doesn't fit as is:
  they're cropped below the status bar (which also hides notifications and the
  clock) and framed on the app's blue (#1565C0) with a caption (Noto Sans Bold).
  Only show neutral apps (e.g. Calculator) and no personal details.

The icon and feature graphic come from `art/make-icons.sh`; the screenshots are
taken by hand over adb.

## App content (Policy → App content)

| Form | Answer |
|---|---|
| Privacy policy | URL above |
| Ads | No, the app doesn't contain ads |
| App access | All functionality is available without special access (no login) |
| Content rating | Questionnaire: category "All other app types"; answer No to everything (no violence, user content, sharing location, purchases, etc.) |
| Target audience | 13 and over (selecting under-13 ages brings in the Families policy) |
| News app | No |
| Health apps | None of the health features apply |
| Government app | No |
| Financial features | None |
| Data safety | See below |
| Foreground service permissions | See below |

### Data safety
- Does your app collect or share any of the required user data types? **No.**
  (The app has no internet permission, so nothing leaves the device. Data
  processed only on the device doesn't count as "collected". Android's own
  backup of app settings is handled by the system, not the app.)
- That ends the form: no data types, encryption or deletion questions follow.

### Foreground service permissions
Type: **Special use**

Description:

> The app shows a small floating overlay on top of other apps with how long the
> app currently on screen has been used today. The overlay is a window owned by a
> foreground service, which must keep running while the user uses other apps,
> checking once a second (only while the screen is on) which app is in the
> foreground and updating the overlay's timer. The user starts and stops it from
> the app, and the ongoing notification shows that it is running. None of the
> standard foreground service types fits a user-visible overlay of this kind,
> and the work can't be deferred or scheduled, as the overlay must update live.

Video: a short screen recording showing the app being started, the overlay
appearing on top of other apps and its timer counting up, and the notification.
Upload it to YouTube as **unlisted** (or similar) and paste the link.

## Release notes (first release)

> First release: a floating overlay showing how long you've used the current
> app today.
