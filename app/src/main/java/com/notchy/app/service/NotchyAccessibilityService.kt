package com.notchy.app.service

import com.notchy.app.Tweaks
import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.RemoteInput
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.notchy.app.Prefs
import com.notchy.app.IslandTools
import com.notchy.app.QuickShotActivity
import com.notchy.app.R
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore
import com.notchy.app.island.IslandView
import com.notchy.app.island.NotchGeometry
import com.notchy.app.shelf.Shelf

/**
 * Hosts the island overlay. Uses the accessibility API only to draw above the status bar, to
 * learn which app is in the foreground (for excluded apps) and to see whether the status bar is
 * showing (for fullscreen hiding). It never reads what's inside other apps' windows.
 */
class NotchyAccessibilityService : AccessibilityService(), IslandView.Host {

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: Prefs
    private var island: IslandView? = null
    private var touchView: View? = null

    /**
     * Two windows. The island draws into one that never moves (a strip across the top of the
     * screen, not touchable), because moving a window mid-animation makes the content jump for
     * a frame. A second, invisible window is moved and resized to cover just the pill. It
     * catches touches and forwards them, so the rest of the status bar stays usable.
     */
    private val drawParams = overlayParams("Notchy island", BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    private val touchParams = overlayParams("Notchy touch", BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)

    private var foregroundPackage: String? = null
    private var statusBarVisible = true
    private val activityCache = HashMap<ComponentName, Boolean>()

    private val storeListener = IslandStore.Listener {
        island?.setSnapshot(it)
        scheduleStatusBarScan()
    }

    private var geometry: NotchGeometry? = null
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Re-reads where the status bar icons are while the island shows something. Icons come and
     * go (and the network speed meter changes width), so this repeats every couple of seconds.
     */
    private val statusBarScan = object : Runnable {
        override fun run() {
            scanStatusBar()
            if (IslandStore.current.primary != null) handler.postDelayed(this, STATUS_BAR_SCAN_MS)
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        Tweaks.reload()
        island?.showIdlePill = prefs.showIdlePill
        registerSystemReceiver() // The Bluetooth permission may just have been granted.
        updateGeometry()
        updateSuppressed()
    }

    /** Last battery level seen, to notice when it crosses a low-battery threshold. */
    private var lastBatteryLevel = -1
    private var fullShownThisCharge = false

    /** Power, battery, ringer and unlock: the system moments the island reacts to. */
    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    fullShownThisCharge = false
                    val level = getSystemService(BatteryManager::class.java)
                        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    IslandStore.showCharging(level.coerceIn(0, 100))
                }

                Intent.ACTION_BATTERY_CHANGED -> onBatteryChanged(intent)

                // Sticky: delivered once on registration, which isn't a change.
                AudioManager.RINGER_MODE_CHANGED_ACTION -> if (!isInitialStickyBroadcast) {
                    val kind = when (intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1)) {
                        AudioManager.RINGER_MODE_NORMAL -> IslandContent.Status.Kind.RING
                        AudioManager.RINGER_MODE_VIBRATE -> IslandContent.Status.Kind.VIBRATE
                        AudioManager.RINGER_MODE_SILENT -> IslandContent.Status.Kind.SILENT
                        else -> null
                    }
                    if (kind != null) IslandStore.showStatus(IslandContent.Status(kind, getString(ringerLabel(kind))))
                }

                Intent.ACTION_USER_PRESENT -> IslandStore.showStatus(IslandContent.Status(IslandContent.Status.Kind.UNLOCK))

                BluetoothDevice.ACTION_ACL_CONNECTED -> onBluetoothConnected(intent, battery = null)

                ACTION_BATTERY_LEVEL_CHANGED -> {
                    val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                    if (level in 0..100) onBluetoothConnected(intent, battery = level)
                }
            }
        }
    }

    private fun ringerLabel(kind: IslandContent.Status.Kind) = when (kind) {
        IslandContent.Status.Kind.VIBRATE -> R.string.ringer_vibrate
        IslandContent.Status.Kind.SILENT -> R.string.ringer_silent
        else -> R.string.ringer_ring
    }

    /** "Charged" once per charge, and a warning when the battery drops to 20% and 10%. */
    private fun onBatteryChanged(intent: Intent) {
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / scale
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val previous = lastBatteryLevel
        lastBatteryLevel = level
        if (level < 0 || previous < 0) return

        if (plugged && status == BatteryManager.BATTERY_STATUS_FULL && !fullShownThisCharge) {
            fullShownThisCharge = true
            if (Tweaks.b("battery_full_alert")) {
                IslandStore.showStatus(IslandContent.Status(IslandContent.Status.Kind.FULL, getString(R.string.battery_charged)))
            }
        }
        if (!plugged) {
            val warnAt = listOf(10, Tweaks.f("low_battery_level").toInt().coerceAtLeast(11))
            val crossed = warnAt.firstOrNull { level <= it && previous > it }
            if (crossed != null) {
                val kind = if (crossed <= 10) IslandContent.Status.Kind.CRITICAL else IslandContent.Status.Kind.LOW
                IslandStore.showStatus(IslandContent.Status(kind, getString(R.string.percent, level)))
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WindowManager::class.java)
        prefs = Prefs(this)

        val view = IslandView(ContextThemeWrapper(this, R.style.Theme_Notchy_Island), this)
        drawParams.width = WindowManager.LayoutParams.MATCH_PARENT
        windowManager.addView(view, drawParams)
        island = view
        val touch = TouchForwarder(this, view)
        touch.setOnDragListener { _, event -> onDragEvent(event) }
        windowManager.addView(touch, touchParams)
        touchView = touch
        Shelf.load(this)
        Shelf.addListener(shelfListener)
        view.showIdlePill = prefs.showIdlePill
        updateGeometry()
        updateStatusBarVisibility()

        IslandStore.addListener(storeListener)
        IslandTools.restore(this)
        prefs.registerListener(prefsListener)
        registerSystemReceiver()
        runCatching { getSystemService(CameraManager::class.java).registerTorchCallback(torchCallback, handler) }
        isRunning = true
    }

    private var listeningToBluetooth: Boolean? = null

    /** (Re)registers for system moments; Bluetooth only once its permission is granted. */
    private fun registerSystemReceiver() {
        val bluetooth = hasBluetoothPermission()
        if (listeningToBluetooth == bluetooth) return
        if (listeningToBluetooth != null) runCatching { unregisterReceiver(systemReceiver) }
        listeningToBluetooth = bluetooth
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(Intent.ACTION_USER_PRESENT)
            if (bluetooth) {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(ACTION_BATTERY_LEVEL_CHANGED)
            }
        }
        // These are all protected system broadcasts, so only the system can send them.
        ContextCompat.registerReceiver(this, systemReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    // --- Earbuds -----------------------------------------------------------------------------

    private fun hasBluetoothPermission() =
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Bluetooth headphones and earbuds (not watches, cars or keyboards). */
    @SuppressLint("MissingPermission") // Only registered for when BLUETOOTH_CONNECT is granted.
    private fun onBluetoothConnected(intent: Intent, battery: Int?) {
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        val major = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        if (major != BluetoothClass.Device.Major.AUDIO_VIDEO) return
        val name = runCatching { device.alias ?: device.name }.getOrNull() ?: getString(R.string.connected)
        IslandStore.showDevice(IslandContent.Device(device.address, name, battery))
    }

    // --- Quick controls ----------------------------------------------------------------------

    private var torchOn = false
    private var torchCameraId: String? = null

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (torchCameraId == null || torchCameraId == cameraId) {
                torchCameraId = cameraId
                torchOn = enabled
                IslandStore.updateControls(controlsState())
            }
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            if (torchCameraId == null) torchCameraId = cameraId
        }
    }

    private fun controlsState(dropTarget: Boolean = false) = IslandContent.Controls(
        torchOn = torchOn,
        torchAvailable = torchCameraId != null,
        shelf = Shelf.items,
        dropTarget = dropTarget,
    )

    // --- Drop shelf --------------------------------------------------------------------------

    private val shelfListener = Shelf.Listener { IslandStore.updateControls(controlsState(dropTarget = dragInProgress)) }

    /** A drag from another app is over the screen and the island opened as a drop target. */
    private var dragInProgress = false

    override fun onShelfOpen(item: Shelf.Item) {
        val share = Intent(Intent.ACTION_SEND).apply {
            if (item.kind == Shelf.Item.Kind.TEXT) {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, item.text)
            } else {
                val uri = Shelf.uriFor(this@NotchyAccessibilityService, item) ?: return
                type = item.mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(contentResolver, item.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        runCatching {
            startActivity(Intent.createChooser(share, item.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * Drags a shelf item out into whatever app is underneath. The drag has to start from the
     * touch window, where the finger actually is; the tile only provides the drag shadow.
     */
    override fun onShelfDrag(item: Shelf.Item, tile: View) {
        val source = touchView ?: return
        val clip = if (item.kind == Shelf.Item.Kind.TEXT) {
            ClipData.newPlainText(item.name, item.text)
        } else {
            val uri = Shelf.uriFor(this, item) ?: return
            ClipData.newUri(contentResolver, item.name, uri)
        }
        val started = source.startDragAndDrop(
            clip,
            View.DragShadowBuilder(tile),
            OWN_DRAG,
            View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ,
        )
        // Get out of the way so the item can be dropped on the app below.
        if (started) handler.post { IslandStore.dismissTransient() }
    }

    override fun onShelfRemove(item: Shelf.Item) = Shelf.remove(this, item.id)

    override fun onShelfClear() = Shelf.items.forEach { Shelf.remove(this, it.id) }

    /**
     * Drops onto the island. Text is always accepted. Content from other apps (photos, files)
     * only works when it's readable without a grant: Android only hands drop permissions to
     * activities, so for those the share sheet is the way in.
     */
    private fun onDragEvent(event: DragEvent): Boolean {
        when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                if (event.localState === OWN_DRAG) return false
                val description = event.clipDescription ?: return false
                val accepts = description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                    description.hasMimeType("text/*") || description.hasMimeType("image/*") ||
                    description.hasMimeType("*/*")
                if (!accepts) return false
                dragInProgress = true
                IslandStore.showControls(controlsState(dropTarget = true))
                IslandStore.pinTransient(true)
                return true
            }

            DragEvent.ACTION_DROP -> {
                val clip = event.clipData ?: return false
                val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                val texts = (0 until clip.itemCount).mapNotNull { i ->
                    clip.getItemAt(i).takeIf { it.uri == null }?.coerceToText(this)?.toString()
                }
                texts.forEach { Shelf.addText(this, it) }
                if (uris.isNotEmpty()) {
                    Shelf.addUris(this, uris, event.clipDescription?.getMimeType(0)) { added ->
                        if (added == 0 && texts.isEmpty()) {
                            IslandStore.showStatus(IslandContent.Status(IslandContent.Status.Kind.SHELF_FAILED, getString(R.string.shelf_failed)))
                        }
                    }
                }
                return true
            }

            DragEvent.ACTION_DRAG_ENDED -> if (dragInProgress) {
                dragInProgress = false
                IslandStore.dismissTransient()
            }
        }
        return true
    }

    override fun onIdleLongPress() = IslandStore.showControls(controlsState())

    override fun onOpenShade() {
        performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    }

    override fun onControl(action: IslandContent.Controls.Action) {
        when (action) {
            IslandContent.Controls.Action.TORCH -> torchCameraId?.let { id ->
                runCatching { getSystemService(CameraManager::class.java).setTorchMode(id, !torchOn) }
            }

            IslandContent.Controls.Action.QUICKSHOT -> {
                IslandStore.dismissTransient()
                startQuickShot()
            }

            // Close the panel first so it isn't in the screenshot.
            IslandContent.Controls.Action.SCREENSHOT -> {
                IslandStore.dismissTransient()
                handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }, 450)
            }

            IslandContent.Controls.Action.LOCK -> {
                IslandStore.dismissTransient()
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }

            IslandContent.Controls.Action.TIMER -> {
                IslandStore.dismissTransient()
                val minutes = Tweaks.f("timer_default_min").coerceAtLeast(1f)
                IslandTools.startTimer(this, (minutes * 60_000f).toLong())
            }

            IslandContent.Controls.Action.STOPWATCH -> {
                IslandStore.dismissTransient()
                IslandTools.startStopwatch(this)
            }
        }
    }

    // --- Quick shot --------------------------------------------------------------------------

    /** Counts 3-2-1 on the island, then hands over to [QuickShotActivity] to take the photo. */
    private var quickShotRunning = false

    private fun startQuickShot() {
        if (quickShotRunning) return
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            // The activity asks for the permission; the next tap on Quick shot then works.
            launchQuickShot(permissionOnly = true)
            return
        }
        quickShotRunning = true
        quickShotCountdown(Tweaks.f("qs_delay").toInt())
    }

    private fun quickShotCountdown(left: Int) {
        if (left <= 0) {
            quickShotRunning = false
            launchQuickShot(permissionOnly = false)
            return
        }
        IslandStore.showStatus(IslandContent.Status(IslandContent.Status.Kind.CAMERA, left.toString()))
        handler.postDelayed({ quickShotCountdown(left - 1) }, 1_000)
    }

    private fun launchQuickShot(permissionOnly: Boolean) {
        val intent = Intent(this, QuickShotActivity::class.java)
            .putExtra(QuickShotActivity.EXTRA_PERMISSION_ONLY, permissionOnly)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching { startActivity(intent) }
    }

    // --- Replies -----------------------------------------------------------------------------

    override fun onSendReply(peek: IslandContent.Peek, text: String) {
        val reply = peek.reply ?: return
        val fillIn = Intent()
        RemoteInput.addResultsToIntent(
            arrayOf(reply.remoteInput),
            fillIn,
            Bundle().apply { putCharSequence(reply.remoteInput.resultKey, text) },
        )
        RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT)
        send(reply.intent, fillIn)
    }

    /**
     * The drawing window is normally not focusable, so it never steals focus from apps. While
     * a reply is being typed it must take focus to get the keyboard.
     */
    override fun setKeyboardFocus(focused: Boolean) {
        val view = island ?: return
        drawParams.flags = if (focused) {
            drawParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            drawParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (view.parent != null) windowManager.updateViewLayout(view, drawParams)
        val imm = getSystemService(InputMethodManager::class.java)
        if (focused) {
            // The window needs a frame to become focused before the keyboard can attach.
            view.postDelayed({ view.findFocus()?.let { imm.showSoftInput(it, InputMethodManager.SHOW_IMPLICIT) } }, 150)
        } else {
            imm.hideSoftInputFromWindow(view.windowToken, 0)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            updateStatusBarVisibility()
            scanStatusBar()
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        // Only full activities change the foreground app; dialogs, the keyboard and the
        // notification shade also fire this event and should be ignored.
        if (pkg == packageName || pkg == SYSTEM_UI || !isActivity(ComponentName(pkg, cls))) return
        if (pkg == foregroundPackage) return
        foregroundPackage = pkg
        updateSuppressed()
    }

    /**
     * Fullscreen detection. The overlay can't use its own insets for this: Android strips
     * status bar insets from windows layered above the status bar. Instead, look for the status
     * bar in the window list. It drops out of the list while an app is immersive.
     */
    private fun updateStatusBarVisibility() {
        val screenWidth = resources.displayMetrics.widthPixels
        val bounds = Rect()
        statusBarVisible = windows.any { window ->
            if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM) return@any false
            window.getBoundsInScreen(bounds)
            bounds.top <= 0 && bounds.bottom > 0 && bounds.width() >= screenWidth * 0.8f
        }
        updateSuppressed()
    }

    private fun isActivity(component: ComponentName) = activityCache.getOrPut(component) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getActivityInfo(component, PackageManager.ComponentInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getActivityInfo(component, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateGeometry()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        tearDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        tearDown()
        super.onDestroy()
    }

    private fun tearDown() {
        val view = island ?: return
        island = null
        isRunning = false
        handler.removeCallbacks(statusBarScan)
        runCatching { getSystemService(CameraManager::class.java).unregisterTorchCallback(torchCallback) }
        IslandStore.removeListener(storeListener)
        Shelf.removeListener(shelfListener)
        prefs.unregisterListener(prefsListener)
        runCatching { unregisterReceiver(systemReceiver) }
        listeningToBluetooth = null
        runCatching { windowManager.removeView(view) }
        touchView?.let { runCatching { windowManager.removeView(it) } }
        touchView = null
    }

    // The island no longer reacts to the status bar icons: it always keeps the same position
    // and shape around the camera. (Scanning is off; [StatusBarScanner] is simply not called.)
    private fun scheduleStatusBarScan() {
        handler.removeCallbacks(statusBarScan)
    }

    private fun scanStatusBar() {
        island?.freeSpan = null
    }

    private fun updateGeometry() {
        val view = island ?: return
        val g = NotchGeometry.compute(this, prefs)
        geometry = g
        // Tall enough for the biggest expanded card plus spring overshoot, and in landscape
        // down past the camera on the side edge.
        val height = maxOf(g.expandedTop + g.dp(MAX_ISLAND_HEIGHT_DP), g.cameraY + g.compactHeight * 3).toInt()
        if (drawParams.height != height) {
            drawParams.height = height
            if (view.parent != null) windowManager.updateViewLayout(view, drawParams)
        }
        view.setGeometry(g)
    }

    private fun updateSuppressed() {
        val fullscreen = prefs.hideInFullscreen && !statusBarVisible
        val excluded = foregroundPackage in prefs.excludedPackages
        island?.suppressed = fullscreen || excluded || !prefs.islandEnabled
    }

    // --- IslandView.Host ---------------------------------------------------------------------

    override fun onWindowBoundsChanged(bounds: Rect, touchable: Boolean, watchOutside: Boolean) {
        val view = touchView ?: return
        val params = touchParams
        var flags = BASE_FLAGS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (watchOutside) flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val width = bounds.width().coerceAtLeast(1)
        val height = bounds.height().coerceAtLeast(1)
        if (params.x == bounds.left && params.y == bounds.top && params.width == width &&
            params.height == height && params.flags == flags
        ) return
        params.x = bounds.left
        params.y = bounds.top
        params.width = width
        params.height = height
        params.flags = flags
        if (view.parent != null) windowManager.updateViewLayout(view, params)
    }

    private fun overlayParams(title: String, flags: Int) = WindowManager.LayoutParams(
        1,
        1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        windowAnimations = 0
        this.title = title
    }

    /** Invisible view in the touch window; hands touches to the island in screen coordinates. */
    @SuppressLint("ViewConstructor")
    private class TouchForwarder(context: Context, private val island: IslandView) : View(context) {
        private val location = IntArray(2)

        @SuppressLint("ClickableViewAccessibility")
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) return island.dispatchScreenTouch(event)
            getLocationOnScreen(location)
            event.offsetLocation(location[0].toFloat(), location[1].toFloat())
            return island.dispatchScreenTouch(event)
        }
    }

    override fun onOpen(content: IslandContent) {
        val opened = when (content) {
            is IslandContent.Media -> content.controller.sessionActivity?.let(::send) == true
            is IslandContent.Ongoing -> content.contentIntent?.let(::send) == true
            is IslandContent.Peek -> content.contentIntent?.let(::send) == true
            else -> false
        }
        val isSynthetic = (content is IslandContent.Peek && content.isTest) ||
            (content is IslandContent.Ongoing && content.isTest) ||
            (content is IslandContent.Media && content.isTest)
        if (!opened && !isSynthetic) content.packageName?.let(::launchApp)
    }

    override fun onAction(intent: PendingIntent) {
        send(intent)
    }

    private fun send(intent: PendingIntent, fillIn: Intent? = null): Boolean = try {
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Bound accessibility services may start activities from the background, but on
            // Android 14+ the sender has to opt in explicitly.
            @Suppress("DEPRECATION")
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else {
            null
        }
        intent.send(this, 0, fillIn, null, null, null, options)
        true
    } catch (_: PendingIntent.CanceledException) {
        false
    }

    private fun launchApp(pkg: String) {
        val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(launch) }
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"
        private const val MAX_ISLAND_HEIGHT_DP = 300f
        private const val STATUS_BAR_SCAN_MS = 2_000L

        /** Quick shot: seconds between the tap and the photo. */
        private const val QUICK_SHOT_SECONDS = 3

        /** Marks drags that started from the shelf, so the island doesn't catch its own drag. */
        private val OWN_DRAG = Any()

        /** Hidden but stable broadcast with a headset's battery level (HFP / BLE battery). */
        private const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        private const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
        private const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

        /** Whether the overlay is live in this process; read by the settings screen. */
        @Volatile
        var isRunning = false
            private set
    }
}