package com.notchy.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.notchy.app.databinding.ActivityMainBinding
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore
import com.notchy.app.service.NotchyAccessibilityService
import com.notchy.app.service.NotchyNotificationListener

/** Onboarding and settings. */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: Prefs
    private lateinit var homeSettingsBuilder: HomeSettingsBuilder

    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prefs.showDevices = granted
        binding.switchDevices.isChecked = granted
    }

    private val saveSettingsFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) saveSettingsTo(uri)
    }

    private val importSettingsFile = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) importSettingsFrom(uri)
    }

    private fun hasBluetoothPermission() =
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        // Only on a fresh launch, not when rotating or returning from settings.
        if (savedInstanceState == null) splash.setOnExitAnimationListener(::revealArtwork)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs(this)

        val basePaddingTop = binding.content.paddingTop
        val basePaddingBottom = binding.content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.content) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = basePaddingTop + bars.top, bottom = basePaddingBottom + bars.bottom)
            insets
        }

        setUpPermissions()
        setUpToggles()
        homeSettingsBuilder = HomeSettingsBuilder(
            this,
            binding.advancedSettingsContainer,
            binding.musicSettingsContainer,
            onSaveSettings = { saveSettingsFile.launch("notchy-settings.json") },
            onImportSettings = { importSettingsFile.launch(arrayOf("application/json", "text/plain")) },
        )
        homeSettingsBuilder.render()
        setUpCalibration()
        setUpExcludedApps()
        binding.testIsland.setOnClickListener { testIsland() }
        binding.testMessage.setOnClickListener { testMessage() }
    }

    /**
     * The system splash only shows a centred icon, so the full artwork follows it: it fades in
     * over the splash, holds briefly, then fades out to reveal the app.
     */
    private fun revealArtwork(provider: SplashScreenViewProvider) {
        val decor = window.decorView as ViewGroup
        val art = ImageView(this).apply {
            setImageResource(R.drawable.splash_art)
            // Fit, not crop: the artwork's black background blends into the black margins.
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(getColor(R.color.splash_background))
            alpha = 0f
            scaleX = 1.04f
            scaleY = 1.04f
        }
        decor.addView(art, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        art.animate().alpha(1f).setDuration(260).withEndAction {
            provider.remove()
            art.animate().scaleX(1f).scaleY(1f).setDuration(ART_HOLD_MS + ART_FADE_MS).start()
            art.animate().alpha(0f).setStartDelay(ART_HOLD_MS).setDuration(ART_FADE_MS)
                .withEndAction { decor.removeView(art) }
                .start()
        }.start()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
    }

    // --- Permissions -------------------------------------------------------------------------

    private fun setUpPermissions() {
        binding.enableAccessibility.setOnClickListener {
            // Play policy requires a prominent disclosure before sending users to this toggle.
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.disclosure_title)
                .setMessage(R.string.disclosure_body)
                .setPositiveButton(R.string.disclosure_continue) { _, _ ->
                    open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        binding.enableNotifications.setOnClickListener {
            val component = ComponentName(this, NotchyNotificationListener::class.java)
            val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
            if (!open(detail)) open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        binding.openAppInfo.setOnClickListener {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
        }
    }

    private fun refreshPermissions() {
        val accessibility = isAccessibilityEnabled()
        val notifications = packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
        showStatus(binding.accessibilityDot, binding.enableAccessibility, accessibility)
        showStatus(binding.notificationsDot, binding.enableNotifications, notifications)
        binding.restrictedGroup.visibility = if (accessibility && notifications) View.GONE else View.VISIBLE
    }

    private fun showStatus(dot: View, button: View, enabled: Boolean) {
        dot.setBackgroundResource(if (enabled) R.drawable.status_chip_ok else R.drawable.status_chip_missing)
        button.isEnabled = !enabled
        (button as? com.google.android.material.button.MaterialButton)
            ?.setText(if (enabled) R.string.enabled else R.string.enable)
    }

    private fun isAccessibilityEnabled(): Boolean {
        if (NotchyAccessibilityService.isRunning) return true
        val ours = ComponentName(this, NotchyAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == ours }
    }

    private fun open(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    // --- Settings ----------------------------------------------------------------------------

    private fun setUpToggles() {
        bind(binding.switchMedia, prefs.showMedia) { checked ->
            prefs.showMedia = checked
            binding.mediaSettingsGroup.visibility = if (checked) View.VISIBLE else View.GONE
        }
        binding.mediaSettingsGroup.visibility = if (prefs.showMedia) View.VISIBLE else View.GONE
        bind(binding.switchNotifications, prefs.showNotifications) { prefs.showNotifications = it }
        bind(binding.switchOngoing, prefs.showOngoing) { prefs.showOngoing = it }
        bind(binding.switchCharging, prefs.showCharging) { prefs.showCharging = it }
        bind(binding.switchRinger, prefs.showRinger) { prefs.showRinger = it }
        bind(binding.switchUnlock, prefs.showUnlock) { prefs.showUnlock = it }
        bind(binding.switchBatteryAlerts, prefs.showBatteryAlerts) { prefs.showBatteryAlerts = it }
        bind(binding.switchIdlePill, prefs.showIdlePill) { prefs.showIdlePill = it }
        binding.switchDevices.isChecked = prefs.showDevices && hasBluetoothPermission()
        binding.switchDevices.setOnCheckedChangeListener { _, checked ->
            if (checked && !hasBluetoothPermission()) {
                bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                prefs.showDevices = checked
            }
        }
        bind(binding.switchHideLocked, prefs.hideContentWhenLocked) { prefs.hideContentWhenLocked = it }
        bind(binding.switchFullscreen, prefs.hideInFullscreen) { prefs.hideInFullscreen = it }
    }

    private fun bind(switch: MaterialSwitch, initial: Boolean, save: (Boolean) -> Unit) {
        switch.isChecked = initial
        switch.setOnCheckedChangeListener { _, checked -> save(checked) }
    }

    private fun setUpCalibration() {
        loadCalibration()
        val onChange = Slider.OnChangeListener { slider, value, fromUser ->
            if (!fromUser) return@OnChangeListener
            when (slider) {
                binding.sliderX -> prefs.offsetXDp = value
                binding.sliderY -> prefs.offsetYDp = value
                binding.sliderSize -> prefs.sizeScale = value / 100f
            }
            IslandStore.showPreview()
        }
        listOf(binding.sliderX, binding.sliderY, binding.sliderSize).forEach { it.addOnChangeListener(onChange) }
        binding.resetPosition.setOnClickListener {
            prefs.resetCalibration()
            loadCalibration()
            IslandStore.showPreview()
        }
    }

    private fun loadCalibration() {
        binding.sliderX.value = prefs.offsetXDp.coerceIn(binding.sliderX.valueFrom, binding.sliderX.valueTo)
        binding.sliderY.value = prefs.offsetYDp.coerceIn(binding.sliderY.valueFrom, binding.sliderY.valueTo)
        binding.sliderSize.value = (prefs.sizeScale * 100f / 5f).let { Math.round(it) * 5f }
            .coerceIn(binding.sliderSize.valueFrom, binding.sliderSize.valueTo)
    }

    private fun saveSettingsTo(uri: Uri) {
        val saved = runCatching {
            val output = contentResolver.openOutputStream(uri) ?: error("Unable to open the selected file.")
            output.bufferedWriter(Charsets.UTF_8).use { it.write(Tweaks.exportJson()) }
        }.isSuccess
        Toast.makeText(
            this,
            if (saved) R.string.home_settings_saved else R.string.home_settings_save_failed,
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun importSettingsFrom(uri: Uri) {
        val imported = runCatching {
            val input = contentResolver.openInputStream(uri) ?: error("Unable to read the selected file.")
            input.bufferedReader(Charsets.UTF_8).use { Tweaks.importJson(it.readText()) }
        }.getOrElse { -1 }

        if (imported < 0) {
            Toast.makeText(this, R.string.home_settings_import_failed, Toast.LENGTH_SHORT).show()
            return
        }

        homeSettingsBuilder.render()
        loadCalibration()
        IslandStore.showPreview()
        Toast.makeText(
            this,
            getString(R.string.home_settings_imported, imported),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun setUpExcludedApps() {
        showExcludedSummary()
        binding.chooseExcluded.setOnClickListener { chooseExcludedApps() }
        showAppsSummary()
        // "Allowed" is shown as checked apps; stored as the complement, so new apps are allowed.
        binding.chooseAllowed.setOnClickListener {
            val all = launchableApps().map { it.first }.toSet()
            pickApps(R.string.allowed_apps, all - prefs.blockedPackages) { allowed ->
                prefs.blockedPackages = all - allowed
                showAppsSummary()
            }
        }
        binding.choosePriority.setOnClickListener {
            pickApps(R.string.priority_apps, prefs.priorityPackages) {
                prefs.priorityPackages = it
                showAppsSummary()
            }
        }
    }

    private fun showAppsSummary() {
        val blocked = prefs.blockedPackages.size
        val priority = prefs.priorityPackages.size
        binding.appsSummary.text = listOfNotNull(
            if (blocked == 0) getString(R.string.allowed_all) else resources.getQuantityString(R.plurals.blocked_count, blocked, blocked),
            priority.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.priority_count, it, it) },
        ).joinToString(" · ")
    }

    /** Launchable apps as (package, label), sorted by label, excluding Notchy itself. */
    private fun launchableApps(): List<Pair<String, String>> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    private fun pickApps(title: Int, initial: Set<String>, onDone: (Set<String>) -> Unit) {
        val apps = launchableApps()
        val selected = initial.toMutableSet()
        val checked = BooleanArray(apps.size) { apps[it].first in selected }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, which, isChecked ->
                if (isChecked) selected += apps[which].first else selected -= apps[which].first
            }
            .setPositiveButton(R.string.done) { _, _ -> onDone(selected) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showExcludedSummary() {
        val count = prefs.excludedPackages.size
        binding.excludedSummary.text = if (count == 0) {
            getString(R.string.excluded_none)
        } else {
            resources.getQuantityString(R.plurals.excluded_count, count, count)
        }
    }

    private fun chooseExcludedApps() {
        pickApps(R.string.excluded_title, prefs.excludedPackages) {
            prefs.excludedPackages = it
            showExcludedSummary()
        }
    }

    private companion object {
        const val ART_HOLD_MS = 700L
        const val ART_FADE_MS = 380L
        const val WHATSAPP_PACKAGE = "com.whatsapp"
        const val WHATSAPP_GREEN = 0xFF25D366.toInt()
    }

    private fun testIsland() {
        if (!NotchyAccessibilityService.isRunning) {
            Toast.makeText(this, R.string.test_needs_overlay, Toast.LENGTH_SHORT).show()
            return
        }
        IslandStore.showPeek(
            IslandContent.Peek(
                notificationKey = "notchy-test-${SystemClock.uptimeMillis()}",
                packageName = packageName,
                icon = applicationInfo.loadIcon(packageManager),
                title = getString(R.string.test_title),
                text = getString(R.string.test_text),
                contentIntent = null,
            ),
            force = true,
        )
    }

    /** A made-up WhatsApp message, to see how a chat notification looks on the island. */
    private fun testMessage() {
        if (!NotchyAccessibilityService.isRunning) {
            Toast.makeText(this, R.string.test_needs_overlay, Toast.LENGTH_SHORT).show()
            return
        }
        val title = getString(R.string.test_message_title)
        IslandStore.showPeek(
            IslandContent.Peek(
                notificationKey = "notchy-test-message-${SystemClock.uptimeMillis()}",
                packageName = WHATSAPP_PACKAGE,
                icon = fakeAvatar(title.first().uppercase()),
                title = title,
                text = getString(R.string.test_message_text),
                contentIntent = null,
                accentColor = WHATSAPP_GREEN,
            ),
            force = true,
        )
    }

    /** A round green contact "photo" with the sender's initial. */
    private fun fakeAvatar(initial: String): Drawable {
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = WHATSAPP_GREEN
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = Color.WHITE
        paint.textSize = size * 0.5f
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        canvas.drawText(initial, size / 2f, size / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
        return BitmapDrawable(resources, bitmap)
    }
}
