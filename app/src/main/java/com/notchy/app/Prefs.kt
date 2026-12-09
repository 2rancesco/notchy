package com.notchy.app

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** User settings, shared between the settings screen and the overlay service. */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("notchy", Context.MODE_PRIVATE)

    /** Master switch: when off, the island is hidden everywhere. */
    var islandEnabled: Boolean
        get() = sp.getBoolean(KEY_ISLAND_ENABLED, true)
        set(value) = sp.edit { putBoolean(KEY_ISLAND_ENABLED, value) }

    var showMedia: Boolean
        get() = sp.getBoolean(KEY_MEDIA, true)
        set(value) = sp.edit { putBoolean(KEY_MEDIA, value) }

    var showNotifications: Boolean
        get() = sp.getBoolean(KEY_NOTIFICATIONS, true)
        set(value) = sp.edit { putBoolean(KEY_NOTIFICATIONS, value) }

    var showCharging: Boolean
        get() = sp.getBoolean(KEY_CHARGING, true)
        set(value) = sp.edit { putBoolean(KEY_CHARGING, value) }

    var showOngoing: Boolean
        get() = sp.getBoolean(KEY_ONGOING, true)
        set(value) = sp.edit { putBoolean(KEY_ONGOING, value) }

    var showRinger: Boolean
        get() = sp.getBoolean(KEY_RINGER, true)
        set(value) = sp.edit { putBoolean(KEY_RINGER, value) }

    var showUnlock: Boolean
        get() = sp.getBoolean(KEY_UNLOCK, true)
        set(value) = sp.edit { putBoolean(KEY_UNLOCK, value) }

    var showBatteryAlerts: Boolean
        get() = sp.getBoolean(KEY_BATTERY, true)
        set(value) = sp.edit { putBoolean(KEY_BATTERY, value) }

    /** Draw a small pill around the camera even when there's nothing to show. */
    var showIdlePill: Boolean
        get() = sp.getBoolean(KEY_IDLE_PILL, false)
        set(value) = sp.edit { putBoolean(KEY_IDLE_PILL, value) }

    /** Apple: let people choose whether sensitive content shows where others can see it. */
    var hideContentWhenLocked: Boolean
        get() = sp.getBoolean(KEY_HIDE_LOCKED, false)
        set(value) = sp.edit { putBoolean(KEY_HIDE_LOCKED, value) }

    var hideInFullscreen: Boolean
        get() = sp.getBoolean(KEY_HIDE_FULLSCREEN, true)
        set(value) = sp.edit { putBoolean(KEY_HIDE_FULLSCREEN, value) }

    /** Calibration offsets in dp, applied on top of the detected cutout position. */
    var offsetXDp: Float
        get() = sp.getFloat(KEY_OFFSET_X, 0f)
        set(value) = sp.edit { putFloat(KEY_OFFSET_X, value) }

    var offsetYDp: Float
        get() = sp.getFloat(KEY_OFFSET_Y, 0f)
        set(value) = sp.edit { putFloat(KEY_OFFSET_Y, value) }

    /** Multiplier on the island height, 0.7–1.5. */
    var sizeScale: Float
        get() = sp.getFloat(KEY_SIZE, 1f)
        set(value) = sp.edit { putFloat(KEY_SIZE, value) }

    /** Earbuds pop-up. Off until the user enables it and grants the Bluetooth permission. */
    var showDevices: Boolean
        get() = sp.getBoolean(KEY_DEVICES, false)
        set(value) = sp.edit { putBoolean(KEY_DEVICES, value) }

    /** Apps that may not use the island at all. */
    var blockedPackages: Set<String>
        get() = sp.getStringSet(KEY_BLOCKED, emptySet()).orEmpty()
        set(value) = sp.edit { putStringSet(KEY_BLOCKED, value) }

    /** Apps whose activities take the front of the island over others. */
    var priorityPackages: Set<String>
        get() = sp.getStringSet(KEY_PRIORITY, emptySet()).orEmpty()
        set(value) = sp.edit { putStringSet(KEY_PRIORITY, value) }

    /** Apps in which the island hides itself while they're in the foreground. */
    var excludedPackages: Set<String>
        get() = sp.getStringSet(KEY_EXCLUDED, emptySet()).orEmpty()
        set(value) = sp.edit { putStringSet(KEY_EXCLUDED, value) }

    fun resetCalibration() = sp.edit {
        remove(KEY_OFFSET_X)
        remove(KEY_OFFSET_Y)
        remove(KEY_SIZE)
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.registerOnSharedPreferenceChangeListener(listener)

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.unregisterOnSharedPreferenceChangeListener(listener)

    companion object {
        private const val KEY_ISLAND_ENABLED = "island_enabled"
        private const val KEY_MEDIA = "show_media"
        private const val KEY_NOTIFICATIONS = "show_notifications"
        private const val KEY_CHARGING = "show_charging"
        private const val KEY_ONGOING = "show_ongoing"
        private const val KEY_IDLE_PILL = "show_idle_pill"
        private const val KEY_RINGER = "show_ringer"
        private const val KEY_UNLOCK = "show_unlock"
        private const val KEY_BATTERY = "show_battery_alerts"
        private const val KEY_HIDE_FULLSCREEN = "hide_fullscreen"
        private const val KEY_HIDE_LOCKED = "hide_content_locked"
        private const val KEY_OFFSET_X = "offset_x_dp"
        private const val KEY_OFFSET_Y = "offset_y_dp"
        private const val KEY_SIZE = "size_scale"
        private const val KEY_EXCLUDED = "excluded_packages"
        private const val KEY_DEVICES = "show_devices"
        private const val KEY_BLOCKED = "blocked_packages"
        private const val KEY_PRIORITY = "priority_packages"
    }
}
