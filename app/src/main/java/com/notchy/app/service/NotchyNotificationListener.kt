package com.notchy.app.service

import com.notchy.app.Tweaks
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.annotation.RequiresApi
import com.notchy.app.Prefs
import com.notchy.app.R
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore

/**
 * Turns notifications into island content: ongoing ones with progress or a timer become live
 * activities, new alerting ones become peeks. Also owns the media session tracker, which needs
 * notification access to see other apps' sessions.
 */
class NotchyNotificationListener : NotificationListenerService() {

    private val prefs by lazy { Prefs(this) }
    private var media: MediaTracker? = null
    private val alerted = HashSet<String>()
    private val iconCache = HashMap<String, Drawable?>()
    /** Elapsed wall time for active calls that don't publish their own chronometer. */
    private val callStartedAt = HashMap<String, Long>()()

    override fun onListenerConnected() {
        instance = this
        // Whatever is already in the shade becomes live activities, but doesn't peek.
        runCatching { activeNotifications }.getOrNull()?.forEach {
            alerted += it.key
            handle(it, rankingMap = null)
        }
        media = MediaTracker(this, ComponentName(this, NotchyNotificationListener::class.java))
            .also { it.start() }
    }

    override fun onListenerDisconnected() {
        instance = null
        media?.stop()
        media = null
        alerted.clear()
        callStartedAt.clear()
        IslandStore.clearNotifications()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        handle(sbn, rankingMap)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        callStartedAt.remove(sbn.packageName)
        alerted -= sbn.key
        IslandStore.removeNotification(sbn.key)
    }

    /** [rankingMap] is null for notifications that were already posted when we connected. */
    private fun handle(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        if (sbn.packageName in IGNORED_PACKAGES) return
        if (sbn.packageName == packageName && !isDebugTestNotification(sbn)) return
        val n = sbn.notification
        // Media gets richer data from its session; group summaries duplicate their children.
        if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val ranking = rankingMap?.let { map -> Ranking().takeIf { map.getRanking(sbn.key, it) } }
        val firstPost = alerted.add(sbn.key)
        // Whether this post makes a sound / buzz, i.e. the app considers it worth interrupting for.
        val alerts = rankingMap != null &&
            (firstPost || n.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0) &&
            (ranking == null || (ranking.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
                ranking.matchesInterruptionFilter() && !ranking.isSuspended))
        val systemPopsUp = systemShowsPopUp(ranking?.importance)

        val callNotification = isCallNotification(n)
        if (sbn.isOngoing || callNotification) {
            val live = toOngoing(sbn)
            if (live == null) {
                IslandStore.removeOngoing(sbn.key)
                return
            }
            IslandStore.putOngoing(live)
            // Apple: an alerting update to a Live Activity shows its expanded presentation.
            // Skipped when Android shows its own pop-up for it, to avoid duplicates.
            if (alerts && !firstPost && !systemPopsUp) IslandStore.alert(sbn.key)
            return
        }
        // An activity that finished (e.g. a completed download) is no longer ongoing.
        IslandStore.removeOngoing(sbn.key)
        if (!alerts) return

        val (title, text, redacted) = visibleText(sbn) ?: return
        if (title.isBlank() && text.isBlank()) return
        val logo = logoOf(n)
        // Replying needs the phone unlocked, like the system's own inline reply.
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val reply = if (locked || redacted) null else replyOf(n)
        IslandStore.showPeek(
            IslandContent.Peek(
                notificationKey = sbn.key,
                packageName = sbn.packageName,
                // A contact photo can be as revealing as the message, so drop it when redacted.
                icon = if (redacted) null else n.getLargeIcon()?.loadDrawable(this),
                title = title,
                text = text,
                contentIntent = n.contentIntent,
                compact = systemPopsUp,
                accentColor = n.color,
                logo = logo ?: appIcon(sbn),
                reply = reply,
                smartReplies = if (reply == null) emptyList() else smartRepliesOf(reply, ranking),
            ),
        )
    }

    /**
     * What the peek may show. Apple: avoid sensitive information where casual observers can
     * see it. On the lock screen this follows each notification's visibility, the system
     * "show sensitive content" setting and Notchy's own "hide content when locked" option.
     * Returns null when nothing should show at all.
     */
    private fun visibleText(sbn: StatusBarNotification): Triple<String, String, Boolean>? {
        val n = sbn.notification
        val title = n.extras.text(Notification.EXTRA_TITLE).ifBlank { appLabel(sbn.packageName) }
        val text = notificationBody(sbn)
        if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) return Triple(title, text, false)
        if (n.visibility == Notification.VISIBILITY_SECRET) return null

        val systemHidesPrivate = Settings.Secure.getInt(contentResolver, ALLOW_PRIVATE_SETTING, 1) == 0
        val hide = prefs.hideContentWhenLocked ||
            (n.visibility == Notification.VISIBILITY_PRIVATE && systemHidesPrivate)
        if (!hide) return Triple(title, text, false)
        val public = n.publicVersion?.extras
        return Triple(
            public?.text(Notification.EXTRA_TITLE).orEmpty().ifBlank { appLabel(sbn.packageName) },
            public?.text(Notification.EXTRA_TEXT).orEmpty().ifBlank { notificationBody(sbn).ifBlank { getString(R.string.new_notification) } },
            true,
        )
    }

    /**
     * MessagingStyle notifications (including Instagram DMs on supported versions)
     * can store the actual message in EXTRA_MESSAGES rather than EXTRA_TEXT.
     */
    private fun notificationBody(sbn: StatusBarNotification): String {
        val extras = sbn.notification.extras
        val latest = runCatching {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.mapNotNull { it as? Bundle }
                ?.mapNotNull { it.getCharSequence("text")?.toString()?.trim()?.takeIf(String::isNotBlank) }
                ?.lastOrNull()
        }.getOrNull()
        if (!latest.isNullOrBlank()) return latest
        return sequenceOf(
            extras.text(Notification.EXTRA_TEXT),
            extras.text(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty(),
            extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString().orEmpty(),
        ).map(String::trim).firstOrNull(String::isNotBlank).orEmpty()
    }
    /**
     * Whether Android will show its own heads-up pop-up for a notification of [importance].
     * Third-party apps can't suppress that pop-up, so the island shows a small chip instead
     * of a second banner. Turning off "Pop on screen" for a channel lowers its importance,
     * which brings back the full island banner for it.
     */
    private fun systemShowsPopUp(importance: Int?): Boolean {
        val headsUpEnabled = Settings.Global.getInt(contentResolver, HEADS_UP_SETTING, 1) != 0
        return headsUpEnabled && (importance ?: NotificationManager.IMPORTANCE_DEFAULT) >= NotificationManager.IMPORTANCE_HIGH
    }

    private fun toOngoing(sbn: StatusBarNotification): IslandContent.Ongoing? {
        val n = sbn.notification
        val extras = n.extras
        var progress = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        var progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        var indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        liveProgressOf(n)?.let { live ->
            progress = live.progress
            progressMax = live.max
            indeterminate = live.indeterminate
        }
        val chronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val isCall = isCallNotification(n)
        val liveCategory = n.category in LIVE_CATEGORIES || isCall
        val criticalText = criticalTextOf(n)
        // Downloads (progress bar, time left) are not shown on the island unless turned on in
        // Customize. Timers, navigation, calls and Live Updates are unaffected.
        val isDownload = !isCall && (progressMax > 0 || indeterminate || n.category == Notification.CATEGORY_PROGRESS) &&
            !chronometer && !isLiveUpdate(n) &&
            n.category != Notification.CATEGORY_CALL && n.category != Notification.CATEGORY_NAVIGATION
        if (isDownload && !Tweaks.b("show_downloads")) return null
        // Plain foreground-service notifications (VPNs, "running in background") don't count;
        // Android 16 Live Updates always do.
        if (!isCall && progressMax <= 0 && !indeterminate && !chronometer && !liveCategory &&
            criticalText == null && !isLiveUpdate(n)
        ) return null

        val incomingCall = isCall && n.actions.orEmpty().any { action ->
            action.title?.toString()?.contains(
                Regex("answer|accept|rispondi|accetta", RegexOption.IGNORE_CASE),
            ) == true
        }
        val callChronometerBase = when {
            !isCall -> if (chronometer) n.`when` else null
            incomingCall -> null
            chronometer -> callStartedAt.getOrPut(sbn.packageName) {
                n.`when`.takeIf { it > 0L } ?: System.currentTimeMillis()
            }
            else -> callStartedAt.getOrPut(sbn.packageName) { System.currentTimeMillis() }
        }
        if (isCall && incomingCall) callStartedAt.remove(sbn.packageName)
        val title = extras.text(Notification.EXTRA_TITLE).ifBlank {
            if (isCall) getString(if (incomingCall) R.string.call_incoming else R.string.call_active) else appLabel(sbn.packageName)
        }
        val text = extras.text(Notification.EXTRA_TEXT).ifBlank {
            if (isCall) getString(if (incomingCall) R.string.call_incoming else R.string.call_active) else ""
        }
        // Turn-by-turn navigation (Google Maps and others): the large icon is the next
        // maneuver's arrow, and the distance to it is in the title or text.
        val navigating = n.category == Notification.CATEGORY_NAVIGATION
        val maneuver = if (navigating) runCatching { n.getLargeIcon()?.loadDrawable(this) }.getOrNull() else null
        val distance = if (navigating) DISTANCE.find(title)?.value ?: DISTANCE.find(text)?.value else null
        val eta = extras.text(Notification.EXTRA_SUB_TEXT)
        val mark = logoOf(n)
        // The distance already shows big beside the camera; when it's the whole title, lead
        // with the instruction instead ("Turn right onto MG Road", then "12 min · 4.2 km").
        val titleIsDistance = distance != null && title.trim().equals(distance.trim(), ignoreCase = true)
        val shownTitle = if (titleIsDistance && text.isNotBlank()) text else title
        val shownText = when {
            !navigating -> text
            titleIsDistance -> eta
            else -> listOf(text, eta).filter { it.isNotBlank() }.joinToString(" · ")
        }
        return IslandContent.Ongoing(
            notificationKey = sbn.key,
            packageName = sbn.packageName,
            logo = maneuver ?: mark ?: appIcon(sbn),
            logoTinted = maneuver != null || mark != null,
            title = shownTitle,
            text = shownText,
            progress = progress,
            progressMax = progressMax,
            indeterminate = indeterminate,
            chronometerBase = callChronometerBase,
            countDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN),
            accentColor = n.color,
            contentIntent = n.contentIntent ?: n.fullScreenIntent,
            actions = actionsOf(n, isCall),
            isCall = isCall,
            isIncomingCall = incomingCall,
            criticalText = if (isCall) getString(R.string.call_short_label) else criticalText ?: distance?.replace(Regex("""\s+"""), " "),
        )
    }

    /** The notification's inline-reply action (free-form text), preferring one marked as reply. */
    private fun replyOf(n: Notification): IslandContent.Reply? {
        val candidates = n.actions.orEmpty().filter { action ->
            action.actionIntent != null && action.remoteInputs.orEmpty().any { it.allowFreeFormInput }
        }
        val action = candidates.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }
            ?: candidates.firstOrNull()
            ?: return null
        val input = action.remoteInputs.first { it.allowFreeFormInput }
        return IslandContent.Reply(
            label = input.label?.toString()?.takeIf { it.isNotBlank() } ?: action.title.toString(),
            intent = action.actionIntent,
            remoteInput = input,
        )
    }

    /** Up to three quick replies: the app's own choices first, then the system's suggestions. */
    private fun smartRepliesOf(reply: IslandContent.Reply, ranking: Ranking?): List<String> =
        (reply.remoteInput.choices.orEmpty().map { it.toString() } +
            ranking?.smartReplies.orEmpty().map { it.toString() })
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= MAX_SMART_REPLY_LENGTH }
            .distinct()
            .take(MAX_SMART_REPLIES)

    // --- Android 16 Live Updates -------------------------------------------------------------

    /** Whether the app asked for (or was granted) a promoted Live Update. */
    private fun isLiveUpdate(n: Notification): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
        return n.flags and Notification.FLAG_PROMOTED_ONGOING != 0 ||
            n.extras.getBoolean(EXTRA_REQUEST_PROMOTED_ONGOING)
    }

    /** The few characters the app wants in status bar chips, e.g. "5 min" or "Arriving". */
    private fun criticalTextOf(n: Notification): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return null
        // Guarded with runCatching in case an early Android 16 build lacks the method.
        return runCatching { n.shortCriticalText }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private data class LiveProgress(val progress: Int, val max: Int, val indeterminate: Boolean)

    /**
     * Live Updates usually use [Notification.ProgressStyle], which keeps its progress in its
     * own structure rather than the classic progress extras. Recover it when present.
     */
    private fun liveProgressOf(n: Notification): LiveProgress? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) progressStyleProgress(n) else null

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun progressStyleProgress(n: Notification): LiveProgress? {
        if (n.extras.getString(Notification.EXTRA_TEMPLATE) != Notification.ProgressStyle::class.java.name) return null
        val style = runCatching { Notification.Builder.recoverBuilder(this, n).style as? Notification.ProgressStyle }
            .getOrNull() ?: return null
        return LiveProgress(style.progress, style.progressMax, style.isProgressIndeterminate)
    }

    /** Debug builds show their own test live activity (see LiveActivityTestActivity). */
    private fun isDebugTestNotification(sbn: StatusBarNotification) =
        applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && sbn.tag == "notchy-debug"

    /** The app's monochrome logo mark: its notification small icon. */
    private fun logoOf(n: Notification): Drawable? = runCatching { n.smallIcon?.loadDrawable(this) }.getOrNull()

    /**
     * Apple: keep interactivity to simple, essential actions, ideally one or two. Actions that
     * need typed input (inline reply) don't fit the island and are left out.
     */
    private fun actionsOf(n: Notification, isCall: Boolean = false): List<IslandContent.Action> {
        val actions = n.actions.orEmpty().filter {
            it.actionIntent != null && !it.title.isNullOrBlank() && it.remoteInputs.isNullOrEmpty()
        }
        if (!isCall) {
            return actions.take(MAX_ACTIONS).map { IslandContent.Action(it.title.toString(), it.actionIntent) }
        }

        val decline = actions.firstOrNull {
            it.title.toString().contains(Regex("decline|reject|rifiuta|rifiutare", RegexOption.IGNORE_CASE))
        }
        val answer = actions.firstOrNull {
            it.title.toString().contains(Regex("answer|accept|rispondi|accetta", RegexOption.IGNORE_CASE))
        }
        val selected = if (answer != null) {
            listOfNotNull(decline, answer)
        } else {
            // An active call generally exposes one end-call action.
            listOfNotNull(actions.firstOrNull { it !== decline } ?: actions.firstOrNull())
        }
        return selected.distinct().take(MAX_ACTIONS)
            .map { IslandContent.Action(it.title.toString(), it.actionIntent) }
    }

    private fun isCallNotification(n: Notification): Boolean {
        val template = n.extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        return n.category == Notification.CATEGORY_CALL ||
            template == "android.app.Notification\$CallStyle"
    }

    private fun appIcon(sbn: StatusBarNotification): Drawable? = iconCache.getOrPut(sbn.packageName) {
        try {
            packageManager.getApplicationIcon(sbn.packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            sbn.notification.smallIcon?.loadDrawable(this)?.mutate()?.apply { setTint(0xFFFFFFFF.toInt()) }
        }
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        ""
    }

    private fun android.os.Bundle.text(key: String) = getCharSequence(key)?.toString()?.trim().orEmpty()

    companion object {
        /** The connected listener, if notification access is on. Main thread only. */
        private var instance: NotchyNotificationListener? = null

        /** Do Not Disturb (Focus) is on in any form. */
        fun isDndOn(): Boolean =
            (instance?.currentInterruptionFilter ?: INTERRUPTION_FILTER_ALL) > INTERRUPTION_FILTER_ALL

        /**
         * Notification listeners may change Do Not Disturb without the separate DND-access
         * permission. "On" means priority only, matching the system's own toggle.
         */
        fun setDnd(on: Boolean) {
            instance?.requestInterruptionFilter(if (on) INTERRUPTION_FILTER_PRIORITY else INTERRUPTION_FILTER_ALL)
        }

        private const val MAX_ACTIONS = 2
        private const val MAX_SMART_REPLIES = 3
        private const val MAX_SMART_REPLY_LENGTH = 24

        /** A distance like "350 m", "1.2 km", "0.5 mi" or "500 ft". */
        private val DISTANCE = Regex("""\b\d+(?:[.,]\d+)?\s?(?:km|m|mi|ft|yd)\b""", RegexOption.IGNORE_CASE)

        /** Extra behind Notification.Builder.setRequestPromotedOngoing (Android 16). */
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

        /** Secure setting behind "Show sensitive content" on the lock screen. */
        private const val ALLOW_PRIVATE_SETTING = "lock_screen_allow_private_notifications"

        /** Hidden global setting behind the system's heads-up pop-ups; readable by any app. */
        private const val HEADS_UP_SETTING = "heads_up_notifications_enabled"
        private val IGNORED_PACKAGES = setOf("android", "com.android.systemui")
        private val LIVE_CATEGORIES = setOf(
            Notification.CATEGORY_CALL,
            Notification.CATEGORY_NAVIGATION,
            Notification.CATEGORY_STOPWATCH,
            Notification.CATEGORY_PROGRESS,
        )
    }
}
