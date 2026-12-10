package com.notchy.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore
import java.util.Locale

/**
 * Local timer and stopwatch tools. They use the same Ongoing card and action pipeline as
 * notification-provided activities, while their state is persisted locally across restarts.
 */
object IslandTools {
    private const val PREFS = "notchy_local_tools"

    private const val TIMER_END = "timer_end"
    private const val TIMER_DURATION = "timer_duration"
    private const val TIMER_PAUSED = "timer_paused"
    private const val TIMER_REMAINING = "timer_remaining"

    private const val SW_RUNNING = "stopwatch_running"
    private const val SW_START = "stopwatch_start"
    private const val SW_ELAPSED = "stopwatch_elapsed"
    private const val SW_LAPS = "stopwatch_laps"
    private const val SW_LAST_LAP = "stopwatch_last_lap"

    private const val TIMER_KEY = "local-tool-timer"
    private const val TIMER_DONE_KEY = "local-tool-timer-done"
    private const val STOPWATCH_KEY = "local-tool-stopwatch"

    const val ACTION_TIMER_PAUSE = "com.notchy.app.TIMER_PAUSE"
    const val ACTION_TIMER_RESUME = "com.notchy.app.TIMER_RESUME"
    const val ACTION_TIMER_ADD = "com.notchy.app.TIMER_ADD_MINUTE"
    const val ACTION_TIMER_CANCEL = "com.notchy.app.TIMER_CANCEL"
    const val ACTION_TIMER_DISMISS = "com.notchy.app.TIMER_DISMISS"
    const val ACTION_TIMER_REPEAT = "com.notchy.app.TIMER_REPEAT"
    const val ACTION_TIMER_FINISH = "com.notchy.app.TIMER_FINISH"

    const val ACTION_STOPWATCH_LAP = "com.notchy.app.STOPWATCH_LAP"
    const val ACTION_STOPWATCH_PAUSE = "com.notchy.app.STOPWATCH_PAUSE"
    const val ACTION_STOPWATCH_RESUME = "com.notchy.app.STOPWATCH_RESUME"
    const val ACTION_STOPWATCH_RESET = "com.notchy.app.STOPWATCH_RESET"

    private const val REQUEST_TIMER_PAUSE = 101
    private const val REQUEST_TIMER_RESUME = 102
    private const val REQUEST_TIMER_ADD = 103
    private const val REQUEST_TIMER_CANCEL = 104
    private const val REQUEST_TIMER_DISMISS = 105
    private const val REQUEST_TIMER_REPEAT = 106
    private const val REQUEST_TIMER_FINISH = 107
    private const val REQUEST_STOPWATCH_LAP = 111
    private const val REQUEST_STOPWATCH_PAUSE = 112
    private const val REQUEST_STOPWATCH_RESUME = 113
    private const val REQUEST_STOPWATCH_RESET = 114

    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var appContext: Context? = null

    private val finishTimerRunnable = Runnable {
        appContext?.let { context ->
            val p = prefs(context)
            val end = p.getLong(TIMER_END, 0L)
            val paused = p.getBoolean(TIMER_PAUSED, false)
            if (end > 0L && !paused && end <= System.currentTimeMillis()) finishTimer(context)
        }
    }

    private val clearTimerDoneRunnable = Runnable {
        appContext?.let { IslandStore.removeOngoing(TIMER_DONE_KEY) }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Restore running or paused tools after the overlay service reconnects. */
    fun restore(context: Context) {
        val app = context.applicationContext
        appContext = app
        val p = prefs(app)

        val end = p.getLong(TIMER_END, 0L)
        val paused = p.getBoolean(TIMER_PAUSED, false)
        val remaining = p.getLong(TIMER_REMAINING, 0L)

        // Restore the stopwatch first; an active countdown takes precedence if both are saved.
        if (p.getBoolean(SW_RUNNING, false) || p.getLong(SW_ELAPSED, 0L) > 0L) {
            publishStopwatch(app)
        }
        if (paused && remaining > 0L) {
            publishTimer(app, remaining, paused = true)
        } else if (end > 0L) {
            if (end <= System.currentTimeMillis()) {
                finishTimer(app)
            } else {
                scheduleTimerFinish(app, end)
                publishTimer(app, end - System.currentTimeMillis(), paused = false)
            }
        }
    }

    fun startTimer(context: Context, durationMs: Long) {
        val app = context.applicationContext
        appContext = app
        val duration = durationMs.coerceAtLeast(1_000L)
        val end = System.currentTimeMillis() + duration
        prefs(app).edit()
            .putLong(TIMER_DURATION, duration)
            .putLong(TIMER_END, end)
            .putLong(TIMER_REMAINING, 0L)
            .putBoolean(TIMER_PAUSED, false)
            .apply()
        handler.removeCallbacks(clearTimerDoneRunnable)
        IslandStore.removeOngoing(TIMER_DONE_KEY)
        scheduleTimerFinish(app, end)
        publishTimer(app, duration, paused = false)
    }

    fun handle(context: Context, action: String) {
        val app = context.applicationContext
        appContext = app
        when (action) {
            ACTION_TIMER_PAUSE -> pauseTimer(app)
            ACTION_TIMER_RESUME -> resumeTimer(app)
            ACTION_TIMER_ADD -> addMinute(app)
            ACTION_TIMER_CANCEL -> cancelTimer(app)
            ACTION_TIMER_DISMISS -> {
                handler.removeCallbacks(clearTimerDoneRunnable)
                IslandStore.removeOngoing(TIMER_DONE_KEY)
            }
            ACTION_TIMER_REPEAT -> {
                val duration = prefs(app).getLong(TIMER_DURATION, 5 * 60_000L)
                startTimer(app, duration)
            }
            ACTION_TIMER_FINISH -> {
                val p = prefs(app)
                val end = p.getLong(TIMER_END, 0L)
                if (!p.getBoolean(TIMER_PAUSED, false) && end > 0L) {
                    if (end <= System.currentTimeMillis()) finishTimer(app) else scheduleTimerFinish(app, end)
                }
            }
            ACTION_STOPWATCH_LAP -> addLap(app)
            ACTION_STOPWATCH_PAUSE -> pauseStopwatch(app)
            ACTION_STOPWATCH_RESUME -> resumeStopwatch(app)
            ACTION_STOPWATCH_RESET -> resetStopwatch(app)
        }
    }

    private fun timerAlarmPendingIntent(context: Context) = PendingIntent.getBroadcast(
        context,
        REQUEST_TIMER_FINISH,
        Intent(context, IslandToolsReceiver::class.java).setAction(ACTION_TIMER_FINISH),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun cancelTimerAlarm(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        alarm.cancel(timerAlarmPendingIntent(context))
    }

    private fun scheduleTimerFinish(context: Context, end: Long) {
        handler.removeCallbacks(finishTimerRunnable)
        handler.postDelayed(finishTimerRunnable, (end - System.currentTimeMillis()).coerceAtLeast(0L))
        // RTC_WAKEUP provides a background wake-up fallback if the display sleeps through the end.
        runCatching {
            context.getSystemService(AlarmManager::class.java)
                ?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, timerAlarmPendingIntent(context))
        }
    }

    private fun pauseTimer(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(TIMER_PAUSED, false)) return
        val end = p.getLong(TIMER_END, 0L)
        if (end <= 0L) return
        val left = (end - System.currentTimeMillis()).coerceAtLeast(0L)
        if (left == 0L) {
            finishTimer(context)
            return
        }
        handler.removeCallbacks(finishTimerRunnable)
        cancelTimerAlarm(context)
        p.edit().putBoolean(TIMER_PAUSED, true).putLong(TIMER_REMAINING, left).putLong(TIMER_END, 0L).apply()
        publishTimer(context, left, paused = true)
    }

    private fun resumeTimer(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean(TIMER_PAUSED, false)) return
        val left = p.getLong(TIMER_REMAINING, 0L).coerceAtLeast(1_000L)
        val end = System.currentTimeMillis() + left
        p.edit().putBoolean(TIMER_PAUSED, false).putLong(TIMER_REMAINING, 0L).putLong(TIMER_END, end).apply()
        scheduleTimerFinish(context, end)
        publishTimer(context, left, paused = false)
    }

    private fun addMinute(context: Context) {
        val p = prefs(context)
        val paused = p.getBoolean(TIMER_PAUSED, false)
        val left = if (paused) {
            (p.getLong(TIMER_REMAINING, 0L) + 60_000L).also {
                p.edit().putLong(TIMER_REMAINING, it).apply()
            }
        } else {
            val end = p.getLong(TIMER_END, 0L)
            if (end <= 0L) return
            (end + 60_000L).also { p.edit().putLong(TIMER_END, it).apply() }
                .minus(System.currentTimeMillis())
        }
        if (!paused) scheduleTimerFinish(context, p.getLong(TIMER_END, 0L))
        publishTimer(context, left, paused)
    }

    fun cancelTimer(context: Context) {
        handler.removeCallbacks(finishTimerRunnable)
        cancelTimerAlarm(context)
        val p = prefs(context)
        p.edit()
            .remove(TIMER_END)
            .remove(TIMER_DURATION)
            .remove(TIMER_REMAINING)
            .remove(TIMER_PAUSED)
            .apply()
        IslandStore.removeOngoing(TIMER_KEY)
    }

    private fun finishTimer(context: Context) {
        handler.removeCallbacks(finishTimerRunnable)
        cancelTimerAlarm(context)
        val p = prefs(context)
        val repeatDuration = p.getLong(TIMER_DURATION, 5 * 60_000L).coerceAtLeast(1_000L)
        p.edit().remove(TIMER_END).remove(TIMER_REMAINING).remove(TIMER_PAUSED).apply()
        IslandStore.removeOngoing(TIMER_KEY)
        runCatching {
            context.getSystemService(Vibrator::class.java)?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0L, 220L, 120L, 220L), -1),
            )
        }
        IslandStore.putOngoing(
            IslandContent.Ongoing(
                notificationKey = TIMER_DONE_KEY,
                packageName = context.packageName,
                logo = context.getDrawable(R.drawable.ic_timer),
                title = context.getString(R.string.timer_finished),
                text = context.getString(R.string.timer_finished_text),
                progress = 0,
                progressMax = 0,
                indeterminate = false,
                chronometerBase = null,
                countDown = false,
                accentColor = TIMER_ORANGE,
                contentIntent = null,
                actions = listOf(
                    IslandContent.Action(context.getString(R.string.tool_dismiss), pending(context, ACTION_TIMER_DISMISS, REQUEST_TIMER_DISMISS)),
                    IslandContent.Action(context.getString(R.string.tool_repeat), pending(context, ACTION_TIMER_REPEAT, REQUEST_TIMER_REPEAT)),
                ),
                criticalText = "Done",
            ),
        )
        handler.removeCallbacks(clearTimerDoneRunnable)
        handler.postDelayed(clearTimerDoneRunnable, 12_000L)
        IslandStore.promoteActivity("ongoing:" + TIMER_DONE_KEY)
        p.edit().putLong(TIMER_DURATION, repeatDuration).apply()
    }

    private fun publishTimer(context: Context, remainingMs: Long, paused: Boolean) {
        val p = prefs(context)
        val remaining = remainingMs.coerceAtLeast(0L)
        val actionList = if (paused) {
            listOf(
                IslandContent.Action(context.getString(R.string.tool_resume), pending(context, ACTION_TIMER_RESUME, REQUEST_TIMER_RESUME)),
                IslandContent.Action(context.getString(R.string.tool_cancel), pending(context, ACTION_TIMER_CANCEL, REQUEST_TIMER_CANCEL)),
            )
        } else {
            listOf(
                IslandContent.Action(context.getString(R.string.tool_pause), pending(context, ACTION_TIMER_PAUSE, REQUEST_TIMER_PAUSE)),
                IslandContent.Action(context.getString(R.string.timer_add_minute), pending(context, ACTION_TIMER_ADD, REQUEST_TIMER_ADD)),
            )
        }
        val end = p.getLong(TIMER_END, 0L).takeIf { !paused && it > 0L }
        IslandStore.putOngoing(
            IslandContent.Ongoing(
                notificationKey = TIMER_KEY,
                packageName = context.packageName,
                logo = context.getDrawable(R.drawable.ic_timer),
                title = context.getString(R.string.timer_title),
                text = if (paused) context.getString(R.string.tool_paused) else context.getString(R.string.timer_countdown),
                progress = 0,
                progressMax = 0,
                indeterminate = false,
                chronometerBase = end,
                countDown = true,
                accentColor = TIMER_ORANGE,
                contentIntent = null,
                actions = actionList,
                criticalText = if (paused) formatDuration(remaining) else null,
            ),
        )
        IslandStore.promoteActivity("ongoing:" + TIMER_KEY)
    }

    fun startStopwatch(context: Context) {
        val app = context.applicationContext
        appContext = app
        prefs(app).edit()
            .putBoolean(SW_RUNNING, true)
            .putLong(SW_START, System.currentTimeMillis())
            .putLong(SW_ELAPSED, 0L)
            .putInt(SW_LAPS, 0)
            .putLong(SW_LAST_LAP, 0L)
            .apply()
        publishStopwatch(app)
    }

    private fun stopwatchElapsed(p: android.content.SharedPreferences): Long {
        val saved = p.getLong(SW_ELAPSED, 0L)
        return if (p.getBoolean(SW_RUNNING, false)) {
            (System.currentTimeMillis() - p.getLong(SW_START, System.currentTimeMillis()) + saved).coerceAtLeast(0L)
        } else saved
    }

    private fun addLap(context: Context) {
        val p = prefs(context)
        val elapsed = stopwatchElapsed(p)
        val lapCount = p.getInt(SW_LAPS, 0) + 1
        val previous = p.getLong(SW_LAST_LAP, 0L)
        p.edit().putInt(SW_LAPS, lapCount).putLong(SW_LAST_LAP, elapsed).apply()
        // The text shows the most recent lap time; the large chronometer remains total elapsed time.
        p.edit().putLong("stopwatch_last_split", (elapsed - previous).coerceAtLeast(0L)).apply()
        publishStopwatch(context)
    }

    private fun pauseStopwatch(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean(SW_RUNNING, false)) return
        val elapsed = stopwatchElapsed(p)
        p.edit().putBoolean(SW_RUNNING, false).putLong(SW_ELAPSED, elapsed).putLong(SW_START, 0L).apply()
        publishStopwatch(context)
    }

    private fun resumeStopwatch(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(SW_RUNNING, false)) return
        p.edit().putBoolean(SW_RUNNING, true).putLong(SW_START, System.currentTimeMillis()).apply()
        publishStopwatch(context)
    }

    fun resetStopwatch(context: Context) {
        prefs(context).edit()
            .remove(SW_RUNNING)
            .remove(SW_START)
            .remove(SW_ELAPSED)
            .remove(SW_LAPS)
            .remove(SW_LAST_LAP)
            .remove("stopwatch_last_split")
            .apply()
        IslandStore.removeOngoing(STOPWATCH_KEY)
    }

    private fun publishStopwatch(context: Context) {
        val p = prefs(context)
        val running = p.getBoolean(SW_RUNNING, false)
        val elapsed = stopwatchElapsed(p)
        val laps = p.getInt(SW_LAPS, 0)
        val split = p.getLong("stopwatch_last_split", 0L)
        val actions = if (running) {
            listOf(
                IslandContent.Action(context.getString(R.string.stopwatch_lap), pending(context, ACTION_STOPWATCH_LAP, REQUEST_STOPWATCH_LAP)),
                IslandContent.Action(context.getString(R.string.tool_pause), pending(context, ACTION_STOPWATCH_PAUSE, REQUEST_STOPWATCH_PAUSE)),
            )
        } else {
            listOf(
                IslandContent.Action(context.getString(R.string.tool_resume), pending(context, ACTION_STOPWATCH_RESUME, REQUEST_STOPWATCH_RESUME)),
                IslandContent.Action(context.getString(R.string.stopwatch_reset), pending(context, ACTION_STOPWATCH_RESET, REQUEST_STOPWATCH_RESET)),
            )
        }
        val text = if (laps > 0) {
            context.getString(R.string.stopwatch_lap_summary, laps, formatDuration(split))
        } else {
            context.getString(if (running) R.string.stopwatch_running else R.string.tool_paused)
        }
        val base = if (running) {
            p.getLong(SW_START, System.currentTimeMillis()) - p.getLong(SW_ELAPSED, 0L)
        } else null
        IslandStore.putOngoing(
            IslandContent.Ongoing(
                notificationKey = STOPWATCH_KEY,
                packageName = context.packageName,
                logo = context.getDrawable(R.drawable.ic_stopwatch),
                title = context.getString(R.string.stopwatch_title),
                text = text,
                progress = 0,
                progressMax = 0,
                indeterminate = false,
                chronometerBase = base,
                countDown = false,
                accentColor = TIMER_ORANGE,
                contentIntent = null,
                actions = actions,
                criticalText = if (!running) formatDuration(elapsed) else null,
            ),
        )
        IslandStore.promoteActivity("ongoing:" + STOPWATCH_KEY)
    }

    private fun pending(context: Context, action: String, requestCode: Int) = PendingIntent.getBroadcast(
        context,
        requestCode,
        android.content.Intent(context, IslandToolsReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun formatDuration(ms: Long): String {
        val seconds = ((ms.coerceAtLeast(0L) + 999L) / 1_000L)
        val hours = seconds / 3_600L
        val minutes = (seconds / 60L) % 60L
        val remainder = seconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, remainder)
        } else {
            String.format(Locale.US, "%02d:%02d", seconds / 60L, remainder)
        }
    }

    private const val TIMER_ORANGE = 0xFFFF9F0A.toInt()
}
