package com.notchy.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Every customisable value in one place: the Customize screen is generated from [defs], and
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

    private const val LOOK = "Look"
    private const val POPUP = "Notification pop-up"
    private const val LIVE = "Live activities"
    private const val MUSIC = "Music player"
    private const val CONTROLS = "Quick controls"
    private const val SHOT = "Quick shot"
    private const val ANIM = "Animation & feedback"
    private const val TIMING = "Timing"
    private const val GESTURES = "Gestures"
    private const val POSITION = "Position & size"

    val defs: List<Def> = listOf(
        // --- Look ---
        sw("style_ios", LOOK, "iOS look (black space for the camera, content below it)", true),
        col("island_color", LOOK, "Island colour", 0xFF000000.toInt()),
        sl("island_opacity", LOOK, "Island opacity", 100f, 0f, 100f, 1f, "%"),
        ch("keyline_mode", LOOK, "Outline (key line)", 0, listOf("Auto (dark mode only)", "Always, content colour", "Off", "Always, custom colour")),
        col("keyline_color", LOOK, "Outline custom colour", 0xFFFFFFFF.toInt()),
        sl("keyline_width", LOOK, "Outline width", 1f, 0.5f, 4f, 0.5f, " dp"),
        sl("keyline_opacity", LOOK, "Outline strength", 110f, 0f, 255f, 5f),
        sl("corner_radius", LOOK, "Corner roundness", 40f, 10f, 60f, 1f, " dp"),
        sl("expanded_margin", LOOK, "Inner padding of cards", 18f, 6f, 28f, 1f, " dp"),
        sl("expanded_width", LOOK, "Max width of cards", 420f, 240f, 520f, 10f, " dp"),
        sl("text_scale", LOOK, "Text size", 100f, 60f, 180f, 5f, "%"),
        col("text_primary", LOOK, "Main text colour", 0xFFFFFFFF.toInt()),
        col("text_secondary", LOOK, "Secondary text colour", 0xA6FFFFFF.toInt()),

        // --- Notification pop-up ---
        sl("peek_width", POPUP, "Pop-up width", 280f, 200f, 420f, 10f, " dp"),
        sl("peek_lines", POPUP, "Lines of message text", 1f, 1f, 4f, 1f),
        sw("peek_avatar", POPUP, "Show avatar / app icon", true),
        sl("peek_icon_dp", POPUP, "Avatar size", 34f, 20f, 56f, 2f, " dp"),
        sw("peek_badge", POPUP, "Show \"3 new\" / \"+2 more\" badge", true),
        sw("peek_reply", POPUP, "Show reply button and quick replies", false),
        sl("peek_s", POPUP, "How long a pop-up stays", 4.5f, 1f, 15f, 0.5f, " s"),
        sl("compact_peek_s", POPUP, "How long a small chip stays", 2.5f, 1f, 8f, 0.5f, " s"),
        sl("queued_peek_s", POPUP, "Minimum time per pop-up when several wait", 2.2f, 1f, 6f, 0.2f, " s"),

        // --- Live activities ---
        sw("show_downloads", LIVE, "Show download progress and time left", false),

        // --- Music player ---
        sw("media_cover", MUSIC, "Album cover as background (Android style)", false),
        sl("media_scrim", MUSIC, "Darkening over the cover", 100f, 0f, 100f, 5f, "%"),
        sw("media_thumb", MUSIC, "Also show the small cover square", false),
        sw("media_seek", MUSIC, "Show progress bar", true),
        sw("media_wave", MUSIC, "Show animated waveform", true),
        sl("media_grace", MUSIC, "Keep paused music on the island for", 2f, 0f, 30f, 1f, " min"),

        // --- Quick controls ---
        sw("ctl_torch", CONTROLS, "Flashlight button", true),
        sw("ctl_quickshot", CONTROLS, "Quick shot button", true),
        sw("ctl_screenshot", CONTROLS, "Screenshot button", true),
        sw("ctl_lock", CONTROLS, "Lock button", true),
        sl("controls_s", CONTROLS, "Close controls after", 6f, 2f, 20f, 1f, " s"),

        // --- Quick shot ---
        sl("qs_delay", SHOT, "Countdown before the photo", 3f, 0f, 10f, 1f, " s"),
        sw("qs_sound", SHOT, "Shutter sound", true),
        sw("qs_front", SHOT, "Use the front camera", false),
        sl("qs_quality", SHOT, "JPEG quality", 95f, 50f, 100f, 5f, "%"),
        sl("qs_warmup", SHOT, "Camera warm-up (exposure/focus)", 900f, 200f, 3000f, 100f, " ms"),
        sl("qs_max_mp", SHOT, "Max photo size", 16f, 2f, 50f, 2f, " MP"),
        tx("qs_folder", SHOT, "Pictures folder name", "Notchy"),

        // --- Animation & feedback ---
        sl("anim_speed", ANIM, "Animation speed", 100f, 40f, 250f, 10f, "%"),
        sl("anim_bounce", ANIM, "Bounciness when growing (lower = bouncier)", 0.82f, 0.2f, 1f, 0.02f),
        sw("haptics", ANIM, "Vibration feedback on the island", true),

        // --- Timing ---
        sl("autocollapse_s", TIMING, "Close an opened card after", 6f, 2f, 30f, 1f, " s"),
        sl("alert_s", TIMING, "Live activity alert stays open", 4f, 1f, 15f, 1f, " s"),
        sl("device_s", TIMING, "Earbuds pop-up", 3.5f, 1f, 10f, 0.5f, " s"),
        sl("charging_s", TIMING, "Charging pop-up", 3f, 1f, 10f, 0.5f, " s"),
        sl("status_s", TIMING, "Ringer / status moments", 2f, 1f, 8f, 0.5f, " s"),
        sl("unlock_s", TIMING, "Unlock animation", 1.4f, 0.5f, 5f, 0.1f, " s"),
        sl("battery_alert_s", TIMING, "Low battery alert", 4f, 1f, 10f, 0.5f, " s"),

        // --- Gestures ---
        sw("gesture_tap", GESTURES, "Tap opens the app", true),
        sw("gesture_long_press", GESTURES, "Touch and hold expands", true),
        sw("gesture_double_tap", GESTURES, "Double tap opens quick controls", true),
        sw("gesture_swipe_up", GESTURES, "Swipe up dismisses / collapses", true),
        sw("gesture_swipe_down", GESTURES, "Swipe down expands", true),
        sw("gesture_media_swipe", GESTURES, "Swipe sideways skips tracks", true),
        sw("gesture_idle_controls", GESTURES, "Long press / double tap on the empty island opens controls", true),
        sw("gesture_idle_shade", GESTURES, "Swipe down on the empty island opens notifications", true),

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

    // --- Presets, backup ---------------------------------------------------------------------

    val presets: Map<String, Map<String, Any>> = linkedMapOf(
        "iOS (default)" to emptyMap(),
        "Material (old look)" to mapOf(
            "style_ios" to false, "media_cover" to true, "corner_radius" to 34f, "expanded_margin" to 14f,
        ),
        "Glass" to mapOf(
            "island_opacity" to 80f, "keyline_mode" to 3, "keyline_color" to 0x66FFFFFF, "keyline_width" to 1f,
        ),
        "Neon" to mapOf(
            "island_color" to 0xFF05060A.toInt(), "keyline_mode" to 3, "keyline_color" to 0xFF00E5FF.toInt(),
            "keyline_width" to 2f, "keyline_opacity" to 220f, "anim_bounce" to 0.6f,
        ),
        "Midnight" to mapOf("island_color" to 0xFF0B1020.toInt(), "keyline_mode" to 1),
        "Tiny" to mapOf(
            "peek_width" to 240f, "peek_icon_dp" to 28f, "text_scale" to 88f, "expanded_margin" to 11f, "corner_radius" to 28f,
        ),
        "Big & bold" to mapOf(
            "text_scale" to 120f, "peek_width" to 340f, "peek_lines" to 2f, "peek_icon_dp" to 44f, "corner_radius" to 40f,
        ),
        "Calm" to mapOf("anim_speed" to 60f, "anim_bounce" to 1f, "haptics" to false),
        "Snappy" to mapOf("anim_speed" to 180f, "anim_bounce" to 0.7f, "peek_s" to 3f),
    )

    fun applyPreset(name: String) {
        val preset = presets[name] ?: return
        resetAll()
        preset.forEach { (k, v) -> put(k, v) }
    }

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
