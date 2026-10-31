package com.notchy.app.api

import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.os.BundleCompat
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore

/**
 * Lets other apps run their own live activities on the island, like Apple's ActivityKit.
 *
 * ```
 * val api = Uri.parse("content://com.notchy.app.api")
 * contentResolver.call(api, "start", "order-42", bundleOf(
 *     "title" to "Pizza on the way",
 *     "text" to "Out for delivery",
 *     "compactText" to "12m",
 *     "progress" to 60, "progressMax" to 100,
 *     "color" to 0xFFFF6B00.toInt(),
 *     "icon" to Icon.createWithBitmap(logo),
 *     "tapIntent" to pendingIntent,
 * ))
 * contentResolver.call(api, "end", "order-42", null)
 * ```
 *
 * A provider (rather than a broadcast) is used because it reliably tells us which app is
 * calling, so the user's "Island apps" choices apply to API activities too.
 */
class IslandApiProvider : ContentProvider() {

    private val main = Handler(Looper.getMainLooper())

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val caller = callingPackage ?: return error("Unknown caller")
        val id = arg?.takeIf { it.isNotBlank() } ?: return error("Pass the activity id as the argument")
        val key = "api:$caller:$id"
        return when (method) {
            METHOD_START, METHOD_UPDATE -> {
                val args = extras ?: return error("Missing extras")
                val title = args.getString(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: return error("Missing title")
                val content = toOngoing(key, caller, title, args)
                val alert = args.getBoolean(EXTRA_ALERT)
                main.post {
                    IslandStore.putOngoing(content)
                    if (alert) IslandStore.alert(key)
                    scheduleExpiry(key)
                }
                ok()
            }

            METHOD_END -> {
                main.post { IslandStore.removeOngoing(key) }
                ok()
            }

            else -> error("Unknown method '$method'. Use start, update or end.")
        }
    }

    private fun toOngoing(key: String, caller: String, title: String, args: Bundle): IslandContent.Ongoing {
        val icon = BundleCompat.getParcelable(args, EXTRA_ICON, Icon::class.java)
        val iconDrawable = icon?.let { runCatching { it.loadDrawable(context) }.getOrNull() }
        val timerEnd = args.getLong(EXTRA_TIMER_END, 0L)
        val timerStart = args.getLong(EXTRA_TIMER_START, 0L)
        return IslandContent.Ongoing(
            notificationKey = key,
            packageName = caller,
            // Without an icon, fall back to the calling app's own (full-colour) icon.
            logo = iconDrawable ?: runCatching { context?.packageManager?.getApplicationIcon(caller) }.getOrNull(),
            logoTinted = iconDrawable != null && args.getBoolean(EXTRA_TINT_ICON, true),
            title = title,
            text = args.getString(EXTRA_TEXT).orEmpty(),
            progress = args.getInt(EXTRA_PROGRESS, 0),
            progressMax = args.getInt(EXTRA_PROGRESS_MAX, 0),
            indeterminate = args.getBoolean(EXTRA_INDETERMINATE),
            chronometerBase = when {
                timerEnd > 0 -> timerEnd
                timerStart > 0 -> timerStart
                else -> null
            },
            countDown = timerEnd > 0,
            accentColor = args.getInt(EXTRA_COLOR, 0),
            contentIntent = BundleCompat.getParcelable(args, EXTRA_TAP_INTENT, PendingIntent::class.java),
            criticalText = args.getString(EXTRA_COMPACT_TEXT)?.trim()?.take(MAX_COMPACT_TEXT)?.takeIf { it.isNotEmpty() },
        )
    }

    /** Apple caps Live Activities at eight hours; an app that forgets to end one doesn't linger. */
    private fun scheduleExpiry(key: String) {
        main.removeCallbacksAndMessages(key)
        main.postAtTime({ IslandStore.removeOngoing(key) }, key, SystemClock.uptimeMillis() + MAX_LIFETIME_MS)
    }

    private fun ok() = Bundle().apply { putBoolean("ok", true) }

    private fun error(message: String) = Bundle().apply {
        putBoolean("ok", false)
        putString("error", message)
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val METHOD_START = "start"
        const val METHOD_UPDATE = "update"
        const val METHOD_END = "end"

        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        /** A few characters for the compact island, e.g. "12m" or "2-1". */
        const val EXTRA_COMPACT_TEXT = "compactText"
        const val EXTRA_PROGRESS = "progress"
        const val EXTRA_PROGRESS_MAX = "progressMax"
        const val EXTRA_INDETERMINATE = "indeterminate"
        /** Wall-clock ms: count down to this time. */
        const val EXTRA_TIMER_END = "timerEnd"
        /** Wall-clock ms: count up from this time. */
        const val EXTRA_TIMER_START = "timerStart"
        const val EXTRA_COLOR = "color"
        const val EXTRA_ICON = "icon"
        const val EXTRA_TAP_INTENT = "tapIntent"
        /** Tint the icon in [EXTRA_COLOR] (for monochrome marks). Default true. */
        const val EXTRA_TINT_ICON = "tintIcon"
        /** Briefly show the expanded presentation for this update. */
        const val EXTRA_ALERT = "alert"

        private const val MAX_COMPACT_TEXT = 10
        private const val MAX_LIFETIME_MS = 8 * 60 * 60 * 1000L
    }
}
