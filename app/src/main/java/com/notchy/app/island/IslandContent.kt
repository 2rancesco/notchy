package com.notchy.app.island

import android.app.PendingIntent
import android.app.RemoteInput
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.session.MediaController
import android.os.SystemClock
import com.notchy.app.shelf.Shelf

/** Something the island can display. */
sealed interface IslandContent {
    /** Stable identity: the island keeps its expanded state while the key stays the same. */
    val key: String
    val packageName: String?

    data class Media(
        override val packageName: String,
        val title: String,
        val artist: String,
        val art: Bitmap?,
        val isPlaying: Boolean,
        val durationMs: Long,
        val positionMs: Long,
        /** [SystemClock.elapsedRealtime] at which [positionMs] was sampled. */
        val positionUpdatedAt: Long,
        val speed: Float,
        val canSkipNext: Boolean,
        val canSkipPrevious: Boolean,
        val canSeek: Boolean,
        val controller: MediaController,
        /** Test media sessions preview the real controls without opening the source app. */
        val isTest: Boolean = false,
        /** True only when a Bluetooth or wired audio output is connected. */
        val hasExternalOutput: Boolean = false,
    ) : IslandContent {
        override val key get() = "media:$packageName"

        fun currentPositionMs(): Long {
            if (!isPlaying || positionUpdatedAt <= 0) return positionMs
            val elapsed = SystemClock.elapsedRealtime() - positionUpdatedAt
            val pos = positionMs + (elapsed * speed).toLong()
            return if (durationMs > 0) pos.coerceIn(0, durationMs) else pos.coerceAtLeast(0)
        }
    }

    /** A button the user can press on an expanded live activity. */
    data class Action(val title: String, val intent: PendingIntent)

    /** An ongoing notification with progress or a timer: downloads, navigation, timers, calls. */
    data class Ongoing(
        val notificationKey: String,
        override val packageName: String,
        /** The app's monochrome logo mark (its notification icon), shown without a container. */
        val logo: Drawable?,
        val title: String,
        val text: String,
        val progress: Int,
        val progressMax: Int,
        val indeterminate: Boolean,
        /** Wall-clock time the chronometer counts from/to, or null if there's no timer. */
        val chronometerBase: Long?,
        val countDown: Boolean,
        val accentColor: Int,
        val contentIntent: PendingIntent?,
        /** At most two of the notification's own actions, e.g. Answer/Decline or Pause. */
        val actions: List<Action> = emptyList(),
        val isCall: Boolean = false,
        val isIncomingCall: Boolean = false,
        /** True for synthetic test activities; interactions must not launch their source app. */
        val isTest: Boolean = false,
        /** False when [logo] is a full-colour icon that mustn't be tinted into a silhouette. */
        val logoTinted: Boolean = true,
        /**
         * Android 16 "short critical text": a few characters the app wants in status bar chips
         * ("5 min", "Arriving"). Ideal for the compact presentation.
         */
        val criticalText: String? = null,
    ) : IslandContent {
        override val key get() = "ongoing:$notificationKey"
        val hasProgress get() = progressMax > 0 || indeterminate
    }

    /**
     * A new notification, shown briefly. As a full banner normally; as a [compact] chip (icon
     * and dot) when the system is already showing its own pop-up for it, to avoid duplicates.
     */
    data class Peek(
        val notificationKey: String,
        override val packageName: String?,
        /** Large icon (usually a contact photo) for the banner; falls back to [logo]. */
        val icon: Drawable?,
        val title: String,
        val text: String,
        val contentIntent: PendingIntent?,
        val compact: Boolean = false,
        /** The app's monochrome logo mark, used in the compact chip. */
        val logo: Drawable? = null,
        val accentColor: Int = 0,
        /** How many notifications from this app this peek stands for ("3 new"). */
        val count: Int = 1,
        /** The notification's inline-reply action, if it has one. */
        val reply: Reply? = null,
        /** Suggested quick replies: the app's own choices, or the system's smart replies. */
        val smartReplies: List<String> = emptyList(),
        /** Test previews behave like a real notification but never launch the source app. */
        val isTest: Boolean = false,
    ) : IslandContent {
        override val key get() = "peek:$notificationKey"
    }

    /** An inline-reply action: text goes back through [intent] via [remoteInput]. */
    data class Reply(
        val label: String,
        val intent: PendingIntent,
        val remoteInput: RemoteInput,
    )

    /** Headphones or earbuds that just connected. */
    data class Device(
        val address: String,
        val name: String,
        /** 0–100, or null while the level isn't known yet. */
        val battery: Int?,
    ) : IslandContent {
        override val key get() = "device:$address"
        override val packageName: String? get() = null
    }

    /** Quick controls (flashlight, quick shot, screenshot, lock), opened by long-pressing the idle island. */
    data class Controls(
        val torchOn: Boolean,
        val torchAvailable: Boolean,
        /** The drop shelf, shown under the controls. */
        val shelf: List<Shelf.Item> = emptyList(),
        /** Opened because something is being dragged: the island is a drop target. */
        val dropTarget: Boolean = false,
    ) : IslandContent {
        enum class Action { TORCH, QUICKSHOT, SCREENSHOT, LOCK, TIMER, STOPWATCH }

        override val key get() = "controls"
        override val packageName: String? get() = null
    }

    data class Charging(val level: Int) : IslandContent {
        override val key get() = "charging"
        override val packageName: String? get() = null
    }

    /** A brief system moment: ringer mode change, unlock, battery full or low. */
    data class Status(val kind: Kind, val text: String = "") : IslandContent {
        enum class Kind { RING, VIBRATE, SILENT, UNLOCK, FULL, LOW, CRITICAL, SHELF, SHELF_FAILED, CAMERA }

        override val key get() = "status:$kind"
        override val packageName: String? get() = null
    }

    /** Empty compact pill shown in the testing gallery. */
    data object Preview : IslandContent {
        override val key get() = "preview"
        override val packageName: String? get() = null
    }

    /** Calibration marker: red outline around the island and green outline around the camera. */
    data object CalibrationPreview : IslandContent {
        override val key get() = "calibration-preview"
        override val packageName: String? get() = null
    }
}
