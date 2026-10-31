# Notchy

A Dynamic Island–style live pill around the punch-hole camera on Android.

**MVP features:** media (art, waveform, controls, seek), notification peeks, live activities
(timers, downloads, navigation, calls), charging, auto-hide in fullscreen and excluded apps,
and calibration.

Requires Android 11+ (minSdk 30).

## Download

**[⬇ Download the latest APK](https://github.com/anishumar/notchy/releases/latest/download/notchy.apk)**

Every push to `main` rebuilds it (see [Actions](https://github.com/anishumar/notchy/actions)). Open the file on your phone to install. You may need to allow installs from your browser or file manager.

## Build & install

```sh
./gradlew assembleDebug                 # needs JDK 17+ and the Android SDK (local.properties)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`./gradlew assembleRelease` builds a minified APK, signed with the debug key so it installs for testing.

## First run

1. Open Notchy and tap **Enable** next to *Island overlay*, then turn on *Notchy island* in Accessibility settings.
2. Tap **Enable** next to *Notification access*.
3. Tap **Test the island**.
4. Use the **Position** sliders until the pill wraps your camera.

If a toggle is greyed out (Android 13+ blocks sideloaded apps from these permissions): go to
App info → ⋮ → **Allow restricted settings**, then try again.

## Gestures

These follow Apple's Live Activity guidelines.

| Where | Gesture | Result |
|---|---|---|
| Compact / bubble | Tap | Open the app at the related screen |
| Compact / bubble | Touch and hold (or swipe down) | Expand |
| Compact music | Swipe left / right | Next / previous track |
| Expanded | Tap background | Open the app |
| Expanded | Swipe up / tap outside | Collapse |
| Notification chip or banner | Tap | Open the notification |
| Notification banner | Swipe up | Clear it and any queued behind it |
| Empty island | Touch and hold, or double tap | Quick controls and the drop shelf |
| Compact island | Double tap | Quick controls and the drop shelf |
| Shelf item | Tap / long-press and drag / × | Share it / drag it into an app / remove it |
| Empty island | Swipe down | Open the notification shade |

## Live Activity behaviour (after Apple's HIG)

- **Compact:** leading and trailing views hug the camera. The pill is only as wide as its content, with balanced sides. Apps show their monochrome logo mark (the notification icon) tinted in their colour, not the full app icon.
- **Minimal:** with two activities (e.g. music and a timer), the first stays attached on the leading side and the second detaches into a bubble with live content (a countdown, a progress ring).
- **Expanded:** wraps around the camera. Side elements sit beside it, the middle column starts just below it, and corner elements use radius − margin to stay concentric.
- **Alerts:** an alerting update to an ongoing activity expands the island for 4 s. This doesn't happen when Android shows its own pop-up for it.
- **Actions:** up to two of the notification's own actions appear as buttons (calls: Decline red, Answer green). Inline-reply actions are left out.
- **Content-replace transitions:** track changes fade and slide the title and art instead of swapping.
- **Privacy:** on the lock screen, peeks follow each notification's visibility and the system "sensitive content" setting. An optional "Hide notification content when locked" toggle is in settings.
- **Status bar awareness:** the accessibility service reads the *positions* of status bar icons, never their text, and only from system UI. It re-checks every 2 s while the island shows something. The compact island then steps through: balanced → unbalanced → shortened units ("31 mins" → "31m") and smaller type → both views on the camera's left → logo only. A second activity's bubble goes right if there's room, otherwise left (over notification icons rather than the clock or signal).
- **Reply from the island:** message banners show up to three quick replies (the app's own choices, then Android's smart replies) and a reply button. The reply goes back through the notification's own inline-reply action. While you type, the drawing window takes keyboard focus. There's no reply while the phone is locked.
- **Stacking:** a new notification from the app already peeking replaces the banner with a count ("3 new"). Others queue behind it with a "+N more" badge, and each one shows for at least 2.2 s.
- **Navigation:** for `CATEGORY_NAVIGATION` notifications (Google Maps etc.), the large icon (maneuver arrow) and the distance from the title or text become the compact view. Expanded shows the instruction and ETA.
- **Quick controls:** flashlight (CameraManager torch), Focus (Do Not Disturb, via the notification listener's `requestInterruptionFilter`, so no extra permission), screenshot and lock (accessibility global actions).
- **Earbuds:** with the optional `BLUETOOTH_CONNECT` permission, audio devices connecting show name and battery (from the `BATTERY_LEVEL_CHANGED` broadcast).
- **Drop shelf:** a stash of text, images and files under the quick controls (up to 12, kept until removed).
  - **Adding:** "Notchy shelf" in any app's Share menu, or drag text onto the island. Android only grants drop permissions to activities, so photos and files dragged in from other apps can't be read; use Share for those.
  - **Using items:** tap to share, or long-press to drag out (`DRAG_FLAG_GLOBAL` with a FileProvider URI).
- **Landscape:** Apple's limited-width presentation. A capsule is rounded around the camera on the side edge, with the leading view below it. Expanded cards and banners show at the top centre.
- **Island apps:** choose which apps may use the island, and which take priority over others.
- **Key line:** in dark mode, a thin outline in the content's colour.
- **Android 16 Live Updates:** promoted notifications count as live activities, even without progress or a timer. Their short critical text (e.g. Swiggy's "40 mins") fills the compact and minimal views, and `ProgressStyle` progress drives the progress bar and ring.
- **System moments:** ringer mode (Ring / Vibrate / Silent in red), a padlock that springs open on unlock, "Charged" once per charge, and low-battery warnings at 20% (orange) and 10% (red). Each has a toggle in settings.
- **No duplicate pop-ups:** notifications that Android pops up itself get a small chip (logo and dot) instead of a second banner.

## How it works

| File | Role |
|---|---|
| `service/NotchyAccessibilityService.kt` | Hosts the overlay, using the only window type a third-party app can draw above the status bar with. The island draws in a fixed, non-touchable window, because moving a window mid-animation makes it jump. A separate invisible window follows the island to catch touches, so the rest of the status bar stays usable. |
| `service/NotchyNotificationListener.kt` | Classifies notifications into peeks and ongoing "live activities". |
| `service/MediaTracker.kt` | Follows media sessions (needs notification access). |
| `island/IslandStore.kt` | Picks what to show: transient peek/charging > playing media > live activity > recently paused media. |
| `island/IslandView.kt` | The pill: spring morphing, drawing, gestures. Lays out in screen coordinates; the window is just a viewport. |
| `island/IslandRenderer.kt` | Compact slots and expanded cards for each content type. |
| `island/NotchGeometry.kt` | Locates the camera from `DisplayCutout` and applies calibration. |

## Developer API

Other apps can run their own live activities on the island, like ActivityKit:

```kotlin
val api = Uri.parse("content://com.notchy.app.api")
contentResolver.call(api, "start", "order-42", bundleOf(
    "title" to "Pizza on the way",          // required
    "text" to "Out for delivery",
    "compactText" to "12m",                 // ≤ 10 chars, shown in the compact island
    "progress" to 60, "progressMax" to 100, // or "indeterminate" to true
    "timerEnd" to endTimeMillis,            // count down to (or "timerStart" to count up from)
    "color" to 0xFFFF6B00.toInt(),
    "icon" to Icon.createWithBitmap(logo),  // tinted with color unless "tintIcon" to false
    "tapIntent" to pendingIntent,
    "alert" to true,                        // briefly show the expanded view
))
contentResolver.call(api, "update", "order-42", bundleOf(/* same keys */))
contentResolver.call(api, "end", "order-42", null)
```

Each call returns a bundle with `ok`, and `error` on failure. The caller is identified by the provider, so the user's Island apps settings apply. Activities end automatically after 8 hours. Apps targeting Android 11+ need `<queries><package android:name="com.notchy.app" /></queries>` to reach the provider. From a shell:
`adb shell 'content call --uri content://com.notchy.app.api --method start --arg demo --extra "title:s:Hello" --extra "compactText:s:5m"'`.

## Known limitations

- Fullscreen detection watches the status bar in the accessibility window list. The overlay's own insets can't be used: Android strips status bar insets from windows layered above it. This is why the service declares `canRetrieveWindowContent`. It reads window bounds only, never node content.
- On some devices `DisplayCutout.boundingRects` doesn't match the hole (the Nothing CMF Phone 1 reports half of it), so the camera is located from `getCutoutPath()` on Android 12+.
- If the user assigns Notchy to the accessibility button/shortcut, tapping that shortcut turns the service off.
- Debug builds include test screens:
  - `adb shell am start -n com.notchy.app/.FullscreenTestActivity`: immersive screen for testing fullscreen hiding.
  - `adb shell am start -n com.notchy.app/.DragTestActivity`: drag-and-drop playground for the shelf.
  - `adb shell am start -n com.notchy.app/.LiveActivityTestActivity --es op start|alert|ride|nav|chat|stop`: a fake countdown live activity with Pause/Stop actions; `ride`, an Android 16 Live Update with progress and short critical text; `nav`, a Maps-style navigation notification; `chat`, a message with an inline-reply action (replies are logged under `NotchyTest`). Needs `POST_NOTIFICATIONS`, which is requested in debug builds only.
- OEM battery savers (Samsung, Xiaomi, …) may kill the services. Users may need to exempt the app.
- Live activities only appear for ongoing notifications with progress, a chronometer, or a call/navigation/progress category.
