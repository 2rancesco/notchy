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

## Media card crash fix
- Opening the music card crashed because `MediaCard` looked up `R.id.content`, which `island_expanded_media.xml` doesn't contain (the id only exists in other layouts, so it compiled but returned null at runtime). The unused lookup was removed and every other view id used by the four expanded cards was checked against its layout.

## New
- Music player: skip buttons nudge in their direction with a springy return, the play button squishes while pressed, with haptics (setting: "Bouncy press animation on player buttons").
- Notifications: one-tap **Copy** button for verification codes (English/Italian keywords, 4-8 digits, marked as sensitive for the clipboard on Android 13+) (setting: "Show a Copy button when a message contains a verification code").

## Settings overhaul
- **Search box** at the top of the advanced settings: matching categories open, everything else hides.
- **Categories stay open** while you change a setting (before, any colour/choice/reset change collapsed everything).
- **Reset this category** button at the bottom of every category (long-press a single setting still resets just that one).
- **Dependent options dim** when the switch they need is off (cover darkening / small cover need "Album cover as background", avatar size needs "Show avatar", corner style needs "app and message information").
- **Clearer groups:** "Outline" and "Pop-up layout" split out of Appearance and Notifications; all pop-up/chip durations moved into Timing.
- Any setting whose group isn't in the ordered list now still appears (at the end) instead of silently disappearing.
- **New:** "First low battery warning at" (15-40%, critical stays at 10%), "Show Battery charged" switch, "Clear a copied code from the clipboard after" (0 = never). The copy button also pops when tapped.
