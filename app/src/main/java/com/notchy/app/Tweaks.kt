package com.notchy.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Every customisable value in one place: homepage controls are generated from [defs], and
 * the island reads the live values through [b], [f], [i], [ms] and [s]. Every default equals
 * Notchy's original behaviour, so nothing changes until the user edits something.
 */
object Tweaks {

    enum class Kind { SWITCH, SLIDER, COLOR, CHOICE, TEXT }

    class Def(
        val key: String,
        val kind: Kind,
        val group: String,
        val title: String,
        val default: Any,
        val min: Float = 0f,
        val max: Float = 1f,
        val step: Float = 1f,
        val unit: String = "",
        val options: List<String> = emptyList(),
        /** False for settings shared with the position calibration: "Reset all" leaves them. */
        val inReset: Boolean = true,
    )

    private fun sw(key: String, group: String, title: String, default: Boolean) =
        Def(key, Kind.SWITCH, group, title, default)

    private fun sl(key: String, group: String, title: String, default: Float, min: Float, max: Float, step: Float, unit: String = "", inReset: Boolean = true) =
        Def(key, Kind.SLIDER, group, title, default, min, max, step, unit, inReset = inReset)

    private fun col(key: String, group: String, title: String, default: Int) =
        Def(key, Kind.COLOR, group, title, default)

    private fun ch(key: String, group: String, title: String, default: Int, options: List<String>) =
        Def(key, Kind.CHOICE, group, title, default, options = options)

    private fun tx(key: String, group: String, title: String, default: String) =
        Def(key, Kind.TEXT, group, title, default)

    private const val LOOK = "Appearance"
    private const val SHAPE = "Island size"
    private const val NOTIFICATIONS = "Notifications"
    private const val POPUP = NOTIFICATIONS
    private const val LAYOUT = NOTIFICATIONS
    private const val OUTLINE = LOOK
    private const val LIVE = "Live updates"
    private const val MUSIC = "Music & media"
    private const val CONTROLS = "Quick actions"
    private const val SHOT = "Camera"
    private const val ANIM = "Motion & feedback"
    private const val TIMING = "Display timing"
    private const val GESTURES = "Gestures"
    private const val POSITION = "Position & size"

    val defs: List<Def> = listOf(
        // --- Look ---
        ch("island_fill_mode", LOOK, "Background style", 0, listOf("iOS black", "Soft activity tint", "Custom colour")),
        col("island_color", LOOK, "Background colour", 0xFF000000.toInt()),
        sl("island_opacity", LOOK, "Background opacity", 100f, 0f, 100f, 1f, "%"),
        ch("keyline_mode", OUTLINE, "Border style", 0, listOf("Auto (dark mode only)", "Always, content colour", "Off", "Always, custom colour")),
        col("keyline_color", OUTLINE, "Border colour", 0xFFFFFFFF.toInt()),
        sl("keyline_width", OUTLINE, "Border thickness", 1f, 0.5f, 4f, 0.5f, " dp"),
        sl("keyline_opacity", OUTLINE, "Border opacity", 110f, 0f, 255f, 5f),
        sl("corner_radius", LOOK, "Corner radius", 40f, 10f, 60f, 1f, " dp"),
        sl("expanded_margin", LOOK, "Card inner spacing", 18f, 6f, 28f, 1f, " dp"),
        sl("expanded_width", LOOK, "Expanded card width", 420f, 240f, 520f, 10f, " dp"),
        sl("text_scale", LOOK, "Text size", 100f, 60f, 180f, 5f, "%"),
        col("text_primary", LOOK, "Main text colour", 0xFFFFFFFF.toInt()),
        col("text_secondary", LOOK, "Secondary text colour", 0xA6FFFFFF.toInt()),

        // --- Compact shape and spacing ---
        sl("compact_height_scale", SHAPE, "Pill height", 100f, 80f, 140f, 2f, "%"),
        sl("compact_icon_scale", SHAPE, "Icon size", 100f, 75f, 130f, 5f, "%"),
        sl("camera_spacing", SHAPE, "Camera gap", 4f, 0f, 12f, 1f, " dp"),

        // --- Notifications: all preview, privacy, reply and timing options live together. ---
        sw("show_notifications", NOTIFICATIONS, "Show notification previews", true),
        sw("hide_content_locked", NOTIFICATIONS, "Hide sensitive content when locked", false),
        sl("peek_width", NOTIFICATIONS, "Notification card width", 280f, 200f, 420f, 10f, " dp"),
        sw("peek_title", NOTIFICATIONS, "Show sender or app title", true),
        sw("peek_text", NOTIFICATIONS, "Show message content", true),
        sl("peek_lines", NOTIFICATIONS, "Maximum message lines", 1f, 1f, 4f, 1f),
        sw("peek_avatar", NOTIFICATIONS, "Show profile or app icon", true),
        sl("peek_icon_dp", NOTIFICATIONS, "Icon size", 34f, 20f, 56f, 2f, " dp"),
        sw("peek_badge", NOTIFICATIONS, "Show notification count", true),
        sw("peek_context_source", NOTIFICATIONS, "Show left corner information", true),
        sw("peek_context_time", NOTIFICATIONS, "Show date and time", true),
        ch("peek_corner_style", NOTIFICATIONS, "Left corner information", 1, listOf("App name", "App + notification type", "Notification type only")),
        sl("peek_corner_text_size", NOTIFICATIONS, "Corner text size", 9f, 8f, 12f, 0.5f, " sp"),
        sw("peek_copy_code", NOTIFICATIONS, "Offer to copy verification codes", true),
        sl("peek_code_clear_s", NOTIFICATIONS, "Clear copied code after", 0f, 0f, 120f, 10f, " s"),
        sw("peek_reply", NOTIFICATIONS, "Show inline reply and suggestions", false),
        sl("peek_s", NOTIFICATIONS, "Expanded notification duration", 4.5f, 1f, 15f, 0.5f, " s"),
        sl("compact_peek_s", NOTIFICATIONS, "Compact notification duration", 2.5f, 1f, 8f, 0.5f, " s"),
        sl("queued_peek_s", NOTIFICATIONS, "Time per queued notification", 2.2f, 1f, 6f, 0.2f, " s"),

        // --- Live activities ---
        sw("show_ongoing", LIVE, "Show live activities", true),
        sw("show_downloads", LIVE, "Show download progress", false),
        sw("battery_full_alert", LIVE, "Show fully charged alert", true),
        sl("low_battery_level", LIVE, "Low battery warning threshold", 20f, 15f, 40f, 5f, "%"),

        // --- Music player ---
        sw("media_artwork", MUSIC, "Show album artwork", true),
        sw("media_progress", MUSIC, "Show track progress and time", true),
        sl("media_grace", MUSIC, "Keep paused music visible for", 2f, 0f, 10f, 1f, " min"),

        // --- Quick controls ---
        sw("ctl_torch", CONTROLS, "Flashlight", true),
        sw("ctl_quickshot", CONTROLS, "Quick photo", true),
        sw("ctl_screenshot", CONTROLS, "Screenshot", true),
        sw("ctl_lock", CONTROLS, "Lock screen", true),
        sw("ctl_timer", CONTROLS, "Timer", true),
        sw("ctl_stopwatch", CONTROLS, "Stopwatch", true),
        sl("timer_default_min", CONTROLS, "Default timer duration", 5f, 1f, 120f, 1f, " min"),
        sl("controls_s", CONTROLS, "Close controls after", 6f, 2f, 20f, 1f, " s"),

        // --- Quick shot ---
        sl("qs_delay", SHOT, "Photo countdown", 3f, 0f, 10f, 1f, " s"),
        sw("qs_sound", SHOT, "Play shutter sound", true),
        sw("qs_front", SHOT, "Use front camera", false),
        sl("qs_quality", SHOT, "Photo quality", 95f, 50f, 100f, 5f, "%"),
        sl("qs_warmup", SHOT, "Camera focus time", 900f, 200f, 3000f, 100f, " ms"),
        sl("qs_max_mp", SHOT, "Maximum photo size", 16f, 2f, 50f, 2f, " MP"),
        tx("qs_folder", SHOT, "Save photos in folder", "Notchy"),

        // --- Animation & feedback ---
        sl("anim_speed", ANIM, "Animation speed", 100f, 40f, 250f, 10f, "%"),
        sl("anim_bounce", ANIM, "Expansion bounce", 0.82f, 0.2f, 1f, 0.02f),
        sw("animate_ringer", ANIM, "Animate Ring mode", true),
        sw("animate_vibrate", ANIM, "Animate Vibrate mode", true),
        sw("animate_silent", ANIM, "Animate Silent mode", true),
        sw("animate_unlock", ANIM, "Animate unlock", true),
        sl("status_anim_speed", ANIM, "Status animation speed", 100f, 50f, 200f, 10f, "%"),
        sw("haptics", ANIM, "Touch vibration", true),

        // --- Timing ---
        sl("autocollapse_s", TIMING, "Expanded card duration", 6f, 2f, 30f, 1f, " s"),
        sl("alert_s", TIMING, "Live activity alert duration", 4f, 1f, 15f, 1f, " s"),
        sl("device_s", TIMING, "Headphone alert duration", 3.5f, 1f, 10f, 0.5f, " s"),
        sl("charging_s", TIMING, "Charging alert duration", 3f, 1f, 10f, 0.5f, " s"),
        sl("status_s", TIMING, "Ringer status duration", 2f, 1f, 8f, 0.5f, " s"),
        sl("unlock_s", TIMING, "Unlock animation duration", 1.4f, 0.5f, 5f, 0.1f, " s"),
        sl("battery_alert_s", TIMING, "Battery alert duration", 4f, 1f, 10f, 0.5f, " s"),

        // --- Gestures ---
        sw("gesture_tap", GESTURES, "Tap opens the source app", true),
        sw("gesture_long_press", GESTURES, "Touch and hold to expand", true),
        sw("gesture_double_tap", GESTURES, "Double tap opens quick actions", true),
        sw("gesture_swipe_up", GESTURES, "Swipe up to dismiss or collapse", true),
        sw("gesture_swipe_down", GESTURES, "Swipe down to expand", true),
        sw("gesture_media_swipe", GESTURES, "Swipe sideways to change tracks", true),
        sw("gesture_idle_controls", GESTURES, "Open quick actions when the island is empty", true),
        sw("gesture_idle_shade", GESTURES, "Swipe down on the empty island to open notifications", true),

        // --- Position & size (shared with the calibration sliders) ---
        sl("size_scale", POSITION, "Island size", 1f, 0.5f, 2f, 0.05f, "x", inReset = false),
        sl("offset_x_dp", POSITION, "Horizontal offset", 0f, -60f, 60f, 1f, " dp", inReset = false),
        sl("offset_y_dp", POSITION, "Vertical offset", 0f, -30f, 30f, 1f, " dp", inReset = false),
    )

    private val byKey = defs.associateBy { it.key }

    private var sp: SharedPreferences? = null
    @Volatile private var cache: Map<String, Any?> = emptyMap()

    // Held in a field: SharedPreferences only keeps weak references to listeners.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> reload() }

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences("notchy", Context.MODE_PRIVATE)
        sp = prefs
        // The old layout toggle is intentionally retired. New installs and upgrades use the
        // camera-safe layout by default, with no user-facing switch to turn it back on.
        prefs.edit().remove("style_ios").apply()
        prefs.registerOnSharedPreferenceChangeListener(listener)
        reload()
    }

    fun reload() {
        cache = runCatching { sp?.all.orEmpty().toMap() }.getOrDefault(emptyMap())
    }

    // --- Reading -----------------------------------------------------------------------------

    fun b(key: String): Boolean = (cache[key] as? Boolean) ?: (byKey[key]?.default as? Boolean) ?: false

    fun f(key: String): Float = (cache[key] as? Number)?.toFloat() ?: (byKey[key]?.default as? Number)?.toFloat() ?: 0f

    fun i(key: String): Int = (cache[key] as? Number)?.toInt() ?: (byKey[key]?.default as? Number)?.toInt() ?: 0

    /** A duration setting in seconds, as milliseconds. */
    fun ms(key: String): Long = (f(key) * 1000f).toLong()

    fun s(key: String): String = (cache[key] as? String) ?: (byKey[key]?.default as? String) ?: ""

    // --- Writing -----------------------------------------------------------------------------

    fun put(key: String, value: Any) {
        val e = sp?.edit() ?: return
        when (value) {
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            is Float -> e.putFloat(key, value)
            is String -> e.putString(key, value)
            else -> return
        }
        e.apply()
    }

    fun reset(key: String) {
        sp?.edit()?.remove(key)?.apply()
    }

    fun resetAll() {
        val e = sp?.edit() ?: return
        defs.filter { it.inReset }.forEach { e.remove(it.key) }
        e.apply()
    }

    // --- JSON backup -------------------------------------------------------------------------

    /** Only the values the user changed, as JSON. */
    fun exportJson(): String {
        val json = JSONObject()
        val all = sp?.all.orEmpty()
        defs.forEach { d ->
            val v = all[d.key] ?: return@forEach
            when (v) {
                is Boolean, is Int, is String -> json.put(d.key, v)
                is Float -> json.put(d.key, v.toDouble())
            }
        }
        return json.toString(2)
    }

    /** Applies settings from [text]; returns how many were applied, or -1 if it isn't valid. */
    fun importJson(text: String): Int {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return -1
        var count = 0
        defs.forEach { d ->
            if (!json.has(d.key)) return@forEach
            runCatching {
                when (d.kind) {
                    Kind.SWITCH -> put(d.key, json.getBoolean(d.key))
                    Kind.SLIDER -> put(d.key, json.getDouble(d.key).toFloat().coerceIn(d.min, d.max))
                    Kind.COLOR -> put(d.key, json.getLong(d.key).toInt())
                    Kind.CHOICE -> put(d.key, json.getInt(d.key).coerceIn(0, d.options.size - 1))
                    Kind.TEXT -> put(d.key, json.getString(d.key))
                }
                count++
            }
        }
        return count
    }
}