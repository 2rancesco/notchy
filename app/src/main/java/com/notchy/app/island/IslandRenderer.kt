package com.notchy.app.island

import com.notchy.app.Tweaks
import android.animation.ValueAnimator
import android.app.PendingIntent
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.Chronometer
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.TextClock
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import androidx.core.view.updateLayoutParams
import com.notchy.app.R
import com.notchy.app.shelf.Shelf
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Creates and binds the views shown inside the island, following Apple's Live Activity
 * presentations:
 * - compact: a leading and a trailing view either side of the camera, read as one unit;
 * - minimal: one small view, used for the detached bubble when two activities are active;
 * - expanded: a card that wraps around the camera.
 *
 * Views are created once and rebound. Compact and minimal use separate instances so two
 * activities of the same kind (e.g. two timers) can show at once.
 */
class IslandRenderer(
    private val context: Context,
    private val callbacks: Callbacks,
) {

    interface Callbacks {
        /** One of an activity's action buttons. */
        fun onAction(intent: PendingIntent)

        fun onControl(action: IslandContent.Controls.Action)

        fun onSendReply(peek: IslandContent.Peek, text: String)

        /** The reply box opened or closed; the island needs keyboard focus while it's open. */
        fun onComposeChanged(composing: Boolean)

        /** Tap on a shelf item: share it. */
        fun onShelfOpen(item: Shelf.Item)

        /** Long-press on a shelf item: drag it out of the island into an app. */
        fun onShelfDrag(item: Shelf.Item, tile: View)

        fun onShelfRemove(item: Shelf.Item)

        fun onShelfClear()
    }

    class Compact(val leading: View?, val trailing: View?)

    /** Peeks waiting behind the one showing, for the "+N more" badge. */
    var queuedPeeks = 0

    private val inflater = LayoutInflater.from(context)
    private val density = context.resources.displayMetrics.density

    // Compact views.
    private val compactArt = artView(radiusFraction = 0.18f)
    private val compactLogo = logoView()
    private val compactWave = WaveformView(context)
    private val compactRing = ProgressRingView(context)
    private val compactText = boldText()
    private val compactChrono = boldChronometer()
    private val compactDot = View(context)
    private val statusIcon = logoView()
    private val statusText = boldText()
    private val chargingConnect = ChargingConnectView(context)
    private var chargingAnimationKey: String? = null
    private var unlockAnimated = false
    private var ringerAnimated = false
    private var statusAnimationKey: String? = null

    // Minimal views, for the detached bubble.
    private val minimalArt = artView(radiusFraction = 0.5f)
    private val minimalLogo = logoView()
    private val minimalChrono = boldChronometer()
    private val minimalText = boldText()
    private val minimalRing = ProgressRingView(context)
    private val minimalRingLogo = logoView()
    private val minimalProgress = FrameLayout(context).apply {
        addView(minimalRing, FrameLayout.LayoutParams(MATCH, MATCH))
        addView(minimalRingLogo, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
    }

    // Expanded cards.
    private val media by lazy { MediaCard(inflater.inflate(R.layout.island_expanded_media, null)) }
    private val ongoing by lazy { OngoingCard(inflater.inflate(R.layout.island_expanded_ongoing, null)) }
    private val peek by lazy { PeekCard(inflater.inflate(R.layout.island_peek, null)) }
    private val controls by lazy { ControlsCard(inflater.inflate(R.layout.island_controls, null)) }
    private val device by lazy { DeviceCard(inflater.inflate(R.layout.island_expanded_device, null)) }

    private val deviceBadge = FrameLayout(context).apply {
        background = oval(0xFF234A83.toInt())
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_headphones)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(MATCH, MATCH))
    }
    private val deviceBattery = boldText()

    fun canExpand(content: IslandContent?) = content is IslandContent.Media || content is IslandContent.Ongoing ||
        content is IslandContent.Peek || content is IslandContent.Controls || content is IslandContent.Device

    /** True while the user is typing a reply in the peek card. */
    val isComposing get() = peekLoaded && peek.composing

    private var peekLoaded = false

    fun cancelCompose() {
        if (peekLoaded) peek.closeCompose()
    }

    /** Colour identifying [content], used for its key line. */
    fun accentOf(content: IslandContent?): Int = when (content) {
        is IslandContent.Media -> accentFor(content.art)
        is IslandContent.Ongoing -> readableAccent(content.accentColor)
        is IslandContent.Peek -> readableAccent(content.accentColor)
        is IslandContent.Charging -> CHARGING_GREEN
        is IslandContent.Status -> statusStyle(content.kind).second
        is IslandContent.Device -> 0xFF64B5F6.toInt()
        else -> Color.WHITE
    }

    // --- Compact -----------------------------------------------------------------------------

    /**
     * Leading content hugs the camera from the left and trailing content from the right
     * ("snug against the TrueDepth camera"), so their gravities point inward.
     */
    fun bindCompact(content: IslandContent?, g: NotchGeometry): Compact {
        val icon = g.compactIconSize.toInt()
        compactTextSize = g.compactHeight * 0.42f * (Tweaks.f("text_scale") / 100f)
        listOf(compactText, compactChrono, statusText).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, compactTextSize)
        }
        if (content !is IslandContent.Charging) chargingAnimationKey = null
        if (content is IslandContent.Status) {
            if (statusAnimationKey != content.key) {
                statusIcon.animate().cancel()
                statusIcon.rotation = 0f
                statusIcon.translationX = 0f
                statusIcon.translationY = 0f
                statusIcon.alpha = 1f
                statusIcon.scaleX = 1f
                statusIcon.scaleY = 1f
                unlockAnimated = false
                ringerAnimated = false
                statusAnimationKey = content.key
            }
        } else {
            resetStatusAnimations()
        }

        return when (content) {
            is IslandContent.Media -> {
                chargingAnimationKey = null
                compactWave.color = accentFor(content.art)
                compactWave.playing = content.isPlaying
                if (Tweaks.b("media_artwork") && content.art != null) {
                    compactArt.setImageBitmap(content.art)
                    Compact(
                        compactArt.sized(icon, icon, LEADING),
                        compactWave.sized((icon * 0.9f).toInt(), (icon * 0.75f).toInt(), TRAILING),
                    )
                } else {
                    compactLogo.setImageResource(R.drawable.ic_t_music)
                    compactLogo.imageTintList = ColorStateList.valueOf(Color.WHITE)
                    Compact(
                        compactLogo.sized(icon, icon, LEADING),
                        compactWave.sized((icon * 0.9f).toInt(), (icon * 0.75f).toInt(), TRAILING),
                    )
                }
            }

            is IslandContent.Ongoing -> {
                val accent = readableAccent(content.accentColor)
                if (content.isCall) {
                    compactLogo.setImageResource(R.drawable.ic_call)
                    compactLogo.imageTintList = ColorStateList.valueOf(CALL_GREEN)
                } else {
                    compactLogo.showLogo(content.logo, accent, content.logoTinted)
                }
                val trailing = when {
                    content.isCall && content.isIncomingCall -> {
                        compactText.setFittableText("CALL")
                        compactText.setTextColor(CALL_GREEN)
                        compactText.sized(WRAP, WRAP, TRAILING)
                    }
                    content.isCall && content.chronometerBase != null -> {
                        compactChrono.bindTimer(content)
                        compactChrono.setTextColor(CALL_GREEN)
                        compactChrono.sized(WRAP, WRAP, TRAILING)
                    }
                    content.isCall -> {
                        compactText.setFittableText("IN CALL")
                        compactText.setTextColor(CALL_GREEN)
                        compactText.sized(WRAP, WRAP, TRAILING)
                    }
                    content.chronometerBase != null -> {
                        compactChrono.bindTimer(content)
                        compactChrono.setTextColor(accent)
                        compactChrono.sized(WRAP, WRAP, TRAILING)
                    }

                    content.criticalText != null -> {
                        compactText.setFittableText(content.criticalText)
                        compactText.setTextColor(accent)
                        compactText.sized(WRAP, WRAP, TRAILING)
                    }

                    content.hasProgress -> {
                        compactRing.bindProgress(content, accent)
                        compactRing.sized((icon * 0.85f).toInt(), (icon * 0.85f).toInt(), TRAILING)
                    }

                    else -> null
                }
                Compact(compactLogo.sized(icon, icon, LEADING), trailing)
            }

            is IslandContent.Peek -> {
                val accent = readableAccent(content.accentColor)
                compactLogo.showLogo(content.logo ?: content.icon, accent)
                compactDot.background = oval(accent)
                val dot = (g.compactHeight * 0.24f).toInt()
                Compact(compactLogo.sized(icon, icon, LEADING), compactDot.sized(dot, dot, TRAILING))
            }

            is IslandContent.Status -> {
                val (iconRes, color) = statusStyle(content.kind)
                statusIcon.imageTintList = ColorStateList.valueOf(color)
                if (content.kind == IslandContent.Status.Kind.UNLOCK && Tweaks.b("animate_unlock")) {
                    if (!unlockAnimated) {
                        unlockAnimated = true
                        statusIcon.setImageResource(R.drawable.ic_lock)
                        statusIcon.post(::playUnlock)
                    }
                } else {
                    statusIcon.setImageResource(iconRes)
                }
                when (content.kind) {
                    IslandContent.Status.Kind.RING -> if (Tweaks.b("animate_ringer") && !ringerAnimated) {
                        ringerAnimated = true
                        statusIcon.post(::playRinger)
                    }
                    IslandContent.Status.Kind.VIBRATE -> if (Tweaks.b("animate_vibrate") && !ringerAnimated) {
                        ringerAnimated = true
                        statusIcon.post(::playVibrate)
                    }
                    IslandContent.Status.Kind.SILENT -> if (Tweaks.b("animate_silent") && !ringerAnimated) {
                        ringerAnimated = true
                        statusIcon.post(::playSilent)
                    }
                    else -> Unit
                }
                statusText.setFittableText(content.text)
                statusText.setTextColor(color)
                Compact(
                    statusIcon.sized(icon, icon, LEADING),
                    statusText.takeIf { content.text.isNotEmpty() }?.sized(WRAP, WRAP, TRAILING),
                )
            }

            is IslandContent.Device -> {
                deviceBattery.setFittableText(content.battery?.let { context.getString(R.string.percent, it) } ?: "BT")
                deviceBattery.setTextColor(if ((content.battery ?: 100) > 20) 0xFF8FC7FF.toInt() else LOW_ORANGE)
                Compact(
                    deviceBadge.sized(icon, icon, LEADING),
                    deviceBattery.sized(WRAP, WRAP, TRAILING),
                )
            }

            is IslandContent.Charging -> {
                if (chargingAnimationKey != content.key) {
                    chargingAnimationKey = content.key
                    chargingConnect.playConnect()
                }
                compactText.setFittableText(context.getString(R.string.percent, content.level))
                compactText.setTextColor(CHARGING_GREEN)
                Compact(chargingConnect.sized(icon, icon, LEADING), compactText.sized(WRAP, WRAP, TRAILING))
            }

            else -> Compact(null, null)
        }
    }

    // --- Fitting around status bar icons -----------------------------------------------------

    private var compactTextSize = 0f
    private val fullTexts = HashMap<TextView, String>()

    private fun TextView.setFittableText(value: String) {
        fullTexts[this] = value
        text = value
    }

    /** Undoes [fitTrailing]: full text at full size. */
    fun resetTrailingFit() {
        listOf(compactText, compactChrono, statusText).forEach { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, compactTextSize)
            fullTexts[tv]?.let { if (tv.text.toString() != it) tv.text = it }
        }
    }

    /**
     * Tries to make a trailing text view fit in [maxWidth] px, Apple-style: shortened units
     * first ("31 mins" → "31m"), then slightly smaller text. Returns the width it now needs
     * (as measured by [measure]), or null if it can't fit and should be dropped.
     */
    fun fitTrailing(view: View, maxWidth: Float, measure: (View) -> Float): Float? {
        val tv = view as? TextView ?: return null
        if (maxWidth <= 0f) return null
        val full = fullTexts[tv]
        val shortened = full?.let(::abbreviate)
        val attempts = buildList {
            add(full to 1f)
            if (shortened != full) add(shortened to 1f)
            add((shortened ?: full) to 0.88f)
            add((shortened ?: full) to 0.78f)
        }
        for ((text, scale) in attempts) {
            // Chronometers format their own text; only their size can change.
            if (tv !is Chronometer && text != null) tv.text = text
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, compactTextSize * scale)
            val width = measure(tv)
            if (width <= maxWidth) return width
        }
        resetTrailingFit()
        return null
    }

    // --- Minimal -----------------------------------------------------------------------------

    /**
     * The minimal presentation: one view that still shows live information where it can
     * (Apple's Timer shows the remaining time rather than a static icon).
     */
    fun bindMinimal(content: IslandContent?, g: NotchGeometry): View? {
        val icon = g.compactIconSize.toInt()
        minimalChrono.setTextSize(TypedValue.COMPLEX_UNIT_PX, g.compactHeight * 0.4f)
        return when (content) {
            is IslandContent.Media -> {
                if (Tweaks.b("media_artwork") && content.art != null) {
                    minimalArt.setImageBitmap(content.art)
                    minimalArt.sized(icon, icon, Gravity.CENTER)
                } else {
                    minimalLogo.setImageResource(R.drawable.ic_t_music)
                    minimalLogo.imageTintList = ColorStateList.valueOf(Color.WHITE)
                    minimalLogo.sized(icon, icon, Gravity.CENTER)
                }
            }

            is IslandContent.Ongoing -> {
                val accent = readableAccent(content.accentColor)
                when {
                    content.isCall -> {
                        minimalLogo.setImageResource(R.drawable.ic_call)
                        minimalLogo.imageTintList = ColorStateList.valueOf(if (content.isIncomingCall) CALL_GREEN else Color.WHITE)
                        minimalLogo.sized(icon, icon, Gravity.CENTER)
                    }
                    content.chronometerBase != null -> {
                        minimalChrono.bindTimer(content)
                        minimalChrono.setTextColor(accent)
                        minimalChrono.sized(WRAP, WRAP, Gravity.CENTER)
                    }

                    content.criticalText != null -> {
                        minimalText.setTextSize(TypedValue.COMPLEX_UNIT_PX, g.compactHeight * 0.4f)
                        minimalText.text = content.criticalText
                        minimalText.setTextColor(accent)
                        minimalText.sized(WRAP, WRAP, Gravity.CENTER)
                    }

                    content.hasProgress -> {
                        minimalRing.bindProgress(content, accent)
                        minimalRingLogo.showLogo(content.logo, accent, content.logoTinted)
                        minimalProgress.sized(icon, icon, Gravity.CENTER)
                    }

                    else -> {
                        minimalLogo.showLogo(content.logo, accent, content.logoTinted)
                        minimalLogo.sized(icon, icon, Gravity.CENTER)
                    }
                }
            }

            is IslandContent.Device -> deviceBadge.sized(icon, icon, Gravity.CENTER)

            else -> null
        }
    }

    // --- Expanded ----------------------------------------------------------------------------

    /** Returns the expanded card for [content], or null if it has none. */
    fun bindExpanded(content: IslandContent?, g: NotchGeometry): View? =
        bindExpandedRaw(content, g)?.also(::styleTexts)

    /** Remembers whether a text is a main or secondary one, and its original size. */
    private class TextRole(val role: Int, val baseSizePx: Float)

    /** Applies the Customize text colours and size to every text in an expanded card. */
    private fun styleTexts(v: View) {
        if (v is TextView && v !is EditText) {
            val role = (v.tag as? TextRole) ?: TextRole(
                when (v.currentTextColor) {
                    Color.WHITE -> 0
                    0xA6FFFFFF.toInt() -> 1
                    else -> -1
                },
                v.textSize,
            ).also { v.tag = it }
            when (role.role) {
                0 -> v.setTextColor(Tweaks.i("text_primary"))
                1 -> v.setTextColor(Tweaks.i("text_secondary"))
            }
            v.setTextSize(TypedValue.COMPLEX_UNIT_PX, role.baseSizePx * (Tweaks.f("text_scale") / 100f))
        } else if (v is ViewGroup) {
            for (i in 0 until v.childCount) styleTexts(v.getChildAt(i))
        }
    }

    private fun bindExpandedRaw(content: IslandContent?, g: NotchGeometry): View? = when (content) {
        is IslandContent.Media -> media.bind(content, g)
        is IslandContent.Ongoing -> ongoing.bind(content, g)
        is IslandContent.Peek -> {
            peekLoaded = true
            peek.bind(content, g)
        }

        is IslandContent.Controls -> controls.bind(content, g)
        is IslandContent.Device -> device.bind(content, g)
        else -> null
    }

    /**
     * Expanded content wraps around the camera: the column that spans the middle starts just
     * below it, while views at the sides sit beside it.
     */
    private fun cameraClearance(g: NotchGeometry, content: IslandContent? = null) =
        if (iosLayout(content) || !g.isPortrait) 0 else (g.compactHeight - g.expandedMargin + dp(2)).toInt().coerceAtLeast(0)

    /** iOS look: the whole card (art, icons and text) starts below a black area around the camera. */
    private fun iosLayout(content: IslandContent? = null) = content !is IslandContent.Controls

    /** Extra space above an expanded card in the iOS look; the island adds it to its top padding. */
    fun expandedTopInset(g: NotchGeometry, content: IslandContent? = null): Int =
        if (iosLayout(content) && g.isPortrait) (g.compactHeight - g.expandedMargin + dp(2)).toInt().coerceAtLeast(0) else 0

    /** Top margin that vertically centres a view of [height] on the camera. */
    private fun besideCamera(g: NotchGeometry, height: Int) =
        if (iosLayout() || !g.isPortrait) 0 else (g.compactHeight / 2 - g.expandedMargin - height / 2f).toInt().coerceAtLeast(0)

    /** Radius for elements in the card's corners, concentric with the island's corners. */
    private fun concentricRadius(g: NotchGeometry) = g.expandedCornerRadius - g.expandedMargin

    private inner class MediaCard(val root: View) {
        private val frame = FrameLayout(context)
        private val art: ImageView = root.findViewById(R.id.art)
        private val textColumn: View = root.findViewById(R.id.textColumn)
        private val title: TextView = root.findViewById(R.id.title)
        private val artist: TextView = root.findViewById(R.id.artist)
        private val waveformSlot: FrameLayout = root.findViewById(R.id.waveformSlot)
        private val seekRow: View = root.findViewById(R.id.seekRow)
        private val seek: SeekBar = root.findViewById(R.id.seek)
        private val elapsed: TextView = root.findViewById(R.id.elapsed)
        private val remaining: TextView = root.findViewById(R.id.remaining)
        private val playPause: ImageButton = root.findViewById(R.id.playPause)
        private val previous: ImageButton = root.findViewById(R.id.previous)
        private val next: ImageButton = root.findViewById(R.id.next)
        private val outputDevice: ImageView = root.findViewById(R.id.outputDevice)
        private val wave = WaveformView(context)
        private var bound: IslandContent.Media? = null
        private var dragging = false

        private val ticker = object : Runnable {
            override fun run() {
                updatePosition()
                if (bound?.isPlaying == true) root.postDelayed(this, 500)
            }
        }

        init {
            frame.layoutParams = FrameLayout.LayoutParams(MATCH, WRAP)
            frame.clipToOutline = true
            frame.outlineProvider = roundedOutline(dp(22).toFloat())
            art.outlineProvider = roundedOutline(dp(9).toFloat())
            frame.addView(root, FrameLayout.LayoutParams(MATCH, WRAP))
            waveformSlot.addView(wave)
            // iOS transport controls are glyphs on the black surface, not filled buttons.
            listOf(previous, playPause, next).forEach { it.background = null }
            playPause.imageTintList = ColorStateList.valueOf(Color.WHITE)
            playPause.setOnClickListener {
                val m = bound ?: return@setOnClickListener
                if (m.isPlaying) m.controller.transportControls.pause()
                else m.controller.transportControls.play()
                pressBounce(playPause)
            }
            previous.setOnClickListener {
                bound?.controller?.transportControls?.skipToPrevious()
                pressBounce(previous)
            }
            next.setOnClickListener {
                bound?.controller?.transportControls?.skipToNext()
                pressBounce(next)
            }
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) showTimes(progress * 1000L, bound?.durationMs ?: 0L)
                }
                override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    dragging = false
                    bound?.controller?.transportControls?.seekTo(bar.progress * 1000L)
                }
            })
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { restartTicker() }
                override fun onViewDetachedFromWindow(v: View) { root.removeCallbacks(ticker) }
            })
        }

        fun bind(m: IslandContent.Media, g: NotchGeometry): View {
            val previousBound = bound
            val trackChanged = previousBound?.key == m.key &&
                (previousBound.title != m.title || previousBound.artist != m.artist)
            bound = m

            val pad = g.expandedMargin.toInt()
            val top = pad + expandedTopInset(g, m)
            (frame.layoutParams as FrameLayout.LayoutParams).setMargins(-pad, -top, -pad, -pad)
            (root.layoutParams as FrameLayout.LayoutParams).setMargins(pad, top, pad, pad)
            textColumn.setPadding(0, cameraClearance(g, m), 0, 0)
            waveformSlot.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = besideCamera(g, dp(18))
            }

            val accent = accentFor(m.art)
            // The Dynamic Island stays black; album colours belong to the artwork/waveform.
            frame.background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.BLACK)
            }

            val showArtwork = Tweaks.b("media_artwork") && m.art != null
            textColumn.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                marginStart = if (showArtwork) dp(12) else 0
            }
            val showTrack = {
                title.text = m.title
                artist.text = m.artist
                art.setImageBitmap(m.art)
                art.visibility = if (showArtwork) View.VISIBLE else View.GONE
            }
            if (trackChanged && root.isShown) textColumn.replaceContent(showTrack) else showTrack()

            wave.color = Color.WHITE
            wave.playing = m.isPlaying
            waveformSlot.visibility = if (m.isPlaying) View.VISIBLE else View.INVISIBLE
            playPause.setImageResource(if (m.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
            playPause.contentDescription = if (m.isPlaying) "Pause" else "Play"
            previous.contentDescription = "Previous track"
            next.contentDescription = "Next track"
            outputDevice.visibility = if (m.hasExternalOutput) View.VISIBLE else View.GONE
            outputDevice.contentDescription = if (m.hasExternalOutput) "Audio output connected" else null
            next.isEnabled = m.canSkipNext
            next.alpha = if (m.canSkipNext) 1f else 0.4f
            previous.isEnabled = m.canSkipPrevious
            previous.alpha = if (m.canSkipPrevious) 1f else 0.4f

            seekRow.visibility = if (Tweaks.b("media_progress") && m.durationMs > 0) View.VISIBLE else View.GONE
            seek.isEnabled = m.canSeek
            seek.alpha = if (m.canSeek) 1f else 0.55f
            seek.max = (m.durationMs / 1000L).toInt().coerceAtLeast(1)
            updatePosition()
            restartTicker()
            return frame
        }

        private fun pressBounce(view: View) {
            if (Tweaks.b("haptics")) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            view.animate().cancel()
            view.animate().scaleX(0.9f).scaleY(0.9f).setDuration(75).withEndAction {
                view.animate().scaleX(1f).scaleY(1f)
                    .setInterpolator(OvershootInterpolator(2.5f))
                    .setDuration(190)
                    .start()
            }.start()
        }

        private fun restartTicker() {
            root.removeCallbacks(ticker)
            if (root.isAttachedToWindow) ticker.run()
        }

        private fun updatePosition() {
            val m = bound ?: return
            if (dragging || m.durationMs <= 0L) return
            val position = m.currentPositionMs()
            seek.progress = (position / 1000L).toInt()
            showTimes(position, m.durationMs)
        }

        private fun showTimes(positionMs: Long, durationMs: Long) {
            elapsed.text = formatTime(positionMs)
            remaining.text = "-" + formatTime((durationMs - positionMs).coerceAtLeast(0L))
        }
    }

    /** One-shot cable-to-phone connection animation used by charging alerts. */
    private inner class ChargingConnectView(context: Context) : View(context) {
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val phone = RectF()
        private val plug = RectF()
        private val bolt = Path()
        private var progress = 0f
        private var animator: ValueAnimator? = null

        fun playConnect() {
            animator?.cancel()
            progress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 720L
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val u = min(width, height).toFloat().coerceAtLeast(1f)
            val left = (width - u) / 2f
            val top = (height - u) / 2f
            val save = canvas.save()
            canvas.translate(left, top)
            canvas.scale(u / 28f, u / 28f)

            stroke.color = Color.WHITE
            stroke.strokeWidth = 1.8f
            phone.set(7f, 1.5f, 21f, 24.5f)
            canvas.drawRoundRect(phone, 3f, 3f, stroke)
            stroke.strokeWidth = 1.4f
            canvas.drawRoundRect(11.5f, 3.8f, 16.5f, 4.7f, 0.7f, 0.7f, stroke)

            val plugTop = 27.5f - progress * 5.2f
            stroke.strokeWidth = 1.8f
            canvas.drawLine(14f, 31f, 14f, plugTop + 1.4f, stroke)
            plug.set(10.2f, plugTop - 1.4f, 17.8f, plugTop + 2.2f)
            fill.color = Color.WHITE
            canvas.drawRoundRect(plug, 1.2f, 1.2f, fill)
            stroke.strokeWidth = 1.2f
            canvas.drawLine(12f, plugTop - 1.4f, 12f, plugTop - 3.4f, stroke)
            canvas.drawLine(16f, plugTop - 1.4f, 16f, plugTop - 3.4f, stroke)

            if (progress > 0.48f) {
                val alpha = ((progress - 0.48f) / 0.52f * 255f).toInt().coerceIn(0, 255)
                fill.color = ColorUtils.setAlphaComponent(CHARGING_GREEN, alpha)
                bolt.reset()
                bolt.moveTo(15.7f, 8f)
                bolt.lineTo(11.8f, 14.8f)
                bolt.lineTo(14.1f, 14.8f)
                bolt.lineTo(12.7f, 20.5f)
                bolt.lineTo(17.2f, 12.7f)
                bolt.lineTo(14.8f, 12.7f)
                bolt.close()
                canvas.drawPath(bolt, fill)
            }
            canvas.restoreToCount(save)
        }

        override fun onDetachedFromWindow() {
            animator?.cancel()
            animator = null
            super.onDetachedFromWindow()
        }
    }

    private inner class OngoingCard(val root: View) {
        private val logo: ImageView = root.findViewById(R.id.logo)
        private val textColumn: View = root.findViewById(R.id.textColumn)
        private val title: TextView = root.findViewById(R.id.title)
        private val text: TextView = root.findViewById(R.id.text)
        private val chronometer: Chronometer = root.findViewById(R.id.chronometer)
        private val percent: TextView = root.findViewById(R.id.percent)
        private val progress: ProgressBar = root.findViewById(R.id.progress)
        private val actions: LinearLayout = root.findViewById(R.id.actions)

        fun bind(o: IslandContent.Ongoing, g: NotchGeometry): View {
            val accent = readableAccent(o.accentColor)
            if (o.isCall) {
                logo.setImageResource(R.drawable.ic_call)
                logo.imageTintList = ColorStateList.valueOf(if (o.isIncomingCall) CALL_GREEN else Color.WHITE)
                if (o.isIncomingCall) {
                    logo.animate().cancel()
                    logo.scaleX = 0.82f
                    logo.scaleY = 0.82f
                    logo.animate().scaleX(1f).scaleY(1f)
                        .setInterpolator(OvershootInterpolator(2.2f))
                        .setDuration(320)
                        .start()
                }
            } else {
                logo.showLogo(o.logo, accent, o.logoTinted)
            }
            textColumn.setPadding(0, cameraClearance(g, o), 0, 0)
            title.text = o.title
            text.text = o.text.ifBlank {
                if (o.isCall) context.getString(if (o.isIncomingCall) R.string.call_incoming else R.string.call_active) else ""
            }
            text.visibility = if (o.text.isBlank()) View.GONE else View.VISIBLE

            if (o.chronometerBase != null) {
                chronometer.visibility = View.VISIBLE
                chronometer.bindTimer(o)
                chronometer.setTextColor(accent)
            } else {
                chronometer.stop()
                chronometer.visibility = View.GONE
            }

            // Beside the camera: the timer, else the app's short critical text, else a percentage.
            val bigText = when {
                o.chronometerBase != null -> null
                o.criticalText != null -> o.criticalText
                o.progressMax > 0 && !o.indeterminate -> context.getString(R.string.percent, o.progress * 100 / o.progressMax)
                else -> null
            }
            percent.visibility = if (bigText != null) View.VISIBLE else View.GONE
            percent.text = bigText
            percent.setTextColor(accent)
            // The big number sits beside the camera, on its trailing side.
            listOf(chronometer, percent).forEach { v ->
                v.measure(UNSPECIFIED, UNSPECIFIED)
                v.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = besideCamera(g, v.measuredHeight) }
            }

            progress.visibility = if (o.hasProgress) View.VISIBLE else View.GONE
            progress.isIndeterminate = o.indeterminate
            if (!o.indeterminate) {
                progress.max = o.progressMax.coerceAtLeast(1)
                progress.progress = o.progress
            }
            progress.progressTintList = ColorStateList.valueOf(accent)
            progress.indeterminateTintList = ColorStateList.valueOf(accent)

            bindActions(o, accent)
            return root
        }

        /**
         * Apple: offer simple, direct actions that respond to the activity (answer a call,
         * pause a timer), and keep them few. The last action is the primary one.
         */
        private fun bindActions(o: IslandContent.Ongoing, accent: Int) {
            actions.removeAllViews()
            actions.visibility = if (o.actions.isEmpty()) View.GONE else View.VISIBLE
            o.actions.forEachIndexed { index, action ->
                val primary = index == o.actions.lastIndex
                val (background, foreground) = when {
                    // Incoming calls list Decline then Answer; an active call just Hang up.
                    o.isCall && o.actions.size == 2 -> if (primary) CALL_GREEN to Color.WHITE else CALL_RED to Color.WHITE
                    o.isCall -> CALL_RED to Color.WHITE
                    primary -> accent to Color.BLACK
                    else -> ColorUtils.setAlphaComponent(Color.WHITE, 46) to Color.WHITE
                }
                val button = TextView(context).apply {
                    text = action.title
                    setTextColor(foreground)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    minWidth = dp(76)
                    setPadding(dp(18), dp(10), dp(18), dp(10))
                    this.background = GradientDrawable().apply {
                        cornerRadius = dp(22).toFloat()
                        setColor(background)
                    }
                    setOnClickListener { callbacks.onAction(action.intent) }
                }
                actions.addView(
                    button,
                    LinearLayout.LayoutParams(WRAP, WRAP).apply { if (index > 0) marginStart = dp(10) },
                )
            }
        }
    }

    private inner class DeviceCard(val root: View) {
        private val icon: ImageView = root.findViewById(R.id.deviceIcon)
        private val name: TextView = root.findViewById(R.id.deviceName)
        private val subtitle: TextView = root.findViewById(R.id.deviceSubtitle)
        private val batteryGroup: View = root.findViewById(R.id.deviceBatteryGroup)
        private val batteryText: TextView = root.findViewById(R.id.deviceBatteryText)
        private val batteryBar: ProgressBar = root.findViewById(R.id.deviceBatteryBar)
        private var lastAddress: String? = null

        fun bind(device: IslandContent.Device, g: NotchGeometry): View {
            name.text = device.name
            subtitle.setText(R.string.device_connected_subtitle)
            icon.setImageResource(R.drawable.ic_headphones)
            icon.background = oval(0xFF234A83.toInt())
            icon.imageTintList = ColorStateList.valueOf(Color.WHITE)

            val level = device.battery
            batteryGroup.visibility = if (level == null) View.GONE else View.VISIBLE
            if (level != null) {
                batteryText.text = context.getString(R.string.percent, level)
                val tint = if (level > 20) 0xFF64B5F6.toInt() else LOW_ORANGE
                batteryText.setTextColor(tint)
                batteryBar.progress = level
                batteryBar.progressTintList = ColorStateList.valueOf(tint)
            }

            root.setPadding(dp(16), cameraClearance(g, device), dp(16), dp(16))
            if (lastAddress != device.address) {
                lastAddress = device.address
                icon.alpha = 0.45f
                icon.scaleX = 0.72f
                icon.scaleY = 0.72f
                icon.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setInterpolator(OvershootInterpolator(2.3f))
                    .setDuration(320)
                    .start()
            }
            return root
        }
    }

    private inner class PeekCard(val root: View) {
        private val content: View = root.findViewById(R.id.content)
        private val icon: ImageView = root.findViewById(R.id.icon)
        private val textColumn: View = root.findViewById(R.id.textColumn)
        private val contextSource: TextView = root.findViewById(R.id.contextSource)
        private val contextTime: TextClock = root.findViewById(R.id.contextTime)
        private val title: TextView = root.findViewById(R.id.title)
        private val badge: TextView = root.findViewById(R.id.badge)
        private val text: TextView = root.findViewById(R.id.text)
        private val replyRow: View = root.findViewById(R.id.replyRow)
        private val chips: LinearLayout = root.findViewById(R.id.chips)
        private val replyButton: View = root.findViewById(R.id.replyButton)
        private val composeRow: View = root.findViewById(R.id.composeRow)
        private val input: EditText = root.findViewById(R.id.input)
        private val send: View = root.findViewById(R.id.send)
        private val sent: View = root.findViewById(R.id.sent)
        private val codeRow: View = root.findViewById(R.id.codeRow)
        private val codeChip: TextView = root.findViewById(R.id.codeChip)
        private var bound: IslandContent.Peek? = null

        var composing = false
            private set

        init {
            // Minimal pop-up: small avatar, one line of text, no reply row.
            icon.updateLayoutParams<ViewGroup.LayoutParams> {
                width = dp(PEEK_ICON_DP)
                height = dp(PEEK_ICON_DP)
            }
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            text.maxLines = 1
            // Large icons are usually contact photos; round them like avatars.
            icon.clipToOutline = true
            icon.outlineProvider = roundedOutline(fraction = 0.5f)
            replyButton.setOnClickListener { openCompose() }
            send.setOnClickListener { submit(input.text.toString()) }
            input.setOnEditorActionListener { _, actionId, _ ->
                (actionId == EditorInfo.IME_ACTION_SEND).also { if (it) submit(input.text.toString()) }
            }
        }

        private fun cornerSourceLabel(p: IslandContent.Peek): String {
            val appName = when (p.packageName) {
                WHATSAPP_PACKAGE -> "WhatsApp"
                null -> context.getString(R.string.peek_context_unknown)
                else -> runCatching {
                    val info = context.packageManager.getApplicationInfo(p.packageName, 0)
                    context.packageManager.getApplicationLabel(info).toString()
                }.getOrElse {
                    p.packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                }
            }
            val kind = if (p.reply != null || p.packageName == WHATSAPP_PACKAGE || p.packageName == INSTAGRAM_PACKAGE) {
                context.getString(R.string.peek_context_message)
            } else {
                context.getString(R.string.peek_context_alert)
            }
            return when (Tweaks.i("peek_corner_style")) {
                0 -> appName
                2 -> kind
                else -> "$appName · $kind"
            }.uppercase()
        }

        fun bind(p: IslandContent.Peek, g: NotchGeometry): View {
            // A different notification, or new text in the same one, starts fresh, unless the
            // user is mid-reply (a follow-up message shouldn't wipe what they're typing).
            if (!composing && (bound?.notificationKey != p.notificationKey || bound?.text != p.text)) resetReplyState()
            bound = p
            if (p.icon != null) {
                icon.imageTintList = null
                icon.setImageDrawable(p.icon)
            } else {
                icon.showLogo(p.logo, readableAccent(p.accentColor))
            }
            val clearance = cameraClearance(g, p)
            val cameraInset = expandedTopInset(g, p)
            content.setPadding(0, cameraInset, 0, 0)
            textColumn.setPadding(0, clearance, 0, 0)
            // Overlay the live clock in the camera's upper-right corner. Size it to the
            // available half-width so it never crosses the camera or creates another line.
            val peekCardWidth = min(g.expandedWidth, dp(Tweaks.f("peek_width").toInt()).toFloat())
            val cornerWidth = (peekCardWidth / 2f - g.expandedMargin - dp(4))
                .toInt().coerceAtLeast(dp(72))
            val hasCameraCorners = g.isPortrait && g.hasCutout
            contextSource.text = cornerSourceLabel(p)
            contextSource.maxWidth = cornerWidth
            contextSource.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tweaks.f("peek_corner_text_size"))
            contextSource.visibility = if (hasCameraCorners && Tweaks.b("peek_context_source")) View.VISIBLE else View.GONE
            contextSource.translationY = (g.compactHeight / 2f - g.expandedMargin - dp(5)).coerceAtLeast(0f)

            contextTime.maxWidth = cornerWidth
            contextTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tweaks.f("peek_corner_text_size"))
            contextTime.visibility = if (hasCameraCorners && Tweaks.b("peek_context_time")) View.VISIBLE else View.GONE
            contextTime.translationY = (g.compactHeight / 2f - g.expandedMargin - dp(5)).coerceAtLeast(0f)
            icon.visibility = if (Tweaks.b("peek_avatar")) View.VISIBLE else View.GONE
            icon.updateLayoutParams<LinearLayout.LayoutParams> {
                width = dp(Tweaks.f("peek_icon_dp").toInt())
                height = dp(Tweaks.f("peek_icon_dp").toInt())
                // Match the top inset applied to the message column so the avatar sits level
                // with the sender and first line instead of floating above them.
                topMargin = clearance
            }
            text.maxLines = Tweaks.f("peek_lines").toInt().coerceIn(1, 4)
            title.text = p.title
            title.visibility = if (Tweaks.b("peek_title")) View.VISIBLE else View.GONE
            text.text = p.text
            text.visibility = if (Tweaks.b("peek_text") && p.text.isNotBlank()) View.VISIBLE else View.GONE

            // Apple: a single activity that rotates through events beats a pile of banners.
            badge.text = listOfNotNull(
                p.count.takeIf { it > 1 }?.let { context.getString(R.string.new_count, it) },
                queuedPeeks.takeIf { it > 0 }?.let { context.getString(R.string.more_count, it) },
            ).joinToString(" · ")
            badge.visibility = if (badge.text.isEmpty() || !Tweaks.b("peek_badge")) View.GONE else View.VISIBLE

            input.hint = p.reply?.label ?: context.getString(R.string.reply_hint)
            if (!Tweaks.b("peek_reply") && !p.isTest) {
                replyRow.visibility = View.GONE
                composeRow.visibility = View.GONE
                sent.visibility = View.GONE
            } else if (sent.visibility != View.VISIBLE) {
                replyRow.visibility = if (p.reply != null && !composing) View.VISIBLE else View.GONE
                composeRow.visibility = if (composing) View.VISIBLE else View.GONE
            }
            val code = if (Tweaks.b("peek_copy_code")) findCode(p.text) else null
            codeRow.visibility = if (code != null) View.VISIBLE else View.GONE
            if (code != null) {
                codeChip.text = context.getString(R.string.copy_code, code)
                codeChip.setOnClickListener {
                    copyCode(code)
                    codeChip.text = context.getString(R.string.code_copied)
                    if (Tweaks.b("haptics")) codeChip.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    codeChip.animate().cancel()
                    codeChip.animate().scaleX(1.14f).scaleY(1.14f).setDuration(90).withEndAction {
                        codeChip.animate().scaleX(1f).scaleY(1f).setDuration(220)
                            .setInterpolator(OvershootInterpolator(3f)).start()
                    }.start()
                }
            }
            chips.removeAllViews()
            if (Tweaks.b("peek_reply") || p.isTest) p.smartReplies.forEachIndexed { index, suggestion ->
                chips.addView(
                    TextView(context).apply {
                        text = suggestion
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding(dp(14), dp(8), dp(14), dp(8))
                        setBackgroundResource(R.drawable.island_chip_bg)
                        setOnClickListener { submit(suggestion) }
                    },
                    LinearLayout.LayoutParams(WRAP, WRAP).apply { if (index > 0) marginStart = dp(8) },
                )
            }
            return root
        }

        /** A 4-8 digit code, but only when the message says it is a code (avoids phone numbers). */
        private fun findCode(text: String): String? {
            if (!CODE_HINT.containsMatchIn(text)) return null
            return CODE_DIGITS.find(text)?.groupValues?.get(1)
        }

        private fun copyCode(code: String) {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java) ?: return
            val clip = android.content.ClipData.newPlainText("code", code)
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
            runCatching { cm.setPrimaryClip(clip) }
            val clearAfter = Tweaks.ms("peek_code_clear_s")
            if (clearAfter > 0) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    runCatching {
                        if (android.os.Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip()
                    }
                }, clearAfter)
            }
        }

        private fun openCompose() {
            composing = true
            replyRow.visibility = View.GONE
            composeRow.visibility = View.VISIBLE
            callbacks.onComposeChanged(true)
            input.requestFocus()
        }

        fun closeCompose() {
            if (!composing) return
            composing = false
            input.text.clear()
            composeRow.visibility = View.GONE
            replyRow.visibility = if (bound?.reply != null) View.VISIBLE else View.GONE
            callbacks.onComposeChanged(false)
        }

        private fun submit(message: String) {
            val p = bound ?: return
            if (message.isBlank()) return
            callbacks.onSendReply(p, message.trim())
            val wasComposing = composing
            composing = false
            input.text.clear()
            replyRow.visibility = View.GONE
            composeRow.visibility = View.GONE
            sent.visibility = View.VISIBLE
            if (wasComposing) callbacks.onComposeChanged(false)
        }

        private fun resetReplyState() {
            composing = false
            input.text.clear()
            sent.visibility = View.GONE
            composeRow.visibility = View.GONE
        }
    }

    /** Flashlight, quick shot, screenshot and lock: one tap each. */
    private inner class ControlsCard(val root: View) {
        private val buttons = mapOf(
            IslandContent.Controls.Action.TORCH to Triple(R.id.torch, R.drawable.ic_flashlight, R.string.control_torch),
            IslandContent.Controls.Action.QUICKSHOT to Triple(R.id.dnd, R.drawable.ic_camera, R.string.control_quickshot),
            IslandContent.Controls.Action.SCREENSHOT to Triple(R.id.screenshot, R.drawable.ic_screenshot, R.string.control_screenshot),
            IslandContent.Controls.Action.LOCK to Triple(R.id.lock, R.drawable.ic_lock, R.string.control_lock),
            IslandContent.Controls.Action.TIMER to Triple(R.id.timer, R.drawable.ic_timer, R.string.control_timer),
            IslandContent.Controls.Action.STOPWATCH to Triple(R.id.stopwatch, R.drawable.ic_stopwatch, R.string.control_stopwatch),
        ).mapValues { (action, spec) ->
            val (id, iconRes, label) = spec
            root.findViewById<View>(id).apply {
                findViewById<ImageView>(R.id.controlIcon).setImageResource(iconRes)
                findViewById<TextView>(R.id.controlLabel).setText(label)
                contentDescription = context.getString(label)
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    callbacks.onControl(action)
                }
            }
        }

        private val dropHint: View = root.findViewById(R.id.dropHint)
        private val shelfRow: View = root.findViewById(R.id.shelfRow)
        private val shelfItems: LinearLayout = root.findViewById(R.id.shelfItems)
        private val toolsRow: View = root.findViewById(R.id.toolsRow)

        init {
            root.findViewById<View>(R.id.shelfClear).setOnClickListener { callbacks.onShelfClear() }
        }

        fun bind(c: IslandContent.Controls, g: NotchGeometry): View {
            root.setPadding(0, cameraClearance(g, c), 0, 0)
            dropHint.visibility = if (c.dropTarget) View.VISIBLE else View.GONE
            shelfRow.visibility = if (c.shelf.isEmpty()) View.GONE else View.VISIBLE
            toolsRow.visibility = if (Tweaks.b("ctl_timer") || Tweaks.b("ctl_stopwatch")) View.VISIBLE else View.GONE
            bindShelf(c.shelf)
            style(IslandContent.Controls.Action.TORCH, active = c.torchOn, activeColor = TORCH_YELLOW)
            style(IslandContent.Controls.Action.QUICKSHOT, active = false, activeColor = 0)
            style(IslandContent.Controls.Action.SCREENSHOT, active = false, activeColor = 0)
            style(IslandContent.Controls.Action.LOCK, active = false, activeColor = 0)
            style(IslandContent.Controls.Action.TIMER, active = false, activeColor = 0)
            style(IslandContent.Controls.Action.STOPWATCH, active = false, activeColor = 0)
            buttons.getValue(IslandContent.Controls.Action.TORCH).visibility =
                if (c.torchAvailable && Tweaks.b("ctl_torch")) View.VISIBLE else View.GONE
            buttons.getValue(IslandContent.Controls.Action.QUICKSHOT).visibility =
                if (Tweaks.b("ctl_quickshot")) View.VISIBLE else View.GONE
            buttons.getValue(IslandContent.Controls.Action.SCREENSHOT).visibility =
                if (Tweaks.b("ctl_screenshot")) View.VISIBLE else View.GONE
            buttons.getValue(IslandContent.Controls.Action.LOCK).visibility =
                if (Tweaks.b("ctl_lock")) View.VISIBLE else View.GONE
            buttons.getValue(IslandContent.Controls.Action.TIMER).visibility =
                if (Tweaks.b("ctl_timer")) View.VISIBLE else View.GONE
            buttons.getValue(IslandContent.Controls.Action.STOPWATCH).visibility =
                if (Tweaks.b("ctl_stopwatch")) View.VISIBLE else View.GONE
            return root
        }

        private var boundShelf: List<Shelf.Item>? = null

        /** Newest first: one tile per item, rebuilt only when the shelf changes. */
        private fun bindShelf(items: List<Shelf.Item>) {
            if (items == boundShelf) return
            boundShelf = items
            shelfItems.removeAllViews()
            items.asReversed().forEachIndexed { index, item ->
                shelfItems.addView(
                    shelfTile(item),
                    LinearLayout.LayoutParams(dp(SHELF_TILE_DP), dp(SHELF_TILE_DP)).apply { if (index > 0) marginStart = dp(10) },
                )
            }
        }

        private fun shelfTile(item: Shelf.Item): View {
            val radius = dp(14).toFloat()
            val tile = FrameLayout(context).apply {
                clipToOutline = true
                outlineProvider = roundedOutline(radius)
                background = GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(ColorUtils.setAlphaComponent(Color.WHITE, 36))
                }
                contentDescription = item.name
                setOnClickListener { callbacks.onShelfOpen(item) }
                setOnLongClickListener {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    callbacks.onShelfDrag(item, this)
                    true
                }
            }
            when (item.kind) {
                Shelf.Item.Kind.IMAGE -> tile.addView(
                    ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageBitmap(Shelf.thumbnail(context, item, dp(SHELF_TILE_DP)))
                    },
                    FrameLayout.LayoutParams(MATCH, MATCH),
                )

                Shelf.Item.Kind.TEXT -> tile.addView(
                    TextView(context).apply {
                        text = item.text ?: item.name
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                        maxLines = 4
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(7), dp(6), dp(7), dp(6))
                    },
                    FrameLayout.LayoutParams(MATCH, MATCH),
                )

                Shelf.Item.Kind.FILE -> {
                    tile.addView(
                        ImageView(context).apply {
                            setImageResource(R.drawable.ic_file)
                            imageTintList = ColorStateList.valueOf(SHELF_BLUE)
                        },
                        FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER).apply { bottomMargin = dp(8) },
                    )
                    tile.addView(
                        TextView(context).apply {
                            text = item.name.substringAfterLast('.', "").take(4).uppercase()
                            setTextColor(Color.WHITE)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                            typeface = Typeface.DEFAULT_BOLD
                        },
                        FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(6) },
                    )
                }
            }
            tile.addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_close)
                    imageTintList = ColorStateList.valueOf(Color.WHITE)
                    background = oval(ColorUtils.setAlphaComponent(Color.BLACK, 170))
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    contentDescription = context.getString(R.string.shelf_remove)
                    setOnClickListener { callbacks.onShelfRemove(item) }
                },
                FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(3), dp(3), 0) },
            )
            return tile
        }

        private fun style(action: IslandContent.Controls.Action, active: Boolean, activeColor: Int) {
            val icon = buttons.getValue(action).findViewById<ImageView>(R.id.controlIcon)
            icon.background = oval(if (active) activeColor else ColorUtils.setAlphaComponent(Color.WHITE, 46))
            icon.imageTintList = ColorStateList.valueOf(if (active && action == IslandContent.Controls.Action.TORCH) Color.BLACK else Color.WHITE)
        }
    }

    // --- Helpers -----------------------------------------------------------------------------

    private fun artView(radiusFraction: Float) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = roundedOutline(fraction = radiusFraction)
        setBackgroundResource(R.drawable.island_art_placeholder)
    }

    private fun logoView() = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }

    private fun boldText() = TextView(context).apply {
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        includeFontPadding = false
    }

    private fun boldChronometer() = Chronometer(context).apply {
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    /** Shows an app's monochrome logo mark tinted in its colour, without a container. */
    private fun ImageView.showLogo(logo: Drawable?, accent: Int, tinted: Boolean = true) {
        setImageDrawable(logo?.constantState?.newDrawable()?.mutate() ?: logo)
        imageTintList = if (tinted) ColorStateList.valueOf(accent) else null
    }

    /** Icon and colour for a system moment. Silent and critical battery use iOS's alert red. */
    private fun statusStyle(kind: IslandContent.Status.Kind): Pair<Int, Int> = when (kind) {
        IslandContent.Status.Kind.RING -> R.drawable.ic_bell to Color.WHITE
        IslandContent.Status.Kind.VIBRATE -> R.drawable.ic_vibrate to Color.WHITE
        IslandContent.Status.Kind.SILENT -> R.drawable.ic_bell_off to ALERT_RED
        IslandContent.Status.Kind.UNLOCK -> R.drawable.ic_lock_open to Color.WHITE
        IslandContent.Status.Kind.FULL -> R.drawable.ic_bolt to CHARGING_GREEN
        IslandContent.Status.Kind.LOW -> R.drawable.ic_battery_alert to LOW_ORANGE
        IslandContent.Status.Kind.CRITICAL -> R.drawable.ic_battery_alert to ALERT_RED
        IslandContent.Status.Kind.SHELF -> R.drawable.ic_shelf to SHELF_BLUE
        IslandContent.Status.Kind.SHELF_FAILED -> R.drawable.ic_shelf to ALERT_RED
        IslandContent.Status.Kind.CAMERA -> R.drawable.ic_camera to Color.WHITE
    }

    /** A short, damped bell swing for the transition into ring mode. */
    private fun playRinger() {
        val speed = (Tweaks.f("status_anim_speed") / 100f).coerceIn(0.5f, 2f)
        val beat = (105f / speed).toLong().coerceAtLeast(45L)
        statusIcon.rotation = 0f
        statusIcon.animate().rotation(-19f).setDuration(beat).withEndAction {
            statusIcon.animate().rotation(15f).setDuration(beat).withEndAction {
                statusIcon.animate().rotation(-9f).setDuration(beat).withEndAction {
                    statusIcon.animate().rotation(0f)
                        .setInterpolator(OvershootInterpolator(1.6f))
                        .setDuration((beat * 1.25f).toLong())
                        .start()
                }.start()
            }.start()
        }.start()
    }

    /** The handset shakes in short, crisp pulses when vibrate mode is selected. */
    private fun playVibrate() {
        val speed = (Tweaks.f("status_anim_speed") / 100f).coerceIn(0.5f, 2f)
        val beat = (68f / speed).toLong().coerceAtLeast(35L)
        statusIcon.translationX = 0f
        statusIcon.animate().translationX(-dp(4).toFloat()).rotation(-11f).setDuration(beat).withEndAction {
            statusIcon.animate().translationX(dp(4).toFloat()).rotation(11f).setDuration(beat).withEndAction {
                statusIcon.animate().translationX(-dp(3).toFloat()).rotation(-8f).setDuration(beat).withEndAction {
                    statusIcon.animate().translationX(0f).rotation(0f)
                        .setInterpolator(OvershootInterpolator(2f))
                        .setDuration((beat * 1.4f).toLong())
                        .start()
                }.start()
            }.start()
        }.start()
    }

    /** Silent mode gives the crossed-out bell a quick, deliberate pulse. */
    private fun playSilent() {
        val speed = (Tweaks.f("status_anim_speed") / 100f).coerceIn(0.5f, 2f)
        statusIcon.alpha = 0.35f
        statusIcon.scaleX = 0.72f
        statusIcon.scaleY = 0.72f
        statusIcon.rotation = -10f
        statusIcon.animate().alpha(1f).scaleX(1.18f).scaleY(1.18f).rotation(0f)
            .setInterpolator(OvershootInterpolator(2.7f))
            .setDuration((270f / speed).toLong().coerceAtLeast(120L))
            .withEndAction {
                statusIcon.animate().scaleX(1f).scaleY(1f)
                    .setDuration(110L)
                    .start()
            }.start()
    }

    /** The padlock opens with a strong spring, then snaps back into its resting shape. */
    private fun playUnlock() {
        val speed = (Tweaks.f("status_anim_speed") / 100f).coerceIn(0.5f, 2f)
        val squeeze = (105f / speed).toLong().coerceAtLeast(45L)
        val settle = (360f / speed).toLong().coerceAtLeast(140L)
        statusIcon.animate().scaleX(0.42f).scaleY(0.42f).rotation(-34f)
            .translationY(dp(7).toFloat()).alpha(0.25f)
            .setDuration(squeeze).withEndAction {
                statusIcon.setImageResource(R.drawable.ic_lock_open)
                statusIcon.animate().scaleX(1.42f).scaleY(1.42f).rotation(14f)
                    .translationY(-dp(3).toFloat()).alpha(1f)
                    .setInterpolator(OvershootInterpolator(3.2f))
                    .setDuration(settle).withEndAction {
                        statusIcon.animate().scaleX(1f).scaleY(1f).rotation(0f).translationY(0f)
                            .setDuration(120L).start()
                    }.start()
                statusIcon.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }.start()
    }

    /** Reset one-shot animations when a transient preview leaves the island. */
    fun resetStatusAnimations() {
        if (statusAnimationKey == null) return
        statusIcon.animate().cancel()
        statusIcon.rotation = 0f
        statusIcon.translationX = 0f
        statusIcon.translationY = 0f
        statusIcon.alpha = 1f
        statusIcon.scaleX = 1f
        statusIcon.scaleY = 1f
        statusAnimationKey = null
        unlockAnimated = false
        ringerAnimated = false
    }

    private fun ProgressRingView.bindProgress(o: IslandContent.Ongoing, accent: Int) {
        color = accent
        indeterminate = o.indeterminate
        progress = o.progress / o.progressMax.coerceAtLeast(1).toFloat()
    }

    private fun Chronometer.bindTimer(o: IslandContent.Ongoing) {
        val wallBase = o.chronometerBase ?: return
        // Chronometer counts on the elapsed-realtime clock; notifications use wall time.
        base = wallBase - System.currentTimeMillis() + SystemClock.elapsedRealtime()
        isCountDown = o.countDown
        start()
    }

    /** Fades and nudges a view out, applies [update], and brings it back (≤ 2 s per Apple). */
    private fun View.replaceContent(update: () -> Unit) {
        animate().cancel()
        animate().alpha(0f).translationY(-dp(4).toFloat()).setDuration(120).withEndAction {
            update()
            translationY = dp(4).toFloat()
            animate().alpha(1f).translationY(0f).setDuration(220).start()
        }.start()
    }

    private val artAccents = LruCache<Bitmap, Int>(8)

    /** A bright colour pulled from the album art, used for the waveform and key line. */
    private fun accentFor(art: Bitmap?): Int {
        if (art == null || art.isRecycled) return Color.WHITE
        artAccents.get(art)?.let { return it }
        val average = runCatching {
            val readable = if (art.config == Bitmap.Config.HARDWARE) art.copy(Bitmap.Config.ARGB_8888, false) else art
            readable.scale(1, 1).getPixel(0, 0)
        }.getOrDefault(Color.WHITE)
        val accent = readableAccent(average)
        artAccents.put(art, accent)
        return accent
    }

    private fun View.sized(width: Int, height: Int, gravity: Int): View {
        layoutParams = FrameLayout.LayoutParams(width, height, gravity or Gravity.CENTER_VERTICAL)
        return this
    }

    private fun oval(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun dp(value: Int) = (value * density).toInt()

    companion object {
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private val UNSPECIFIED = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        private const val SHELF_TILE_DP = 60
        private const val DEFAULT_PLAYER_TONE = 0xFF2B2930.toInt()

        /** Words that say a number in a message is a one-time code (English and Italian). */
        private val CODE_HINT = Regex("(code|otp|verif|passcode|password|pin\\b|one-time|codice|monouso|conferma)", RegexOption.IGNORE_CASE)
        private val CODE_DIGITS = Regex("(?<![\\d.,+-])(\\d{4,8})(?![\\d.,-])")

        /** Notification pop-up: avatar size, and whether the reply row / quick replies show. */
        private const val PEEK_ICON_DP = 34
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val INSTAGRAM_PACKAGE = "com.instagram.android"
        private const val SHOW_PEEK_REPLY = false
        private const val LEADING = Gravity.END
        private const val TRAILING = Gravity.START
        private val CHARGING_GREEN = Color.rgb(48, 209, 88)
        private val CALL_GREEN = Color.rgb(48, 209, 88)
        private val CALL_RED = Color.rgb(255, 69, 58)
        private val ALERT_RED = Color.rgb(255, 69, 58)
        private val LOW_ORANGE = Color.rgb(255, 159, 10)
        private val TORCH_YELLOW = Color.rgb(255, 214, 10)
        private val SHELF_BLUE = Color.rgb(100, 210, 255)

        /** Brightens and saturates [color] so it reads on the black island. */
        fun readableAccent(color: Int): Int {
            if (color == 0) return Color.rgb(10, 132, 255)
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color, hsl)
            if (hsl[1] < 0.15f) return Color.WHITE
            hsl[1] = hsl[1].coerceAtLeast(0.55f)
            hsl[2] = hsl[2].coerceIn(0.6f, 0.75f)
            return ColorUtils.HSLToColor(hsl)
        }

        private val UNIT_ABBREVIATIONS = listOf(
            Regex("""(\d+)\s*(minutes|minute|mins|min)\b""", RegexOption.IGNORE_CASE) to "$1m",
            Regex("""(\d+)\s*(hours|hour|hrs|hr)\b""", RegexOption.IGNORE_CASE) to "$1h",
            Regex("""(\d+)\s*(seconds|second|secs|sec)\b""", RegexOption.IGNORE_CASE) to "$1s",
            Regex("""(\d+(?:\.\d+)?)\s*(kilometres|kilometers|kms|km)\b""", RegexOption.IGNORE_CASE) to "$1km",
            Regex("""(\d+)\s*(metres|meters)\b""", RegexOption.IGNORE_CASE) to "$1m",
        )

        /** Apple: "use shortened units or less precise data" when space is tight. */
        fun abbreviate(text: String): String =
            UNIT_ABBREVIATIONS.fold(text) { acc, (regex, replacement) -> acc.replace(regex, replacement) }

        fun formatTime(ms: Long): String {
            val total = abs(ms) / 1000
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }

        private fun roundedOutline(radius: Float = 0f, fraction: Float = 0f) = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val r = if (fraction > 0f) view.width * fraction else radius
                outline.setRoundRect(0, 0, view.width, view.height, max(r, 0f))
            }
        }
    }
}