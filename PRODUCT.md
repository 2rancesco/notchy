# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Inferred from the app's capabilities and README: Android phone owners who want media, notification previews, ongoing activities, and quick controls to stay glanceable while they use other apps.

## Product Purpose

Notchy displays a compact, expandable live island around the phone's front-camera cutout. It surfaces current activity without replacing the Android status bar. Success means people can complete setup, align the island to their device, and understand live information at a glance.

## Positioning

Its distinguishing mechanism is an Android overlay anchored to the front-camera cutout, with device-specific position calibration and compact or expanded activity states.

## Operating Context

People enable Android accessibility and notification access in system settings, return to Notchy, test the island, and tune its position. Later, they encounter the overlay while using other apps and expand or act on it without leaving their current task.

## Capabilities and Constraints

- Android 11 or later; existing Kotlin, Android Views, ViewBinding, and Material 3 implementation.
- Preserve media controls, notification previews, live activities, system moments, quick controls, the shelf, Quick Shot, settings backup, app updates, and device calibration.
- Preserve Android system permission disclosures, system Back behavior, and the status bar.
- Notification and window information stays on-device; camera and Bluetooth access are optional and used only by their features.
- The user wants fast first-run setup and accurate cutout calibration to lead the experience, and is open to reorganizing tabs and settings.
- The requested scope is a visual and navigational redesign, not a change to the app's feature set or privacy behavior.

## Brand Commitments

Keep the product name Notchy and the live-island-around-the-camera mechanism. No other visual identity was supplied as binding.

## Evidence on Hand

Repository README, current Android source and layouts, and the existing signed-release workflow. No external design references or replacement assets were supplied.

## Product Principles

- Get new users from launch to a visible, aligned island with minimal guesswork.
- Make calibration clear and device-specific.
- Keep live information readable without taking attention from the current app.
- Preserve user control over permissions, visibility, and privacy.

## Accessibility & Inclusion

Follow Android's native accessibility, touch-target, text-scaling, dynamic-color, and dark-theme behavior. Verify both themes and enlarged text before shipping.
