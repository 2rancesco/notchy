# Update summary

This update is published on the `feat/settings-and-island-polish` feature branch.

## Settings and navigation
- Moved **Customize everything** into a dedicated **General settings** card on the home screen.
- Removed the duplicate Position & size controls from the advanced customisation page; the home-screen Position sliders remain the single place to calibrate the island.
- Added a **Music player** subsection directly under the **Music & media** switch. It opens only the media-specific controls, keeping the player options next to the setting that enables them.
- General customisation excludes the Music player subsection, so the same player controls are not presented in two places.

## Island layout and visual fixes
- Quick Shot countdown status now keeps the natural width of its camera icon and countdown digit instead of balancing both sides to an unnecessarily wide capsule.
- Message cards now use the camera-clearance space for a live date-and-time label. The clock follows the device's locale and 12/24-hour preference.

## Documentation
- Replaced the README with current project information, setup steps, settings navigation, permissions, build instructions, project structure, API usage and troubleshooting.
- Added this update summary for the feature branch.

## Verification
- Source changes were checked against the existing view-binding IDs, settings keys, layouts and project structure.
- An Android Gradle build has not been run in this editing environment. Run `gradlew.bat assembleDebug` on Windows or `./gradlew assembleDebug` on macOS/Linux with JDK 17 and Android SDK 36 installed before publishing a release APK.
