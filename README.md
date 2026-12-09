# Notchy

Notchy brings a Dynamic Island–style live pill to Android. It sits around the front-camera cutout and surfaces media, notifications, live activities and quick controls without replacing the Android status bar.

- **Android:** 11 or newer (minSdk 30)
- **Build:** JDK 17+, Android SDK 36 and the included Gradle wrapper
- **Package:** `com.notchy.app`

## Download

[Download the latest APK](https://github.com/2rancesco/notchy/releases/latest/download/notchy.apk) · [Build history](https://github.com/2rancesco/notchy/actions)

The APK is built by the repository's GitHub Actions workflow. The latest release includes a SHA-256 checksum file (`notchy.apk.sha256`) so you can verify the APK. Download it on your phone and open it to install. Android may ask you to allow installs from the browser or file manager you used.

## Install and first-run setup

1. Install and open Notchy.
2. In **Setup**, enable the **Island overlay** accessibility service. Read the disclosure shown by the app before continuing.
3. Enable **Notification access** so Notchy can read media sessions, notification previews and live-activity updates.
4. Tap **Test the island** and **Test message** to check the compact and expanded layouts.
5. Use the **Position** sliders to align the island with your device's camera cutout.

On Android 13 and later, a sideloaded app may need **App info → ⋮ → Allow restricted settings** before Android permits the accessibility or notification-access toggle.

## Settings

The home screen is organised around the settings that are used most often:

- **Show in the island:** enable or disable music and media, notification previews, ongoing activities, charging and system moments.
- **Music player:** when **Music & media** is enabled, its player-specific controls appear directly underneath that switch. Album art, scrim strength, thumbnail, seek bar, waveform, button-bounce animation and paused-player timeout stay beside the option that enables them.
- **Position:** calibrate horizontal and vertical offsets and island size. These controls are the single source of truth for positioning and are not duplicated in the advanced sections.
- **Island apps:** choose allowed and priority apps.
- **Excluded apps:** hide the island while selected apps are in the foreground.
- **Appearance & behaviour:** every advanced control is displayed directly on the home screen in the same Material 3 cards, switches and text styles as Setup, Show and Position. Categories are ordered from appearance and notifications through live activities, controls, gestures, animation and timing. Long-press an option's label to reset it. The Settings backup card saves a JSON file, imports a saved file, or resets custom settings.

Quick Shot's camera and countdown preferences are in **Appearance & behaviour → Quick Shot** on the homepage. The camera permission is requested the first time the feature is used. Photos are saved in `Pictures/Notchy` by default; the folder name can be changed.

## What appears in the island

- **Media:** album art, playback controls, seek progress and waveform.
- **Notifications:** compact app/avatar previews, expanded message cards and optional inline replies / quick replies when supported by the notification. Messages containing a verification code get a one-tap **Copy** button (optionally clearing the clipboard after a delay). The advanced settings have a search box, per-category reset and dim options that depend on a switch that is off.
- **Live activities:** timers, calls, downloads, navigation and progress notifications.
- **System moments:** charging, full charge, low battery, ringer changes and unlock.
- **Quick controls:** flashlight, Quick Shot, screenshot, lock and the drop shelf.
- **Earbuds:** optional Bluetooth connection and battery pop-ups (requires Bluetooth permission).

Message cards show a small live date-and-time line in the upper corner beside the camera-clearance area. Quick Shot countdowns use content-sized compact spacing rather than reserving a second icon-sized area for a single digit.

## Gestures

| Area | Gesture | Result |
|---|---|---|
| Compact island | Tap | Open the related app / notification |
| Compact island | Touch and hold | Expand the current activity |
| Compact music | Swipe left or right | Previous / next track |
| Expanded card | Tap background | Open the related app |
| Expanded card | Swipe up or tap outside | Collapse |
| Notification banner | Swipe up | Dismiss it and advance the queue |
| Empty island | Touch and hold or double tap | Open quick controls and the shelf |
| Empty island | Swipe down | Open the notification shade |
| Shelf item | Tap / long-press and drag / remove | Share / drag into an app / remove |

## Build from source

Requirements: JDK 17+, Android SDK with platform 36 and the usual Android build-tools.

On macOS / Linux:

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows:

```bat
gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

A minified release APK can be built with `./gradlew assembleRelease` (or `gradlew.bat assembleRelease`). The release build uses the local debug signing key so it can be installed for testing; use a private release keystore for a public production release.

## Privacy and permissions

Notchy runs its overlay on-device. Notification access is used for notification and media features. The accessibility service draws the overlay, checks foreground-app and system-window visibility/position information for fullscreen handling, and invokes system actions selected by the user. It does not read text/content inside other apps' windows. Bluetooth and camera permissions are optional and used only by their corresponding features. Notchy does not upload notification content or window information.

## Project structure

| Path | Purpose |
|---|---|
| `MainActivity.kt` | Onboarding, permissions and home-screen settings |
| `HomeSettingsBuilder.kt` / `Tweaks.kt` | Inline homepage controls and JSON settings backup |
| `QuickShotActivity.kt` | Rear/front camera capture and saving |
| `service/NotchyAccessibilityService.kt` | Overlay lifecycle, touch forwarding, quick controls and fullscreen awareness |
| `service/NotchyNotificationListener.kt` | Notification classification, message previews and live activities |
| `service/MediaTracker.kt` | Active media sessions |
| `island/IslandStore.kt` | Chooses which content should be visible |
| `island/IslandView.kt` | Compact / expanded layout, shape animation and touch handling |
| `island/IslandRenderer.kt` | Content-specific compact and expanded views |
| `island/NotchGeometry.kt` | Camera-cutout detection and calibration |

## Developer API

Other apps can publish live activities through the content provider at `content://com.notchy.app.api`:

```kotlin
val api = Uri.parse("content://com.notchy.app.api")
contentResolver.call(api, "start", "order-42", bundleOf(
    "title" to "Pizza on the way",  // required
    "text" to "Out for delivery",
    "compactText" to "12m",         // up to 10 characters
    "progress" to 60,
    "progressMax" to 100,
    "timerEnd" to endTimeMillis,
    "color" to 0xFFFF6B00.toInt(),
    "tapIntent" to pendingIntent,
    "alert" to true,
))
contentResolver.call(api, "update", "order-42", bundleOf("text" to "Almost there"))
contentResolver.call(api, "end", "order-42", null)
```

Each call returns a bundle containing `ok` and, on failure, `error`. Activities are automatically ended after eight hours. Apps targeting Android 11 or later need to declare `<queries><package android:name="com.notchy.app" /></queries>` to access the provider.

## Troubleshooting

- **The island does not appear:** check that the accessibility service is enabled and that Notchy is not excluded or hidden by fullscreen mode.
- **Media controls are missing:** enable **Music & media** and grant Notification access.
- **Notification previews are missing:** enable **Notifications** and grant Notification access; some apps suppress previews or mark content private.
- **The pill does not align with the camera:** adjust the Position sliders on the home screen.
- **The service stops in the background:** some device manufacturers apply aggressive battery restrictions. Allow Notchy to run without battery optimisation where your device provides that option.

## In-app updates

Open **App updates** in Notchy and choose **Check for updates**. Notchy checks the public
`latest` GitHub release, downloads the APK only when you ask, verifies its SHA-256 checksum,
package name, version and signing certificate, then opens Android's normal installer. Android
still asks you to confirm installation; Notchy does not silently install updates.

### One-time release signing setup

Android only accepts an in-place update when the new APK uses the same signing certificate and
a compatible version code. Earlier test APKs were signed with ephemeral CI debug keys, so they
cannot be updated in place by a permanently signed release. Back up Notchy settings JSON,
then install the first APK produced with the permanent release key once. After that, subsequent
releases can be installed from inside Notchy without uninstalling.

Keep the private signing keystore in a safe offline backup and never commit it to this repository.
Add these two repository Actions secrets:

- `NOTCHY_KEYSTORE_BASE64`: Base64 contents of the supplied `notchy-release.jks` file.
- `NOTCHY_KEYSTORE_PASSWORD`: Password supplied with that keystore.

The release workflow publishes the `latest` update only when both secrets are present. Without
them, it creates a test artifact but deliberately does not replace the in-app update release.

## Look and feel

The settings screen follows Google's own app style: Material 3 Expressive, Material You dynamic colour, a large collapsing app bar, and grouped 28dp tonal containers. Text uses Google Sans Flex (Latin subset, weights 400-700), bundled under the SIL Open Font License 1.1 (`licenses/GoogleSansFlex-OFL.txt`). The island overlay itself keeps its own black, iOS-style look.
