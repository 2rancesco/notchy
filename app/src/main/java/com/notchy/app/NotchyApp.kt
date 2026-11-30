package com.notchy.app

import android.app.Application
import android.content.SharedPreferences
import com.google.android.material.color.DynamicColors
import com.notchy.app.island.IslandStore

class NotchyApp : Application() {

    private lateinit var prefs: Prefs

    // Held in a field: SharedPreferences only keeps weak references to listeners.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> syncEnabled() }

    override fun onCreate() {
        super.onCreate()
        Tweaks.init(this)
        // The iOS look uses its own palette; the old Material You colours stay available.
        if (!Tweaks.b("style_ios")) DynamicColors.applyToActivitiesIfAvailable(this)
        prefs = Prefs(this)
        prefs.registerListener(prefsListener)
        syncEnabled()
    }

    private fun syncEnabled() {
        IslandStore.enabled = IslandStore.Enabled(
            media = prefs.showMedia,
            notifications = prefs.showNotifications,
            charging = prefs.showCharging,
            ongoing = prefs.showOngoing,
            ringer = prefs.showRinger,
            unlock = prefs.showUnlock,
            batteryAlerts = prefs.showBatteryAlerts,
            devices = prefs.showDevices,
            blocked = prefs.blockedPackages,
            priority = prefs.priorityPackages,
        )
    }
}
