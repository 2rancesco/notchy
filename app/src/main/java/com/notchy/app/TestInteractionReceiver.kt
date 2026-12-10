package com.notchy.app

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore

/** Handles local-only actions used by the interactive test scenarios. */
class TestInteractionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REPLY -> {
                val reply = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(REPLY_KEY)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (reply.isNotBlank()) {
                    Toast.makeText(context, context.getString(R.string.test_reply_sent, reply), Toast.LENGTH_SHORT).show()
                }
            }

            ACTION_NOTIFICATION_OPEN -> finishPreview(context, R.string.test_notification_opened)
            ACTION_MESSAGE_OPEN -> finishPreview(context, R.string.test_message_opened)
            ACTION_MEDIA_OPEN -> Toast.makeText(context, R.string.test_media_opened, Toast.LENGTH_SHORT).show()
            ACTION_CALL_OPEN -> Toast.makeText(context, R.string.test_call_opened, Toast.LENGTH_SHORT).show()
            ACTION_LIVE_OPEN -> finishPreview(context, R.string.test_live_opened)

            ACTION_CALL_ANSWER -> {
                Toast.makeText(context, R.string.test_call_answered, Toast.LENGTH_SHORT).show()
                showActiveCall(context)
            }
            ACTION_CALL_DECLINE -> {
                Toast.makeText(context, R.string.test_call_declined, Toast.LENGTH_SHORT).show()
                IslandStore.clearTestPreviews()
            }
            ACTION_CALL_END -> {
                Toast.makeText(context, R.string.test_call_ended, Toast.LENGTH_SHORT).show()
                IslandStore.clearTestPreviews()
            }

            ACTION_LIVE_TOGGLE -> {
                var paused = false
                IslandStore.updateTestOngoing { current ->
                    paused = current.text != context.getString(R.string.test_live_paused)
                    val toggleTitle = context.getString(if (paused) R.string.test_live_resume else R.string.test_live_pause)
                    current.copy(
                        text = context.getString(if (paused) R.string.test_live_paused else R.string.test_live_text),
                        actions = listOf(
                            IslandContent.Action(toggleTitle, pending(context, ACTION_LIVE_TOGGLE, REQUEST_LIVE_TOGGLE)),
                            IslandContent.Action(
                                context.getString(R.string.test_live_stop),
                                pending(context, ACTION_LIVE_STOP, REQUEST_LIVE_STOP),
                            ),
                        ),
                    )
                }
                Toast.makeText(
                    context,
                    if (paused) R.string.test_live_paused_toast else R.string.test_live_resumed_toast,
                    Toast.LENGTH_SHORT,
                ).show()
            }
            ACTION_LIVE_STOP -> {
                Toast.makeText(context, R.string.test_live_stopped, Toast.LENGTH_SHORT).show()
                IslandStore.clearTestPreviews()
            }
        }
    }

    private fun showActiveCall(context: Context) {
        val ended = pending(context, ACTION_CALL_END, REQUEST_CALL_END)
        val active = IslandContent.Ongoing(
            notificationKey = "notchy-test-call-active-${SystemClock.elapsedRealtime()}",
            packageName = context.packageName,
            logo = context.getDrawable(R.drawable.ic_call),
            title = "Alex Morgan",
            text = context.getString(R.string.test_call_active),
            progress = 0,
            progressMax = 0,
            indeterminate = false,
            chronometerBase = System.currentTimeMillis(),
            countDown = false,
            accentColor = 0xFF30D158.toInt(),
            contentIntent = pending(context, ACTION_CALL_OPEN, REQUEST_CALL_OPEN),
            actions = listOf(IslandContent.Action(context.getString(R.string.test_call_end), ended)),
            isCall = true,
            isIncomingCall = false,
            isTest = true,
        )
        IslandStore.showTestContent(active, ACTIVE_CALL_PREVIEW_MS, expand = true)
    }

    private fun pending(context: Context, action: String, requestCode: Int) = PendingIntent.getBroadcast(
        context,
        requestCode,
        Intent(context, TestInteractionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun finishPreview(context: Context, message: Int) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        IslandStore.clearTestPreviews()
    }

    companion object {
        const val ACTION_REPLY = "com.notchy.app.TEST_REPLY"
        const val ACTION_CALL_ANSWER = "com.notchy.app.TEST_CALL_ANSWER"
        const val ACTION_CALL_DECLINE = "com.notchy.app.TEST_CALL_DECLINE"
        const val ACTION_CALL_END = "com.notchy.app.TEST_CALL_END"
        const val ACTION_CALL_OPEN = "com.notchy.app.TEST_CALL_OPEN"
        const val ACTION_MEDIA_OPEN = "com.notchy.app.TEST_MEDIA_OPEN"
        const val ACTION_NOTIFICATION_OPEN = "com.notchy.app.TEST_NOTIFICATION_OPEN"
        const val ACTION_MESSAGE_OPEN = "com.notchy.app.TEST_MESSAGE_OPEN"
        const val ACTION_LIVE_OPEN = "com.notchy.app.TEST_LIVE_OPEN"
        const val ACTION_LIVE_TOGGLE = "com.notchy.app.TEST_LIVE_TOGGLE"
        const val ACTION_LIVE_STOP = "com.notchy.app.TEST_LIVE_STOP"
        const val REPLY_KEY = "test_reply_text"

        private const val REQUEST_CALL_END = 903
        private const val REQUEST_CALL_OPEN = 906
        private const val REQUEST_LIVE_TOGGLE = 904
        private const val REQUEST_LIVE_STOP = 905
        private const val ACTIVE_CALL_PREVIEW_MS = 5 * 60_000L
    }
}
