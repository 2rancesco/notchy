package com.notchy.app.service

import android.content.ComponentName
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.graphics.Bitmap
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore

/**
 * Follows active media sessions and publishes the most relevant one to [IslandStore].
 * Requires notification access: [listener] must be an enabled notification listener.
 */
class MediaTracker(context: Context, private val listener: ComponentName) {

    private val sessionManager = context.getSystemService(MediaSessionManager::class.java)
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = publish()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = publish()
    }
    private val tracked = LinkedHashMap<MediaSession.Token, Tracked>()

    /** The session last shown, kept while nothing else is playing so it doesn't flip around. */
    private var preferred: MediaSession.Token? = null

    /**
     * Last transport actions seen per session. While a player switches tracks it can briefly
     * report no actions; reusing these stops the skip buttons from flickering disabled.
     */
    private val lastActions = HashMap<MediaSession.Token, Long>()

    private inner class Tracked(val controller: MediaController) : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() {
            controller.unregisterCallback(this)
            tracked.remove(controller.sessionToken)
            lastActions.remove(controller.sessionToken)
            publish()
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        sync(controllers.orEmpty())
    }

    fun start() {
        try {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, handler)
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
            sync(sessionManager.getActiveSessions(listener))
        } catch (_: SecurityException) {
            // Notification access was revoked between connecting and starting.
        }
    }

    fun stop() {
        handler.removeCallbacks(publishDeferredPause)
        published = null
        sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        tracked.values.forEach { it.controller.unregisterCallback(it) }
        tracked.clear()
        IslandStore.setMedia(null)
    }

    private fun sync(controllers: List<MediaController>) {
        val tokens = controllers.map { it.sessionToken }.toSet()
        tracked.entries.removeAll { (token, t) ->
            (token !in tokens).also { gone ->
                if (gone) {
                    t.controller.unregisterCallback(t)
                    lastActions.remove(token)
                }
            }
        }
        for (controller in controllers) {
            if (controller.sessionToken in tracked) continue
            val t = Tracked(controller)
            controller.registerCallback(t, handler)
            tracked[controller.sessionToken] = t
        }
        publish()
    }

    private var published: IslandContent.Media? = null
    private val publishDeferredPause = Runnable { publish(deferPause = false) }

    /**
     * Between tracks, players often report "paused" or "stopped" for an instant, or drop their
     * metadata. When playing media would turn paused or disappear, the change is held back
     * briefly so the island doesn't flicker.
     */
    private fun publish(deferPause: Boolean = true) {
        val controllers = tracked.values.map { it.controller }.filter { it.isShowable() }
        val chosen = controllers.firstOrNull { it.isPlaying() }
            ?: controllers.firstOrNull { it.sessionToken == preferred }
            ?: controllers.firstOrNull()
        preferred = chosen?.sessionToken
        val content = chosen?.toContent()

        handler.removeCallbacks(publishDeferredPause)
        val last = published
        val stalling = content == null || (!content.isPlaying && content.key == last?.key)
        if (deferPause && last != null && last.isPlaying && stalling) {
            handler.postDelayed(publishDeferredPause, PAUSE_DEBOUNCE_MS)
            return
        }
        published = content
        IslandStore.setMedia(content)
    }

    private fun MediaController.isPlaying() = when (playbackState?.state) {
        PlaybackState.STATE_PLAYING,
        PlaybackState.STATE_BUFFERING,
        PlaybackState.STATE_FAST_FORWARDING,
        PlaybackState.STATE_REWINDING,
        PlaybackState.STATE_SKIPPING_TO_NEXT,
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
        PlaybackState.STATE_CONNECTING -> true

        else -> false
    }

    private fun MediaController.isShowable(): Boolean {
        val m = metadata ?: return false
        if (m.title().isNullOrBlank()) return false
        return isPlaying() || playbackState?.state == PlaybackState.STATE_PAUSED
    }

    private fun MediaMetadata.title() =
        getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: getString(MediaMetadata.METADATA_KEY_TITLE)

    private fun MediaController.toContent(): IslandContent.Media? {
        val m = metadata ?: return null
        val state = playbackState
        val reported = state?.actions ?: 0L
        val settled = state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_PAUSED
        val actions = if (reported != 0L && settled) {
            reported.also { lastActions[sessionToken] = it }
        } else {
            lastActions[sessionToken] ?: reported
        }
        return IslandContent.Media(
            packageName = packageName,
            title = m.title().orEmpty(),
            artist = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                ?: m.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: "",
            art = safeArtwork(
                m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            ),
            isPlaying = isPlaying(),
            durationMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
            positionMs = state?.position ?: 0,
            positionUpdatedAt = state?.lastPositionUpdateTime ?: 0,
            speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            canSkipNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            canSkipPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            canSeek = actions and PlaybackState.ACTION_SEEK_TO != 0L,
            controller = this,
            hasExternalOutput = hasExternalAudioOutput(),
        )
    }

    /**
     * A route glyph is only shown for a connected headset or external output. The built-in
     * speaker intentionally leaves that corner empty, matching the native player layout.
     */
    private fun hasExternalAudioOutput(): Boolean {
        val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }.getOrNull()
            ?: return false
        return outputs.any { device ->
            when (device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET -> true
                else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET || device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
    }

    /**
     * Media apps can publish artwork far larger than an overlay needs. Keep the bitmap
     * used by the compact and expanded cards within a safe GPU texture/memory size.
     * If a broken or recycled bitmap cannot be prepared, keep playback working without art.
     */
    private fun safeArtwork(bitmap: Bitmap?): Bitmap? {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null

        val longestEdge = maxOf(bitmap.width, bitmap.height)
        if (longestEdge <= MAX_ARTWORK_EDGE_PX) return bitmap

        val scale = MAX_ARTWORK_EDGE_PX.toFloat() / longestEdge
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return runCatching {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }.getOrNull()
    }

    private companion object {
        const val PAUSE_DEBOUNCE_MS = 400L
        const val MAX_ARTWORK_EDGE_PX = 1024
    }
}
