# Update summary

## Theme consistency
- Rebuilt generated settings cards using the same `Widget.Material3.CardView.Filled` style as the existing homepage sections.
- Reused the homepage `SettingSwitch` style and Material 3 tonal action buttons.
- Applied the app theme's text appearances and `colorOnSurfaceVariant` / outline theme attributes rather than hard-coded black, white and grey text styling.
- Kept card padding, radius, vertical spacing and typography aligned with the existing Setup, Show, Position and app cards.

## Settings category order
1. Appearance
2. Notifications
3. Live activities
4. Quick controls
5. Quick Shot
6. Gestures
7. Animation & feedback
8. Timing

Music player options remain directly beneath the Music & media switch. Existing homepage controls for visibility, position, app allow/priority and exclusions remain the single source of truth.

## Settings backup
- Removed Presets entirely from the UI and settings model.
- Replaced clipboard copy/paste actions with **Save settings** and **Import settings** using Android's document picker and a JSON file.
- Kept **Reset settings** with a confirmation step. Position calibration remains separate and can still be reset in the Position section.
- Removed the obsolete CustomizeActivity registration and source file.

## Documentation
- Updated the README and project structure to match the final homepage settings layout.
