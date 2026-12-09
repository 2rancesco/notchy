package com.notchy.app

import android.content.BroadcastReceiver
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.notchy.app.island.IslandStore

/** Handles the local-only actions used by the interactive fake notification and call previews. */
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
            ACTION_CALL_ANSWER -> {
                Toast.makeText(context, R.string.test_call_answered, Toast.LENGTH_SHORT).show()
                IslandStore.clearTestPreviews()
            }
            ACTION_CALL_DECLINE -> {
                Toast.makeText(context, R.string.test_call_declined, Toast.LENGTH_SHORT).show()
                IslandStore.clearTestPreviews()
            }
        }
    }

    companion object {
        const val ACTION_REPLY = "com.notchy.app.TEST_REPLY"
        const val ACTION_CALL_ANSWER = "com.notchy.app.TEST_CALL_ANSWER"
        const val ACTION_CALL_DECLINE = "com.notchy.app.TEST_CALL_DECLINE"
        const val REPLY_KEY = "test_reply_text"
    }
}
