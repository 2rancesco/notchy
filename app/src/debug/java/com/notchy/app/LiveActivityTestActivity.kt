package com.notchy.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.app.RemoteInput
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Log

/**
 * Debug-only. Posts a fake countdown live activity, launched over adb:
 *   adb shell am start -n com.notchy.app/.LiveActivityTestActivity --es op start|alert|stop|ride|nav|chat
 * "alert" re-posts it as an alerting update; "ride" posts an Android 16 Live Update with
 * ProgressStyle and short critical text, like a rideshare app would; "nav" a Maps-style
 * navigation notification; "chat" a message with an inline-reply action (replies are logged
 * under the tag NotchyTest). Notchy normally ignores its own notifications;
 * debug builds let ones tagged [TAG] through.
 */
class LiveActivityTestActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Live activity test", NotificationManager.IMPORTANCE_DEFAULT),
        )
        when (intent.getStringExtra("op") ?: "start") {
            "stop" -> listOf(ID, RIDE_ID, NAV_ID, CHAT_ID).forEach { manager.cancel(TAG, it) }
            "ride" -> manager.notify(TAG, RIDE_ID, ride(this))
            "nav" -> manager.notify(TAG, NAV_ID, nav(this))
            "chat" -> {
                manager.createNotificationChannel(
                    NotificationChannel(CHAT_CHANNEL, "Chat test", NotificationManager.IMPORTANCE_DEFAULT),
                )
                manager.notify(TAG, CHAT_ID, chat(this, intent.getStringExtra("text") ?: "Are we still on for dinner?"))
            }
            "alert" -> manager.notify(TAG, ID, build(this, "Almost done", alertOnce = false))
            else -> manager.notify(TAG, ID, build(this, "Pizza in the oven", alertOnce = true))
        }
        finish()
    }

    /** Receives inline replies from the chat test and logs them. */
    class ReplyReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY_KEY)
            Log.i("NotchyTest", "reply received: $text")
            context.getSystemService(NotificationManager::class.java).cancel(TAG, CHAT_ID)
        }
    }

    class StopReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            context.getSystemService(NotificationManager::class.java).cancel(TAG, ID)
        }
    }

    companion object {
        const val TAG = "notchy-debug"
        private const val ID = 7
        private const val RIDE_ID = 8
        private const val NAV_ID = 9
        private const val CHAT_ID = 10
        private const val CHAT_CHANNEL = "notchy_debug_chat"
        private const val REPLY_KEY = "reply"
        private const val CHANNEL = "notchy_debug"
        private const val DURATION_MS = 10 * 60_000L
        private var endsAt = 0L

        private fun nav(context: Context): Notification =
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_directions)
                .setLargeIcon(Icon.createWithResource(context, android.R.drawable.ic_media_play))
                .setContentTitle("350 m")
                .setContentText("Turn right onto MG Road")
                .setSubText("12 min · 4.2 km")
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .setColor(0xFF1A73E8.toInt())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()

        private fun chat(context: Context, text: String): Notification {
            val replyIntent = PendingIntent.getBroadcast(
                context, 1, Intent(context, ReplyReceiver::class.java), PendingIntent.FLAG_MUTABLE,
            )
            val input = RemoteInput.Builder(REPLY_KEY)
                .setLabel("Reply to Priya")
                .setChoices(arrayOf("Yes!", "Running late", "Can't today"))
                .build()
            return Notification.Builder(context, CHAT_CHANNEL)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle("Priya")
                .setContentText(text)
                .setColor(0xFF25D366.toInt())
                .addAction(
                    Notification.Action.Builder(null, "Reply", replyIntent)
                        .addRemoteInput(input)
                        .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                        .build(),
                )
                .build()
        }

        @SuppressLint("NewApi") // Debug harness, run on an Android 16 test device.
        private fun ride(context: Context): Notification =
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_directions)
                .setContentTitle("Driver on the way")
                .setContentText("White Swift · KA 01 AB 1234")
                .setColor(0xFF30D158.toInt())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShortCriticalText("3 min")
                .addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
                .setStyle(Notification.ProgressStyle().setProgress(60).setStyledByProgress(true))
                .build()

        private fun build(context: Context, text: String, alertOnce: Boolean): Notification {
            if (endsAt < System.currentTimeMillis()) endsAt = System.currentTimeMillis() + DURATION_MS
            val stop = PendingIntent.getBroadcast(
                context, 0, Intent(context, StopReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            return Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Kitchen timer")
                .setContentText(text)
                .setColor(0xFFFF9F0A.toInt())
                .setOngoing(true)
                .setOnlyAlertOnce(alertOnce)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(endsAt)
                .setShowWhen(true)
                .addAction(Notification.Action.Builder(null, "Pause", stop).build())
                .addAction(Notification.Action.Builder(null, "Stop", stop).build())
                .build()
        }
    }
}
