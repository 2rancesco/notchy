package com.notchy.app.island

import com.notchy.app.Tweaks
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * In-process hub between the services that produce content (notifications, media, battery)
 * and the overlay that displays it. Main thread only.
 *
 * Priority: transient (peek / status / controls) > priority apps > playing media > newest
 * ongoing activity > recently paused media. Like the Dynamic Island, two activities can show at
 * once: the first is [Snapshot.primary], the next one [Snapshot.secondary] (a detached bubble).
 */
object IslandStore {

    data class Enabled(
        val media: Boolean = true,
        val notifications: Boolean = true,
        val charging: Boolean = true,
        val ongoing: Boolean = true,
        val ringer: Boolean = true,
        val unlock: Boolean = true,
        val batteryAlerts: Boolean = true,
        val devices: Boolean = true,
        /** Apps that may not use the island at all. */
        val blocked: Set<String> = emptySet(),
        /** Apps whose activities take the front of the island over others. */
        val priority: Set<String> = emptySet(),
    )

    data class Snapshot(
        val primary: IslandContent? = null,
        val secondary: IslandContent? = null,
        /** Key of an activity that just had an alerting update and should expand briefly. */
        val alertKey: String? = null,
        /** Notification peeks waiting behind the one showing. */
        val queuedPeeks: Int = 0,
        /** Activities beyond the main island and companion bubble. */
        val hiddenActivities: Int = 0,
    )

    fun interface Listener {
        fun onChanged(snapshot: Snapshot)
    }

    /** How long an alerting update keeps its activity expanded. */
    private val ALERT_MS: Long get() = Tweaks.ms("alert_s")

    /** Paused media stays on the island this long before it gets out of the way. */
    private val PAUSED_MEDIA_GRACE_MS: Long get() = (Tweaks.f("media_grace") * 60_000f).toLong()

    private val PEEK_MS: Long get() = Tweaks.ms("peek_s")
    private val COMPACT_PEEK_MS: Long get() = Tweaks.ms("compact_peek_s")

    /** With more peeks waiting, each one gets at least this long before the next. */
    private val QUEUED_PEEK_MS: Long get() = Tweaks.ms("queued_peek_s")
    private val CONTROLS_MS: Long get() = Tweaks.ms("controls_s")
    private val DEVICE_MS: Long get() = Tweaks.ms("device_s")

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<Listener>()

    private var media: IslandContent.Media? = null
    private var testMedia: IslandContent.Media? = null
    private var testTransient: IslandContent? = null
    private var testExpandedKey: String? = null
    private var testTransientPinned = false
    private var testMediaPinned = false
    private var mediaPausedAt = 0L
    private val ongoing = LinkedHashMap<String, IslandContent.Ongoing>()
    /** The user's preferred activity remains primary while it is still running. */
    private var preferredActivityKey: String? = null

    private data class Transient(val content: IslandContent, val durationMs: Long)

    private val transientQueue = ArrayDeque<Transient>()
    private var currentTransient: IslandContent? = null
    private var transientShownAt = 0L
    private var currentTransientDurationMs = 0L
    private var pinned = false
    private val endTransient = Runnable { advanceTransient() }
    private val endTestTransient = Runnable {
        testTransient = null
        testExpandedKey = null
        testTransientPinned = false
        publish()
    }
    private val endTestMedia = Runnable {
        testMedia = null
        testMediaPinned = false
        publish()
    }
    private val reevaluate = Runnable { publish() }

    private var alertKey: String? = null
    private val endAlert = Runnable {
        alertKey = null
        publish()
    }

    var enabled = Enabled()
        set(value) {
            if (field == value) return
            field = value
            publish()
        }

    var current = Snapshot()
        private set

    fun addListener(listener: Listener) {
        listeners += listener
        listener.onChanged(current)
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    // --- Activities --------------------------------------------------------------------------

    fun setMedia(content: IslandContent.Media?) {
        val previous = media
        val wasPlaying = previous?.isPlaying == true
        if (content?.isPlaying == true && (previous?.key != content.key || !wasPlaying)) {
            preferredActivityKey = null
        }
        if (content != null && !content.isPlaying && (wasPlaying || previous?.key != content.key)) {
            mediaPausedAt = SystemClock.elapsedRealtime()
        }
        media = content
        publish()
    }

    fun putOngoing(content: IslandContent.Ongoing) {
        // Preserve insertion order on ordinary progress updates. Notifications are often
        // reposted every second; moving them would make the companion bubble flicker.
        val isNew = content.notificationKey !in ongoing
        ongoing[content.notificationKey] = content
        // A newly arriving call is urgent and takes the main position.
        if (isNew) preferredActivityKey = null
        publish()
    }

    /** Makes an active item primary. The island can then cycle through the complete stack. */
    fun promoteActivity(key: String): Boolean {
        val exists = media?.key == key || ongoing.values.any { it.key == key }
        if (!exists) return false
        preferredActivityKey = key
        publish()
        return true
    }

    /**
     * An ongoing activity had an update worth interrupting for (it alerted). Like a Live
     * Activity alert, the island shows its expanded presentation for a few seconds.
     */
    fun alert(notificationKey: String) {
        alertKey = "ongoing:$notificationKey"
        handler.removeCallbacks(endAlert)
        handler.postDelayed(endAlert, ALERT_MS)
        publish()
    }

    /** The user interacted with an alerting activity; stop treating it as an alert. */
    fun clearAlert() {
        if (alertKey == null) return
        handler.removeCallbacks(endAlert)
        alertKey = null
        publish()
    }

    fun removeOngoing(notificationKey: String) {
        if (ongoing.remove(notificationKey) != null) publish()
    }

    fun removeNotification(notificationKey: String) {
        val removedOngoing = ongoing.remove(notificationKey) != null
        val peek = currentTransient as? IslandContent.Peek
        if (peek?.notificationKey == notificationKey && !pinned) {
            advanceTransient()
            return
        }
        transientQueue.removeAll { (it.content as? IslandContent.Peek)?.notificationKey == notificationKey }
        if (removedOngoing) publish()
    }

    fun clearNotifications() {
        // Notification listener disconnects must not erase Notchy's own timer tools.
        ongoing.keys.filterNot { it.startsWith("local-tool-") }.forEach(ongoing::remove)
        transientQueue.removeAll { it.content is IslandContent.Peek }
        if (currentTransient is IslandContent.Peek) advanceTransient() else publish()
    }

    // --- Transient content -------------------------------------------------------------------

    /**
     * Shows a notification peek. A new notification from the app already peeking replaces it
     * in place with a count ("3 new"), rather than queueing a banner per message.
     * [force] shows it even with notification peeks turned off (used by the test button).
     */
    fun showPeek(content: IslandContent.Peek, force: Boolean = false) {
        if (!force && (!enabled.notifications || content.packageName in enabled.blocked)) return
        val showing = currentTransient as? IslandContent.Peek
        if (showing != null && !pinned &&
            (showing.notificationKey == content.notificationKey || showing.packageName == content.packageName)
        ) {
            val count = if (showing.notificationKey == content.notificationKey) showing.count else showing.count + 1
            currentTransient = content.copy(count = count, compact = content.compact && showing.compact)
            restartTimer(content.duration())
            publish()
            return
        }
        transientQueue.removeAll { (it.content as? IslandContent.Peek)?.notificationKey == content.notificationKey }
        enqueueTransient(content, content.duration())
    }

    /** Swipe up on a notification: dismiss only that preview and preserve the queue. */
    fun dismissPeek(notificationKey: String) {
        val testPeek = testTransient as? IslandContent.Peek
        if (testPeek?.notificationKey == notificationKey) {
            clearTestPreviews()
            return
        }

        transientQueue.removeAll {
            (it.content as? IslandContent.Peek)?.notificationKey == notificationKey
        }
        if ((currentTransient as? IslandContent.Peek)?.notificationKey == notificationKey) {
            dismissTransient()
        }
    }

    /** Clears all queued notification previews when a caller explicitly requests it. */
    fun dismissAllPeeks() {
        transientQueue.removeAll { it.content is IslandContent.Peek }
        if (currentTransient is IslandContent.Peek) dismissTransient()
    }

    fun showCharging(level: Int) {
        if (!enabled.charging) return
        transientQueue.removeAll { it.content is IslandContent.Charging }
        enqueueTransient(IslandContent.Charging(level), Tweaks.ms("charging_s"))
    }

    fun showStatus(status: IslandContent.Status) {
        val allowed = when (status.kind) {
            IslandContent.Status.Kind.RING, IslandContent.Status.Kind.VIBRATE, IslandContent.Status.Kind.SILENT -> enabled.ringer
            IslandContent.Status.Kind.UNLOCK -> enabled.unlock
            IslandContent.Status.Kind.SHELF, IslandContent.Status.Kind.SHELF_FAILED, IslandContent.Status.Kind.CAMERA -> true
            else -> enabled.batteryAlerts
        }
        if (!allowed) return
        // Unlock is time-sensitive: show it immediately rather than making it wait behind a
        // notification or another transient. Put the interrupted item back at the front of the
        // queue with only its remaining time, so it can resume afterwards.
        if (status.kind == IslandContent.Status.Kind.UNLOCK) {
            transientQueue.removeAll { it.content is IslandContent.Status }
            val covered = currentTransient
            if (covered != null && covered.key != status.key) {
                val elapsed = SystemClock.elapsedRealtime() - transientShownAt
                val remaining = if (pinned) currentTransientDurationMs
                    else (currentTransientDurationMs - elapsed).coerceAtLeast(0L)
                if (remaining >= 300L) transientQueue.addFirst(Transient(covered, remaining))
            }
            showNow(status, status.duration())
            return
        }

        // Flipping the ringer switch repeatedly replaces the previous moment instead of queueing.
        transientQueue.removeAll { it.content is IslandContent.Status }
        if (currentTransient is IslandContent.Status) {
            showNow(status, status.duration())
            return
        }
        enqueueTransient(status, status.duration())
    }

    /**
     * Test previews sit above the real event queue without deleting or replacing real content.
     * This makes it safe to test a scenario while music or notifications are active.
     */
    fun showTestContent(content: IslandContent, durationMs: Long, expand: Boolean = false) {
        testTransient = content
        testExpandedKey = content.key.takeIf { expand }
        testTransientPinned = false
        handler.removeCallbacks(endTestTransient)
        handler.postDelayed(endTestTransient, durationMs)
        publish()
    }

    fun clearTestPreviews() {
        handler.removeCallbacks(endTestTransient)
        val changed = testTransient != null || testExpandedKey != null || testTransientPinned
        testTransient = null
        testExpandedKey = null
        testTransientPinned = false
        if (changed) publish()
    }

    /** Temporarily puts a synthetic media session in front of real playback. */
    fun showTestMedia(content: IslandContent.Media, durationMs: Long) {
        testMedia = content
        testMediaPinned = false
        handler.removeCallbacks(endTestMedia)
        handler.postDelayed(endTestMedia, durationMs)
        publish()
    }

    /** Updates the visible fake player after its local MediaSession receives a control action. */
    fun updateTestMedia(content: IslandContent.Media) {
        if (testMedia?.key != content.key) return
        testMedia = content
        publish()
    }

    fun clearTestMedia() {
        handler.removeCallbacks(endTestMedia)
        if (testMedia == null) return
        testMedia = null
        testMediaPinned = false
        publish()
    }

    /** Headphones connected, or their battery level arrived a moment later. */
    fun showDevice(device: IslandContent.Device) {
        if (!enabled.devices) return
        val showing = currentTransient as? IslandContent.Device
        if (showing?.address == device.address) {
            currentTransient = device
            publish()
            return
        }
        transientQueue.removeAll { (it.content as? IslandContent.Device)?.address == device.address }
        enqueueTransient(device, DEVICE_MS)
    }

    /** Long-press on the idle island: quick controls, shown straight away. */
    fun showControls(controls: IslandContent.Controls) = showNow(controls, CONTROLS_MS)

    /** Refreshes the quick controls' toggle states if they're showing. */
    fun updateControls(controls: IslandContent.Controls) {
        if (currentTransient !is IslandContent.Controls) return
        currentTransient = controls
        publish()
    }

    /** Keeps live content or an interactive test preview on screen while the user is using it. */
    fun extendTransient() {
        if (testTransient != null && !testTransientPinned) {
            handler.removeCallbacks(endTestTransient)
            handler.postDelayed(endTestTransient, TEST_INTERACTION_MS)
            return
        }
        if (testMedia != null && !testMediaPinned) {
            handler.removeCallbacks(endTestMedia)
            handler.postDelayed(endTestMedia, TEST_INTERACTION_MS)
            return
        }
        val c = currentTransient ?: return
        if (!pinned) restartTimer(if (c is IslandContent.Controls) CONTROLS_MS else PEEK_MS)
    }

    /** Holds live content or a test preview on screen while the user types a reply. */
    fun pinTransient(pin: Boolean) {
        if (testTransient != null) {
            if (testTransientPinned == pin) return
            testTransientPinned = pin
            handler.removeCallbacks(endTestTransient)
            if (!pin) handler.postDelayed(endTestTransient, TEST_INTERACTION_MS)
            return
        }
        if (testMedia != null) {
            if (testMediaPinned == pin) return
            testMediaPinned = pin
            handler.removeCallbacks(endTestMedia)
            if (!pin) handler.postDelayed(endTestMedia, TEST_INTERACTION_MS)
            return
        }
        if (pinned == pin) return
        pinned = pin
        if (pin) handler.removeCallbacks(endTransient) else restartTimer(1_500)
    }

    /** Shows an empty pill so the user can see where it sits while calibrating. */
    fun showPreview() {
        if (currentTransient == IslandContent.CalibrationPreview) {
            restartTimer(2_500)
            return
        }
        transientQueue.removeAll { it.content == IslandContent.CalibrationPreview }
        showNow(IslandContent.CalibrationPreview, 2_500)
    }

    /** Updates an interactive test Live Activity without replacing the real activity queue. */
    fun updateTestOngoing(transform: (IslandContent.Ongoing) -> IslandContent.Ongoing) {
        val currentTest = testTransient as? IslandContent.Ongoing ?: return
        if (!currentTest.isTest) return
        testTransient = transform(currentTest)
        publish()
    }

    /** Called when the user dismisses or opens the transient content. */
    fun dismissTransient() {
        if (testTransient != null) {
            clearTestPreviews()
            return
        }
        pinned = false
        if (currentTransient != null) advanceTransient()
    }

    /** Puts [content] up immediately, ahead of anything queued. */
    private fun showNow(content: IslandContent, durationMs: Long) {
        pinned = false
        transientQueue.addFirst(Transient(content, durationMs))
        advanceTransient()
    }

    private fun enqueueTransient(content: IslandContent, durationMs: Long) {
        transientQueue.addLast(Transient(content, durationMs))
        if (currentTransient == null) {
            advanceTransient()
        } else {
            // Something else is waiting: let the current peek finish sooner.
            val shown = SystemClock.elapsedRealtime() - transientShownAt
            if (currentTransient is IslandContent.Peek && !pinned) restartTimer((QUEUED_PEEK_MS - shown).coerceAtLeast(300))
            publish()
        }
    }

    private fun advanceTransient() {
        handler.removeCallbacks(endTransient)
        val next = transientQueue.removeFirstOrNull()
        currentTransient = next?.content
        currentTransientDurationMs = next?.durationMs ?: 0L
        transientShownAt = SystemClock.elapsedRealtime()
        if (next != null) {
            val waiting = transientQueue.isNotEmpty() && next.content is IslandContent.Peek
            handler.postDelayed(endTransient, if (waiting) minOf(next.durationMs, QUEUED_PEEK_MS) else next.durationMs)
        }
        publish()
    }

    private fun restartTimer(durationMs: Long) {
        currentTransientDurationMs = durationMs
        handler.removeCallbacks(endTransient)
        handler.postDelayed(endTransient, durationMs)
    }

    private val TEST_INTERACTION_MS = 30_000L

    private fun IslandContent.Peek.duration() = if (compact) COMPACT_PEEK_MS else PEEK_MS

    private fun IslandContent.Status.duration() = when (kind) {
        IslandContent.Status.Kind.UNLOCK -> Tweaks.ms("unlock_s")
        IslandContent.Status.Kind.LOW, IslandContent.Status.Kind.CRITICAL -> Tweaks.ms("battery_alert_s")
        else -> Tweaks.ms("status_s")
    }

    // --- Selection ---------------------------------------------------------------------------

    private fun select(): Snapshot {
        val blocked = enabled.blocked
        val realMedia = media?.takeIf { enabled.media && it.packageName !in blocked }
        // A test player takes precedence for its short preview without modifying real playback.
        val activities = if (testMedia != null) {
            listOf(testMedia!!)
        } else {
            buildList {
                if (realMedia?.isPlaying == true) add(realMedia)
                addAll(
                    ongoing.values.reversed().filter {
                        it.packageName !in blocked &&
                            (enabled.ongoing || it.notificationKey.startsWith("local-tool-"))
                    },
                )
                if (realMedia != null && !realMedia.isPlaying) {
                    val left = mediaPausedAt + PAUSED_MEDIA_GRACE_MS - SystemClock.elapsedRealtime()
                    if (left > 0) {
                        handler.removeCallbacks(reevaluate)
                        handler.postDelayed(reevaluate, left)
                        add(realMedia)
                    }
                }
            }.sortedBy {
                when {
                    (it as? IslandContent.Ongoing)?.isCall == true -> 0
                    it.packageName in enabled.priority -> 1
                    else -> 2
                }
            }
        }

        val preferredIndex = activities.indexOfFirst { it.key == preferredActivityKey }
        if (preferredIndex < 0) preferredActivityKey = null
        val ordered = if (preferredIndex > 0) {
            activities.drop(preferredIndex) + activities.take(preferredIndex)
        } else {
            activities
        }

        val queuedPeeks = transientQueue.count { it.content is IslandContent.Peek }
        val underlying = ordered.firstOrNull()
        testTransient?.let { test ->
            return Snapshot(
                primary = test,
                secondary = underlying?.takeIf { it.key != test.key },
                alertKey = testExpandedKey?.takeIf { it == test.key },
                queuedPeeks = queuedPeeks,
                hiddenActivities = (ordered.size - 1).coerceAtLeast(0),
            )
        }
        val transient = currentTransient
        if (transient != null) {
            return Snapshot(
                primary = transient,
                secondary = underlying?.takeIf { it.key != transient.key },
                queuedPeeks = queuedPeeks,
                hiddenActivities = (ordered.size - 1).coerceAtLeast(0),
            )
        }
        val primary = ordered.getOrNull(0)
        val secondary = ordered.getOrNull(1)
        val alert = alertKey?.takeIf { it == primary?.key || it == secondary?.key }
        val effectiveAlert = testMedia?.key?.takeIf { it == primary?.key } ?: alert
        return Snapshot(
            primary = primary,
            secondary = secondary,
            alertKey = effectiveAlert,
            queuedPeeks = queuedPeeks,
            hiddenActivities = (ordered.size - 2).coerceAtLeast(0),
        )
    }

    private fun publish() {
        val next = select()
        if (next == current) return
        current = next
        listeners.toList().forEach { it.onChanged(next) }
    }
}
