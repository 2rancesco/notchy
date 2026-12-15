# Design direction

## Product goal

Help Android users enable Notchy and align it to their camera cutout quickly, then make live events easy to scan and settings easy to find.

## Visual system

Use native Material 3 surfaces, controls, typography, and dynamic color. The app palette uses a clear blue route accent, green for ready states, and amber for attention. Light and dark themes carry the same roles. Panels use compact rounded corners; event previews use a full-width list.

## Information architecture

- **Setup:** island status, required access, optional feature permissions, cutout calibration and app updates.
- **Island:** choose event visibility and behavior.
- **Live:** run event previews on the actual overlay.
- **Settings:** grouped controls for look and fit, live events, quick actions, behavior, and app utilities.

## Interaction rules

Preserve Android system permission flows and Back behavior. Keep the existing calibration controls and saved values; surface them earlier. Make required access distinct from optional camera and Bluetooth access. Keep the live overlay anchored to the device cutout and preserve user-set appearance and geometry.

## Accessibility

Use Android text scaling, native switch and slider behavior, accessible names, and touch targets. Verify light and dark themes, enlarged text, narrow phones, and expanded screens before release.

## Current review limits

The design context launcher refused an unverified engine download, so this direction was recorded manually. No Android emulator or device was available for native screenshots. No raster assets were changed.
