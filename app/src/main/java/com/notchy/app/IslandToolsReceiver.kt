package com.notchy.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Receives the native action buttons from Notchy's timer and stopwatch cards. */
class IslandToolsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        IslandTools.handle(context, intent.action.orEmpty())
    }
}
