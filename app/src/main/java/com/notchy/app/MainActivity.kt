package com.notchy.app

import android.Manifest
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.res.ColorStateList
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import androidx.core.view.updateLayoutParams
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
    private lateinit var homeTestingBuilder: HomeTestingBuilder
    private lateinit var appUpdater: AppUpdater

    private val testHandler = Handler(Looper.getMainLooper())
    private var testMediaSession: MediaSession? = null
    private var testMediaExpiry: Runnable? = null
    private var demoScenarios: List<TestScenario> = emptyList()
    private var demoIndex = 0
    private var demoStep: Runnable? = null

    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prefs.showDevices = granted
        binding.switchDevices.isChecked = granted
    }

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        showStatus(binding.cameraPermissionDot, binding.enableCameraPermission, granted)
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

    private var currentTab = R.id.tabHome

    /** Bottom navigation: Home, Island, Try it and Advanced each show their own page. */
    private fun setUpTabs(saved: Bundle?) {
        // The bottom bar overlays the scroll area, so the scroll area leaves room for it.
        binding.bottomNav.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) {
                val navBottomMargin = (v.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
                binding.scroll.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    bottomMargin = v.height + navBottomMargin
                }
            }
        }
        binding.bottomNav.post {
            val nav = binding.bottomNav
            val navBottomMargin = (nav.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
            binding.scroll.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = nav.height + navBottomMargin
            }
        }
        binding.bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
        val start = saved?.getInt(STATE_TAB, R.id.tabHome) ?: R.id.tabHome
        binding.bottomNav.selectedItemId = start
        showTab(start)
    }

    private fun showTab(itemId: Int) {
        currentTab = itemId
        val pages = listOf(
            R.id.tabHome to binding.pageHome,
            R.id.tabIsland to binding.pageIsland,
            R.id.tabTest to binding.pageTest,
            R.id.tabAdvanced to binding.pageAdvanced,
        )
        val target = pages.firstOrNull { it.first == itemId }?.second ?: binding.pageHome
        pages.forEach { (_, page) ->
            page.animate().cancel()
            if (page !== target) {
                page.visibility = View.GONE
                page.alpha = 1f
                page.translationY = 0f
            }
        }
        target.visibility = View.VISIBLE
        target.alpha = 0f
        target.translationY = 8f * resources.displayMetrics.density
        target.animate().alpha(1f).translationY(0f).setDuration(210L).start()
        // Keep the toolbar title empty: the page heading lives in the scrollable content
        // and must disappear with the rest of the page, never reappear as a sticky section label.
        binding.toolbar.title = ""
        binding.scroll.scrollTo(0, 0)
        binding.appBar.setExpanded(true, false)
        if (itemId != R.id.tabTest) stopTestSequence()
    }

    /** Master switch: turns the whole island on or off. */
    private fun setUpIslandSwitch() {
        fun renderIslandStatus(enabled: Boolean) =
            binding.islandStatus.setText(if (enabled) R.string.island_switch_on else R.string.island_switch_off)
        renderIslandStatus(prefs.islandEnabled)
        bind(binding.switchIsland, prefs.islandEnabled) { enabled ->
            prefs.islandEnabled = enabled
            renderIslandStatus(enabled)
        }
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
        appUpdater = AppUpdater(this, ::renderUpdateState)
        binding.updateStatus.text = getString(R.string.update_installed_version, BuildConfig.VERSION_NAME)
        binding.checkUpdates.setOnClickListener { appUpdater.checkForUpdates() }
        binding.downloadUpdate.setOnClickListener { appUpdater.downloadUpdate() }
        binding.installUpdate.setOnClickListener { appUpdater.install(this) }

        setUpPermissions()
        setUpToggles()
        setUpIslandSwitch()
        setUpTabs(savedInstanceState)
        homeSettingsBuilder = HomeSettingsBuilder(
            this,
            binding.advancedSettingsContainer,
            binding.musicSettingsContainer,
            onSaveSettings = { saveSettingsFile.launch("notchy-settings.json") },
            onImportSettings = { importSettingsFile.launch(arrayOf("application/json", "text/plain")) },
        )
        homeSettingsBuilder.render()
        homeTestingBuilder = HomeTestingBuilder(
            this,
            binding.testingContainer,
            onRunScenario = { runTestScenario(it) },
            onRunAll = { runAllTests() },
            onStop = { stopTestSequence() },
        )
        homeTestingBuilder.render()
        setUpCalibration()
        setUpExcludedApps()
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

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, currentTab)
    }

    override fun onDestroy() {
        stopTestSequence()
        clearTestMedia()
        if (::appUpdater.isInitialized) appUpdater.close()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
        if (::appUpdater.isInitialized) appUpdater.onResume()
    }

    private fun renderUpdateState(state: AppUpdateState) {
        binding.updateProgress.visibility =
            if (state is AppUpdateState.Downloading) View.VISIBLE else View.GONE
        binding.downloadUpdate.visibility =
            if (state is AppUpdateState.Available) View.VISIBLE else View.GONE
        binding.installUpdate.visibility =
            if (state is AppUpdateState.Ready || state is AppUpdateState.InstallPermissionRequired) {
                View.VISIBLE
            } else {
                View.GONE
            }
        binding.checkUpdates.isEnabled =
            state !is AppUpdateState.Checking && state !is AppUpdateState.Downloading

        if (state is AppUpdateState.Downloading) {
            binding.updateProgress.isIndeterminate = state.percent < 0
            if (state.percent >= 0) {
                binding.updateProgress.progress = state.percent.coerceIn(0, 100)
            }
        } else {
            binding.updateProgress.isIndeterminate = false
            binding.updateProgress.progress = 0
        }

        binding.updateStatus.text = when (state) {
            AppUpdateState.Checking -> getString(R.string.update_checking)
            is AppUpdateState.UpToDate -> getString(R.string.update_up_to_date, state.versionName)
            is AppUpdateState.Available -> getString(R.string.update_available, state.versionName)
            is AppUpdateState.Downloading -> if (state.percent >= 0) {
                getString(R.string.update_downloading_percent, state.percent)
            } else {
                getString(R.string.update_downloading)
            }
            is AppUpdateState.Ready -> getString(R.string.update_ready, state.versionName)
            AppUpdateState.InstallPermissionRequired -> getString(R.string.update_allow_installs)
            AppUpdateState.SignatureMismatch -> getString(R.string.update_signature_mismatch)
            is AppUpdateState.Failed -> getString(R.string.update_error, state.message)
        }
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
        binding.enableCameraPermission.setOnClickListener { cameraPermission.launch(Manifest.permission.CAMERA) }
        binding.enableBluetoothPermission.setOnClickListener { bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) }
        binding.openAppInfo.setOnClickListener {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
        }
    }

    private fun refreshPermissions() {
        val accessibility = isAccessibilityEnabled()
        val notifications = packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
        showStatus(binding.accessibilityDot, binding.enableAccessibility, accessibility)
        showStatus(binding.notificationsDot, binding.enableNotifications, notifications)
        showStatus(binding.cameraPermissionDot, binding.enableCameraPermission, checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        showStatus(binding.bluetoothPermissionDot, binding.enableBluetoothPermission, hasBluetoothPermission())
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
        binding.switchMedia.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        binding.switchMedia.trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
            intArrayOf(0xFF34C759.toInt(), 0xFF787880.toInt()),
        )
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
        const val STATE_TAB = "selected_tab"
        const val WHATSAPP_GREEN = 0xFF25D366.toInt()
        const val TEST_ITEM_MS = 30_000L
        const val DEMO_ITEM_MS = 3_800L
        const val DEMO_STEP_MS = 4_100L
    }

    private fun runTestScenario(scenario: TestScenario, fromDemo: Boolean = false) {
        if (!fromDemo) stopTestSequence()
        if (!prefs.islandEnabled) {
            Toast.makeText(this, R.string.test_island_off, Toast.LENGTH_SHORT).show()
            if (fromDemo) stopTestSequence()
            return
        }
        if (!NotchyAccessibilityService.isRunning) {
            Toast.makeText(this, R.string.test_needs_overlay, Toast.LENGTH_SHORT).show()
            if (fromDemo) stopTestSequence()
            return
        }

        IslandStore.clearTestPreviews()
        clearTestMedia()
        val duration = if (fromDemo) DEMO_ITEM_MS else TEST_ITEM_MS
        fun show(content: IslandContent, expanded: Boolean = false) {
            IslandStore.showTestContent(content, duration, expanded)
        }
        val suffix = SystemClock.uptimeMillis()

        when (scenario) {
            TestScenario.MEDIA -> showTestMedia(duration)
            TestScenario.NOTIFICATION -> {
                val openIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 20,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_NOTIFICATION_OPEN),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                show(
                IslandContent.Peek(
                    notificationKey = "notchy-test-notification-$suffix",
                    packageName = packageName,
                    icon = applicationInfo.loadIcon(packageManager),
                    title = getString(R.string.test_notification_title),
                    text = getString(R.string.test_notification_text),
                    contentIntent = openIntent,
                    isTest = true,
                ),
                )
            }
            TestScenario.MESSAGE -> {
                val title = getString(R.string.test_message_title)
                val replyIntent = Intent(this, TestInteractionReceiver::class.java)
                    .setAction(TestInteractionReceiver.ACTION_REPLY)
                val replyPendingIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt(),
                    replyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                val openIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 21,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_MESSAGE_OPEN),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val remoteInput = RemoteInput.Builder(TestInteractionReceiver.REPLY_KEY)
                    .setLabel(getString(R.string.reply_hint))
                    .build()
                show(
                    IslandContent.Peek(
                        notificationKey = "notchy-test-message-$suffix",
                        packageName = WHATSAPP_PACKAGE,
                        icon = fakeAvatar(title.first().uppercase()),
                        title = title,
                        text = getString(R.string.test_message_text),
                        contentIntent = openIntent,
                        accentColor = WHATSAPP_GREEN,
                        reply = IslandContent.Reply(
                            label = getString(R.string.reply),
                            intent = replyPendingIntent,
                            remoteInput = remoteInput,
                        ),
                        smartReplies = listOf("On my way!", "Sure!", "Thanks"),
                        isTest = true,
                    ),
                )
            }
            TestScenario.CALL -> {
                val declineIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 1,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_CALL_DECLINE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val answerIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 2,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_CALL_ANSWER),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val openCallIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 26,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_CALL_OPEN),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                show(
                    IslandContent.Ongoing(
                        notificationKey = "notchy-test-call-$suffix",
                        packageName = packageName,
                        logo = getDrawable(R.drawable.ic_call),
                        title = "Alex Morgan",
                        text = getString(R.string.test_call_incoming),
                        progress = 0,
                        progressMax = 0,
                        indeterminate = false,
                        chronometerBase = null,
                        countDown = false,
                        accentColor = 0xFF30D158.toInt(),
                        contentIntent = openCallIntent,
                        actions = listOf(
                            IslandContent.Action("Decline", declineIntent),
                            IslandContent.Action("Answer", answerIntent),
                        ),
                        isCall = true,
                        isIncomingCall = true,
                        isTest = true,
                    ),
                    expanded = true,
                )
            }
            TestScenario.IN_CALL -> {
                val endIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 22,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_CALL_END),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val openCallIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 27,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_CALL_OPEN),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                show(
                    IslandContent.Ongoing(
                        notificationKey = "notchy-test-in-call-$suffix",
                        packageName = packageName,
                        logo = getDrawable(R.drawable.ic_call),
                        title = "Alex Morgan",
                        text = getString(R.string.test_call_active),
                        progress = 0,
                        progressMax = 0,
                        indeterminate = false,
                        chronometerBase = System.currentTimeMillis() - 3 * 60_000L,
                        countDown = false,
                        accentColor = 0xFF30D158.toInt(),
                        contentIntent = openCallIntent,
                        actions = listOf(IslandContent.Action(getString(R.string.test_call_end), endIntent)),
                        isCall = true,
                        isIncomingCall = false,
                        isTest = true,
                    ),
                    expanded = true,
                )
            }
            TestScenario.CHARGING -> show(IslandContent.Charging(87))
            TestScenario.LIVE_ACTIVITY -> {
                val toggleIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 23,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_LIVE_TOGGLE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val stopIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 24,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_LIVE_STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val openIntent = PendingIntent.getBroadcast(
                    this,
                    suffix.toInt() + 25,
                    Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_LIVE_OPEN),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                show(
                IslandContent.Ongoing(
                    notificationKey = "notchy-test-live-$suffix",
                    packageName = packageName,
                    logo = applicationInfo.loadIcon(packageManager),
                    title = getString(R.string.test_live_title),
                    text = getString(R.string.test_live_text),
                    progress = 67,
                    progressMax = 100,
                    indeterminate = false,
                    chronometerBase = null,
                    countDown = false,
                    accentColor = 0xFF0A84FF.toInt(),
                    contentIntent = openIntent,
                    actions = listOf(
                        IslandContent.Action(getString(R.string.test_live_pause), toggleIntent),
                        IslandContent.Action(getString(R.string.test_live_stop), stopIntent),
                    ),
                    criticalText = "67%",
                    isTest = true,
                ),
                expanded = true,
            )
            }
            TestScenario.RING -> show(IslandContent.Status(IslandContent.Status.Kind.RING))
            TestScenario.VIBRATE -> show(IslandContent.Status(IslandContent.Status.Kind.VIBRATE))
            TestScenario.SILENT -> show(IslandContent.Status(IslandContent.Status.Kind.SILENT))
            TestScenario.UNLOCK -> show(IslandContent.Status(IslandContent.Status.Kind.UNLOCK))
            TestScenario.BATTERY_FULL -> show(IslandContent.Status(IslandContent.Status.Kind.FULL))
            TestScenario.BATTERY_LOW -> show(IslandContent.Status(IslandContent.Status.Kind.LOW))
            TestScenario.BATTERY_CRITICAL -> show(IslandContent.Status(IslandContent.Status.Kind.CRITICAL))
            TestScenario.HEADPHONES -> show(
                IslandContent.Device(
                    address = "NOTCHY-TEST-AUDIO",
                    name = getString(R.string.test_device_name),
                    battery = 82,
                ),
            )
            TestScenario.IDLE_PILL -> show(IslandContent.Preview)
        }
    }

    private fun runAllTests() {
        if (!prefs.islandEnabled) {
            Toast.makeText(this, R.string.test_island_off, Toast.LENGTH_SHORT).show()
            return
        }
        if (!NotchyAccessibilityService.isRunning) {
            Toast.makeText(this, R.string.test_needs_overlay, Toast.LENGTH_SHORT).show()
            return
        }
        stopTestSequence()
        demoScenarios = TestScenario.values().toList()
        demoIndex = 0
        homeTestingBuilder.setDemoRunning(true)
        Toast.makeText(this, R.string.testing_demo_started, Toast.LENGTH_SHORT).show()
        runNextDemoStep()
    }

    private fun runNextDemoStep() {
        if (demoIndex >= demoScenarios.size) {
            stopTestSequence()
            Toast.makeText(this, R.string.testing_demo_finished, Toast.LENGTH_SHORT).show()
            return
        }
        val scenario = demoScenarios[demoIndex++]
        runTestScenario(scenario, fromDemo = true)
        demoStep = Runnable { runNextDemoStep() }
        testHandler.postDelayed(demoStep!!, DEMO_STEP_MS)
    }

    private fun stopTestSequence() {
        demoStep?.let(testHandler::removeCallbacks)
        demoStep = null
        demoScenarios = emptyList()
        demoIndex = 0
        if (::homeTestingBuilder.isInitialized) homeTestingBuilder.setDemoRunning(false)
        IslandStore.clearTestPreviews()
        clearTestMedia()
    }

    private fun clearTestMedia() {
        testMediaExpiry?.let(testHandler::removeCallbacks)
        testMediaExpiry = null
        IslandStore.clearTestMedia()
        testMediaSession?.let { session ->
            runCatching {
                session.isActive = false
                session.release()
            }
        }
        testMediaSession = null
    }

    /** A local MediaSession makes the preview use the same path as real music playback. */
    private fun showTestMedia(durationMs: Long) {
        val session = MediaSession(this, "Notchy test preview")
        testMediaSession = session
        val artwork = createTestArtwork()
        val duration = 218_000L
        val tracks = listOf(
            "Midnight City" to "M83",
            "A Moment Apart" to "ODESZA",
            "Blinding Lights" to "The Weeknd",
        )
        var trackIndex = 0
        var position = 74_000L
        var playing = true
        var preview: IslandContent.Media? = null

        session.setFlags(
            MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS,
        )
        session.setSessionActivity(
            PendingIntent.getBroadcast(
                this,
                SystemClock.uptimeMillis().toInt(),
                Intent(this, TestInteractionReceiver::class.java).setAction(TestInteractionReceiver.ACTION_MEDIA_OPEN),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        fun updateMetadata() {
            val track = tracks[trackIndex]
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, track.first)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, track.second)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, getString(R.string.test_media_album))
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
                    .putBitmap(MediaMetadata.METADATA_KEY_ART, artwork)
                    .build(),
            )
        }

        fun updatePlayback() {
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                            PlaybackState.ACTION_SEEK_TO,
                    )
                    .setState(
                        if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                        position,
                        if (playing) 1f else 0f,
                    )
                    .build(),
            )
            preview?.let { current ->
                val track = tracks[trackIndex]
                val updated = current.copy(
                    title = track.first,
                    artist = track.second,
                    isPlaying = playing,
                    positionMs = position,
                    positionUpdatedAt = SystemClock.elapsedRealtime(),
                    speed = if (playing) 1f else 0f,
                )
                preview = updated
                IslandStore.updateTestMedia(updated)
            }
        }

        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                playing = true
                updatePlayback()
            }

            override fun onPause() {
                playing = false
                updatePlayback()
            }

            override fun onSeekTo(pos: Long) {
                position = pos.coerceIn(0L, duration)
                updatePlayback()
            }

            override fun onSkipToNext() {
                trackIndex = (trackIndex + 1) % tracks.size
                position = 0L
                updateMetadata()
                updatePlayback()
            }

            override fun onSkipToPrevious() {
                trackIndex = (trackIndex - 1 + tracks.size) % tracks.size
                position = 0L
                updateMetadata()
                updatePlayback()
            }
        })
        updateMetadata()
        updatePlayback()
        session.isActive = true

        val currentTrack = tracks[trackIndex]
        val mediaPreview = IslandContent.Media(
            packageName = packageName,
            title = currentTrack.first,
            artist = currentTrack.second,
            art = artwork,
            isPlaying = true,
            durationMs = duration,
            positionMs = position,
            positionUpdatedAt = SystemClock.elapsedRealtime(),
            speed = 1f,
            canSkipNext = true,
            canSkipPrevious = true,
            canSeek = true,
            controller = MediaController(this, session.sessionToken),
            isTest = true,
        )
        preview = mediaPreview
        IslandStore.showTestMedia(mediaPreview, durationMs)

        val cleanup = Runnable {
            if (testMediaSession === session) {
                IslandStore.clearTestMedia()
                runCatching {
                    session.isActive = false
                    session.release()
                }
                testMediaSession = null
                testMediaExpiry = null
            }
        }
        testMediaExpiry = cleanup
        testHandler.postDelayed(cleanup, durationMs + 250L)
    }

    private fun createTestArtwork(): Bitmap {
        val size = 360
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(0xFF291B55.toInt(), 0xFFB63F83.toInt(), 0xFFF29B63.toInt()),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), background)
        val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }
        canvas.drawCircle(size * 0.72f, size * 0.28f, size * 0.22f, circle)
        val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 190f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }
        canvas.drawText("N", size / 2f, size * 0.69f, letter)
        return bitmap
    }

    /** A round green contact "photo" with the sender's initial. */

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
