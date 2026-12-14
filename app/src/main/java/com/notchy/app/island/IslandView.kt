package com.notchy.app.island

import com.notchy.app.Tweaks
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import com.notchy.app.shelf.Shelf
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The island: a black pill that morphs between idle, compact and expanded shapes with spring
 * physics, plus a detached "minimal" bubble when a second activity is running. Modelled on
 * Apple's Live Activity guidelines:
 * - tap opens the app; touch and hold expands;
 * - compact content hugs the camera and the pill is only as wide as its content;
 * - with two activities, the first stays attached on the leading side and the second
 *   detaches into a bubble;
 * - alerting updates briefly show the expanded presentation.
 *
 * Everything is laid out and drawn in *screen* coordinates, in a fixed, non-touchable window
 * at the top-left of the screen. Touches arrive through [dispatchScreenTouch] from a separate
 * touch window that the [Host] keeps over the island.
 */
@SuppressLint("ViewConstructor")
class IslandView(context: Context, private val host: Host) : FrameLayout(context) {

    interface Host {
        /** The touch window should now cover [bounds] (screen coordinates). */
        fun onWindowBoundsChanged(bounds: Rect, touchable: Boolean, watchOutside: Boolean)

        /** The user wants to open the app behind [content]. */
        fun onOpen(content: IslandContent)

        /** The user pressed one of an activity's action buttons. */
        fun onAction(intent: PendingIntent)

        fun onControl(action: IslandContent.Controls.Action)

        /** Long-press on the empty island, or double tap: show quick controls and the shelf. */
        fun onIdleLongPress()

        /** Swipe down on the empty island: it sits on the status bar, so open the shade. */
        fun onOpenShade()

        fun onSendReply(peek: IslandContent.Peek, text: String)

        /** The island needs keyboard focus (while typing a reply) or should give it back. */
        fun setKeyboardFocus(focused: Boolean)

        fun onShelfOpen(item: Shelf.Item)

        /** Start dragging [item] out of the island; [tile] draws the drag shadow. */
        fun onShelfDrag(item: Shelf.Item, tile: View)

        fun onShelfRemove(item: Shelf.Item)

        fun onShelfClear()
    }

    private enum class Mode { HIDDEN, IDLE, COMPACT, EXPANDED }

    /** Where the compact pill and the bubble go, in screen x coordinates. */
    private data class Arrangement(
        val left: Float,
        val right: Float,
        val leadingWidth: Float,
        val trailingWidth: Float,
        val bubbleLeft: Float,
        val bubbleWidth: Float,
        /** The trailing content moved to the camera's left, after the leading content. */
        val trailingOnLeft: Boolean = false,
    )

    private val renderer: IslandRenderer = IslandRenderer(
        context,
        object : IslandRenderer.Callbacks {
            override fun onAction(intent: PendingIntent) = host.onAction(intent)

            override fun onControl(action: IslandContent.Controls.Action) {
                IslandStore.extendTransient()
                host.onControl(action)
            }

            override fun onSendReply(peek: IslandContent.Peek, text: String) {
                host.onSendReply(peek, text)
                // Show "Sent" for a moment, then get out of the way.
                IslandStore.pinTransient(true)
                refresh()
                postDelayed({ IslandStore.dismissTransient() }, SENT_MS)
            }

            override fun onComposeChanged(composing: Boolean) {
                host.setKeyboardFocus(composing)
                IslandStore.pinTransient(composing)
                if (composing) removeCallbacks(autoCollapse) else scheduleAutoCollapse()
                refresh()
            }

            override fun onShelfOpen(item: Shelf.Item) {
                IslandStore.dismissTransient()
                host.onShelfOpen(item)
            }

            override fun onShelfDrag(item: Shelf.Item, tile: View) = host.onShelfDrag(item, tile)

            override fun onShelfRemove(item: Shelf.Item) {
                IslandStore.extendTransient()
                host.onShelfRemove(item)
            }

            override fun onShelfClear() {
                IslandStore.dismissTransient()
                host.onShelfClear()
            }
        },
    )
    private val leadingSlot = FrameLayout(context)
    private val trailingSlot = FrameLayout(context)
    private val bubbleSlot = FrameLayout(context)
    private val expandedSlot = FrameLayout(context)

    private var geometry: NotchGeometry? = null
    private var primary: IslandContent? = null
    private var secondary: IslandContent? = null
    private var hiddenActivities = 0
    private var alertKey: String? = null
    private var mode = Mode.HIDDEN
    private var arrangement: Arrangement? = null
    private var showingBubble = false

    /** Key of the activity the user expanded with touch and hold. */
    private var expandedKey: String? = null
    private var displayedExpandedKey: String? = null

    /**
     * While a card stays open for the same content, it may grow but never shrinks. Updates
     * such as a track change can briefly lay out shorter, and the pill shouldn't bob with them.
     */
    private var expandedHeightFloor = 0f
    private var floorKey: String? = null

    /** True while the island should get out of the way (fullscreen, excluded app, ...). */
    var suppressed = false
        set(value) {
            if (field == value) return
            field = value
            refresh()
        }

    /** Room left by the status bar icons; the compact island tries to stay within it. */
    var freeSpan: FreeSpan? = null
        set(value) {
            if (field == value) return
            field = value
            if (mode == Mode.COMPACT) refresh()
        }

    var showIdlePill = false
        set(value) {
            if (field == value) return
            field = value
            refresh()
        }

    // Animated shapes, in screen coordinates.
    private val centerX = FloatValueHolder()
    private val width = FloatValueHolder()
    private val height = FloatValueHolder()
    private val pillAlpha = FloatValueHolder()
    private val bubbleLeft = FloatValueHolder()
    private val bubbleWidth = FloatValueHolder()
    private val bubbleAlpha = FloatValueHolder()
    private val topY = FloatValueHolder()
    private val holders = listOf(centerX, width, height, pillAlpha, bubbleLeft, bubbleWidth, bubbleAlpha, topY)
    private val springs = holders.map { holder ->
        SpringAnimation(holder).apply {
            spring = SpringForce()
            if (holder === pillAlpha || holder === bubbleAlpha) {
                setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA)
            }
            addUpdateListener { _, _, _ -> invalidate() }
            addEndListener { _, _, _, _ -> onSpringEnd() }
        }
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val calibrationPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val calibrationRect = RectF()
    private val fillBounds = RectF()
    private val keyLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pillPath = Path()
    private val bubblePath = Path()
    private val pillRect = RectF()
    private val bubbleRect = RectF()
    private val location = IntArray(2)

    private val autoCollapse: Runnable = Runnable { if (!renderer.isComposing) collapse() }

    private var touchingBubble = false
    /** Keep the touch window stable while a finger is down; resize it after the gesture ends. */
    private var pointerSequenceActive = false
    private var pendingWindowUpdate = false

    private val tapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        // Confirmed (not just "up") so a double tap doesn't also open the app.
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (Tweaks.b("gesture_tap")) onTap() else if (primary.isTransient()) IslandStore.dismissTransient()
            return true
        }

        /** Double tap on the compact island: quick controls and the shelf, whatever's showing. */
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (mode != Mode.COMPACT || !Tweaks.b("gesture_double_tap")) return false
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            host.onIdleLongPress()
            return true
        }

        override fun onLongPress(e: MotionEvent) = onLongPress()
    })

    private val bubbleDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val next = secondary ?: return true
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            expandedKey = null
            removeCallbacks(autoCollapse)
            if (IslandStore.promoteActivity(next.key)) {
                refresh()
            } else {
                open(next)
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val s = secondary ?: return
            if (renderer.canExpand(s)) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                expand(s.key)
            }
        }
    })

    private val idleDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onLongPress(e: MotionEvent) {
            if (!Tweaks.b("gesture_idle_controls")) return
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.onIdleLongPress()
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (!Tweaks.b("gesture_idle_controls")) return false
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            host.onIdleLongPress()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (!Tweaks.b("gesture_idle_shade")) return true
            if (velocityY > dp(300f) && velocityY > abs(velocityX)) host.onOpenShade()
            return true
        }
    })

    /** Prevent a completed swipe from triggering the tap underneath it. */
    private var swipeConsumed = false

    private val swipeDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            swipeConsumed = false
            return true
        }

        // A deliberate drag should work even when it is too slow to count as a fling.
        override fun onScroll(
            e1: MotionEvent?,
            e2: MotionEvent,
            distanceX: Float,
            distanceY: Float,
        ): Boolean {
            if (swipeConsumed) return true
            val start = e1 ?: return false
            val dx = e2.x - start.x
            val dy = e2.y - start.y
            if (abs(dy) < dp(56f) || abs(dy) <= abs(dx) * 1.25f) return false

            swipeConsumed = true
            if (dy < 0f) onSwipeUp() else onSwipeDown()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (swipeConsumed) return true
            if (abs(velocityX) > abs(velocityY) * 1.5f && abs(velocityX) > dp(400f)) {
                val handled = onSwipeSideways(towardsLeft = velocityX < 0)
                swipeConsumed = handled
                return handled
            }
            if (abs(velocityY) < abs(velocityX) * 1.5f || abs(velocityY) < dp(400f)) return false
            swipeConsumed = true
            if (velocityY < 0) onSwipeUp() else onSwipeDown()
            return true
        }
    })

    init {
        clipChildren = false
        // The padding clip is applied after dispatchDraw's screen-space translate, so it would
        // clip to the wrong region whenever the window isn't at the left edge.
        clipToPadding = false
        listOf(leadingSlot, trailingSlot, bubbleSlot, expandedSlot).forEach {
            it.alpha = 0f
            addView(it)
        }
        expandedSlot.visibility = View.INVISIBLE
        keyLinePaint.strokeWidth = dp(1f)
    }

    fun setGeometry(g: NotchGeometry) {
        // First layout, or a rotation (the camera moved to another edge): start collapsed into
        // the camera so the island grows out of it rather than flying across the screen.
        val restart = geometry?.isPortrait != g.isPortrait
        geometry = g
        if (restart) {
            springs.forEach { it.cancel() }
            centerX.value = g.anchorX
            width.value = g.cameraGap
            height.value = g.compactHeight * 0.8f
            topY.value = g.cameraY - g.compactHeight * 0.4f
            pillAlpha.value = 0f
            bubbleLeft.value = g.anchorX
            bubbleWidth.value = g.compactHeight
            bubbleAlpha.value = 0f
        }
        rebind()
        refresh()
    }

    fun setSnapshot(snapshot: IslandStore.Snapshot) {
        val keys = setOfNotNull(snapshot.primary?.key, snapshot.secondary?.key)
        val primaryChanged = snapshot.primary?.key != primary?.key
        val coveredExpandedActivity = primaryChanged &&
            snapshot.primary.isTransient() && snapshot.secondary?.key == expandedKey
        if (expandedKey != null && (expandedKey !in keys || coveredExpandedActivity)) {
            expandedKey = null
            removeCallbacks(autoCollapse)
        }
        if (primaryChanged && renderer.isComposing) renderer.cancelCompose()
        primary = snapshot.primary
        secondary = snapshot.secondary
        hiddenActivities = snapshot.hiddenActivities
        alertKey = snapshot.alertKey
        renderer.queuedPeeks = snapshot.queuedPeeks
        rebind()
        refresh()
    }

    private fun rebind() {
        val g = geometry ?: return
        val m = g.expandedMargin.toInt()
        val peekGutters = primary is IslandContent.Peek && !(primary as IslandContent.Peek).compact
        expandedSlot.setPadding(m, m + if (peekGutters) 0 else renderer.expandedTopInset(g, expandedContent()), m, m)
        // With nothing to show, keep the old views so they fade out with the shrinking pill.
        val p = primary ?: run {
            renderer.resetStatusAnimations()
            return
        }
        val compact = renderer.bindCompact(p, g)
        leadingSlot.show(compact.leading)
        // With a second activity, the first uses the minimal presentation: leading side only.
        trailingSlot.show(if (secondary != null) null else compact.trailing)
        val bubbleContent = secondary?.let { renderer.bindMinimal(it, g) }
        bubbleSlot.showBubble(bubbleContent, secondary, hiddenActivities)
    }

    /** Wraps the companion activity and adds +N when more activities are waiting behind it. */
    private fun FrameLayout.showBubble(child: View?, content: IslandContent?, hidden: Int) {
        removeAllViews()
        if (child == null || content == null) {
            contentDescription = null
            return
        }
        val originalParams = child.layoutParams
        val childWidth = originalParams?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT
        val childHeight = originalParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
        (child.parent as? ViewGroup)?.removeView(child)
        val wrapper = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        wrapper.addView(child, FrameLayout.LayoutParams(childWidth, childHeight, Gravity.CENTER))
        if (hidden > 0) {
            val badge = TextView(context).apply {
                text = "+$hidden"
                setTextColor(Color.WHITE)
                textSize = 8f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minWidth = dp(18f).toInt()
                setPadding(dp(4f).toInt(), 0, dp(4f).toInt(), 0)
                background = GradientDrawable().apply {
                    cornerRadius = dp(9f)
                    setColor(0xFF0A84FF.toInt())
                }
                elevation = dp(3f)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            wrapper.addView(
                badge,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(17f).toInt(), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(1f).toInt()
                    marginEnd = dp(1f).toInt()
                },
            )
        }
        addView(wrapper, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val name = when (content) {
            is IslandContent.Media -> content.title
            is IslandContent.Ongoing -> content.title
            is IslandContent.Device -> content.name
            is IslandContent.Peek -> content.title
            is IslandContent.Charging -> "Charging"
            is IslandContent.Status -> content.text.ifBlank { content.kind.name.lowercase() }
            else -> "Activity"
        }
        val more = if (hidden > 0) {
            ", plus " + hidden + " more active " + (if (hidden == 1) "activity" else "activities")
        } else ""
        contentDescription = "Switch to " + name + more + ". Touch and hold to expand."
    }

    private fun FrameLayout.show(child: View?) {
        if (child != null && child.parent === this && childCount == 1) return
        removeAllViews()
        if (child != null) {
            (child.parent as? ViewGroup)?.removeView(child)
            addView(child)
        }
    }

    /** The content shown expanded right now, if any. */
    private fun expandedContent(): IslandContent? {
        val p = primary
        if (p is IslandContent.Peek && !p.compact) return p
        if (p is IslandContent.Controls) return p
        val key = expandedKey ?: alertKey ?: return null
        return listOfNotNull(p, secondary).firstOrNull { it.key == key && renderer.canExpand(it) }
    }

    private fun resolveMode(): Mode {
        val g = geometry ?: return Mode.HIDDEN
        return when {
            suppressed || (!g.isPortrait && !g.hasCutout) -> Mode.HIDDEN
            primary == null -> Mode.IDLE
            expandedContent() != null -> Mode.EXPANDED
            else -> Mode.COMPACT
        }
    }

    // --- Layout ------------------------------------------------------------------------------

    private fun widthOf(view: View?): Float {
        view ?: return 0f
        val lp = view.layoutParams
        if (lp != null && lp.width > 0) return lp.width.toFloat()
        view.measure(UNSPECIFIED, UNSPECIFIED)
        // Room for one more digit, so a timer going from 9:59 to 10:00 doesn't clip.
        val slack = (view as? TextView)?.textSize?.times(0.6f) ?: 0f
        return view.measuredWidth + slack
    }

    /**
     * Apple: "Keep content as narrow as possible and ensure it's snug against the camera",
     * with similarly sized leading and trailing views, and "try not to obscure key
     * information in the status bar". So the pill is sized from its content, within the room
     * the status bar icons leave ([freeSpan]):
     * 1. balanced: both sides as wide as the wider one, when that fits;
     * 2. unbalanced: each side only as wide as its own content;
     * 3. shortened: trailing text with shortened units and slightly smaller type;
     * 4. one side: both views on the camera's left, when only that side has room;
     * 5. leading only: the trailing side is dropped and the pill rounds off at the camera.
     */
    private fun arrange(g: NotchGeometry): Arrangement {
        val h = g.compactHeight
        val innerHalf = g.cameraGap / 2 + g.cameraSpacing
        val iconGap = dp(4f)
        val leftLimit = (freeSpan?.left ?: 0f) + iconGap
        val rightLimit = (freeSpan?.right ?: g.screenWidth.toFloat()) - iconGap
        val roomLeft = g.anchorX - innerHalf - g.capPadding - leftLimit
        val roomRight = rightLimit - (g.anchorX + innerHalf + g.capPadding)

        renderer.resetTrailingFit()
        val leadingView = leadingSlot.getChildAt(0)
        val trailingView = trailingSlot.getChildAt(0)
        val leading = widthOf(leadingView)
        val trailing = widthOf(trailingView)
        val minimal = secondary != null
        // The Quick Shot countdown is a compact camera icon plus a single digit. Do not
        // artificially balance both sides to the icon width; that makes the pill look twice
        // as wide as the content actually needs.
        val preserveNaturalWidth = (primary as? IslandContent.Status)?.kind == IslandContent.Status.Kind.CAMERA

        val leadingWidth: Float
        var trailingWidth: Float
        var trailingOnLeft = false
        if (minimal || trailingView == null) {
            // Leading content only (minimal presentation, or an icon-only moment like unlock):
            // balanced if there's room, otherwise round off at the camera.
            val side = leading.takeIf { it > 0f } ?: (h * 0.5f)
            leadingWidth = side
            trailingWidth = if (!minimal && side <= roomRight) side else 0f
        } else if (!preserveNaturalWidth && max(leading, trailing) <= min(roomLeft, roomRight)) {
            leadingWidth = max(leading, trailing)
            trailingWidth = leadingWidth
        } else {
            leadingWidth = leading
            trailingWidth = when {
                trailing <= roomRight -> trailing
                else -> renderer.fitTrailing(trailingView, roomRight, ::widthOf) ?: 0f
            }
            if (trailingWidth == 0f) {
                val roomBeside = roomLeft - leading - g.cameraSpacing
                trailingWidth = when {
                    trailing <= roomBeside -> trailing
                    else -> renderer.fitTrailing(trailingView, roomBeside, ::widthOf) ?: 0f
                }
                trailingOnLeft = trailingWidth > 0f
            }
        }

        val besideWidth = if (trailingOnLeft) trailingWidth + g.cameraSpacing else 0f
        var left = g.anchorX - innerHalf - besideWidth - leadingWidth - g.capPadding
        var right = if (trailingWidth > 0f && !trailingOnLeft) {
            g.anchorX + innerHalf + trailingWidth + g.capPadding
        } else {
            // The trailing end rounds off around the camera itself.
            g.anchorX + max(h / 2, innerHalf)
        }

        val bubbleWidth = max(h, widthOf(bubbleSlot.getChildAt(0)) + 2 * g.capPadding)
        // Keep everything on screen, shifting as a unit if the camera sits near an edge.
        val margin = dp(6f)
        val shift = when {
            left < margin -> margin - left
            right > g.screenWidth - margin -> g.screenWidth - margin - right
            else -> 0f
        }
        left += shift
        right += shift
        // The bubble goes right of the island if the status bar leaves room, otherwise left,
        // where it covers notification icons rather than the clock, signal or battery.
        val bubbleRight = right + g.bubbleGap
        val bubbleLeft = if (bubbleRight + bubbleWidth <= rightLimit) bubbleRight else left - g.bubbleGap - bubbleWidth
        return Arrangement(
            left, right, leadingWidth, trailingWidth, bubbleLeft.coerceAtLeast(margin), bubbleWidth, trailingOnLeft,
        )
    }

    /** Target pill shape for [mode]: centre x, width, height, alpha. */
    /** Target shape for [mode]: centre x, width, height, alpha, top. */
    private fun target(mode: Mode, g: NotchGeometry): FloatArray {
        if (!g.isPortrait && mode != Mode.EXPANDED) return landscapeTarget(mode, g)
        val shape = when (mode) {
            Mode.HIDDEN -> floatArrayOf(g.anchorX, g.cameraGap, g.compactHeight * 0.8f, 0f)
            Mode.IDLE -> if (showIdlePill) {
                floatArrayOf(g.clampCenter(g.idleWidth), g.idleWidth, g.compactHeight, 1f)
            } else {
                floatArrayOf(g.anchorX, g.cameraGap, g.compactHeight * 0.8f, 0f)
            }

            Mode.COMPACT -> {
                val a = arrangement ?: arrange(g)
                floatArrayOf((a.left + a.right) / 2, a.right - a.left, g.compactHeight, 1f)
            }

            Mode.EXPANDED -> {
                measureExpanded(g)
                val h = maxOf(expandedSlot.measuredHeight.toFloat(), g.compactHeight * 2, expandedHeightFloor)
                floatArrayOf(g.screenWidth / 2f, expandedWidthOf(g), h, 1f)
            }
        }
        return shape + (if (mode == Mode.EXPANDED) g.expandedTop else g.top)
    }

    /**
     * Landscape (Apple's limited width): a capsule rounded around the camera on the side edge,
     * running downwards to hold the leading view under the camera.
     */
    private fun landscapeTarget(mode: Mode, g: NotchGeometry): FloatArray {
        val t = g.compactHeight
        return when (mode) {
            Mode.COMPACT -> {
                val top = g.cameraY - t / 2
                val bottom = g.cameraY + g.cameraGap / 2 + g.cameraSpacing + g.compactIconSize + g.capPadding
                floatArrayOf(g.anchorX, t, bottom - top, 1f, top)
            }

            Mode.IDLE -> if (showIdlePill) {
                floatArrayOf(g.anchorX, t, t, 1f, g.cameraY - t / 2)
            } else {
                floatArrayOf(g.anchorX, t * 0.8f, t * 0.8f, 0f, g.cameraY - t * 0.4f)
            }

            else -> floatArrayOf(g.anchorX, t * 0.8f, t * 0.8f, 0f, g.cameraY - t * 0.4f)
        }
    }

    private fun refresh() {
        val g = geometry ?: return
        val previous = mode
        mode = resolveMode()

        val expanded = expandedContent().takeIf { mode == Mode.EXPANDED }
        val expandedContentChanged = expanded?.key != displayedExpandedKey
        if (expanded != null) {
            if (expandedContentChanged) expandedSlot.animate().cancel()
            if (expanded != null) peekExpanded = expanded is IslandContent.Peek
            expandedSlot.show(renderer.bindExpanded(expanded, g))
            displayedExpandedKey = expanded.key
        } else {
            displayedExpandedKey = null
        }
        if (expanded?.key != floorKey) {
            floorKey = expanded?.key
            expandedHeightFloor = 0f
        }
        arrangement = arrange(g)
        requestLayout()

        val t = target(mode, g)
        if (mode == Mode.EXPANDED) expandedHeightFloor = t[2]

        val growing = mode.ordinal > previous.ordinal
        // A hint of bounce when growing; none when shrinking, so the pill doesn't dip below
        // its resting size.
        springs.forEach { s ->
            s.spring.stiffness = (if (growing) 380f else 450f) * (Tweaks.f("anim_speed") / 100f)
            s.spring.dampingRatio = if (growing) Tweaks.f("anim_bounce") else SpringForce.DAMPING_RATIO_NO_BOUNCY
        }
        springs[3].spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
        springs[6].spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
        springs[0].animateToFinalPosition(t[0])
        springs[1].animateToFinalPosition(t[1])
        springs[2].animateToFinalPosition(t[2])
        springs[3].animateToFinalPosition(t[3])
        springs[7].animateToFinalPosition(t[4])

        // Keep the activity underneath any expanded card as a small, animated bubble.
        // This prevents a second activity from vanishing and then unexpectedly popping back
        // into the main pill when the covering card closes.
        val a = arrangement!!
        val wasShowingBubble = showingBubble
        showingBubble = g.isPortrait && secondary != null && bubbleSlot.childCount > 0 &&
            (mode == Mode.COMPACT || mode == Mode.EXPANDED)
        val pillLeft = t[0] - t[1] / 2
        val pillRight = t[0] + t[1] / 2
        val tucked = if (a.bubbleLeft >= pillRight) pillRight - a.bubbleWidth else pillLeft
        if (showingBubble && !wasShowingBubble) {
            bubbleSlot.alpha = 0f
            bubbleSlot.scaleX = 0.78f
            bubbleSlot.scaleY = 0.78f
            bubbleLeft.value = tucked
            springs[4].cancel()
        }
        springs[4].animateToFinalPosition(if (showingBubble) a.bubbleLeft else tucked)
        springs[5].animateToFinalPosition(a.bubbleWidth)
        springs[6].animateToFinalPosition(if (showingBubble) 1f else 0f)

        fadeContent(previous, expandedContentChanged)
        if (mode != previous && mode == Mode.EXPANDED && previous != Mode.HIDDEN) {
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
        updateWindow(animating = true)
        invalidate()
    }

    private fun fadeContent(previous: Mode, expandedContentChanged: Boolean) {
        // A new state can arrive while a fade is running. Stop the previous animator before
        // starting the next one so an old end action cannot hide a newly opened card.
        listOf(leadingSlot, trailingSlot, bubbleSlot, expandedSlot).forEach { it.animate().cancel() }

        val compactAlpha = if (mode == Mode.COMPACT) 1f else 0f
        val expandedAlpha = if (mode == Mode.EXPANDED) 1f else 0f
        // Let the new shape lead the content by only a few frames, rather than a visible pause.
        listOf(leadingSlot, trailingSlot).forEach {
            it.animate().alpha(compactAlpha)
                .setStartDelay(if (compactAlpha > 0 && previous != Mode.COMPACT) 35 else 0)
                .setDuration(if (compactAlpha > 0) 190 else 110)
                .withEndAction(::releaseStaleViews)
                .start()
        }
        bubbleSlot.animate().alpha(if (showingBubble) 1f else 0f)
            .scaleX(if (showingBubble) 1f else 0.9f)
            .scaleY(if (showingBubble) 1f else 0.9f)
            .setStartDelay(0)
            .setDuration(if (showingBubble) 190 else 110)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction(::releaseStaleViews)
            .start()

        val enteringExpanded = mode == Mode.EXPANDED &&
            (previous != Mode.EXPANDED || expandedContentChanged)
        if (enteringExpanded) {
            expandedSlot.alpha = 0f
            expandedSlot.scaleX = 0.94f
            expandedSlot.scaleY = 0.94f
        }
        expandedSlot.pivotX = expandedSlot.width / 2f
        expandedSlot.pivotY = 0f
        // Invisible (not just transparent) when collapsed so its buttons can't catch taps.
        if (expandedAlpha > 0) expandedSlot.visibility = View.VISIBLE
        expandedSlot.animate().alpha(expandedAlpha).scaleX(1f).scaleY(1f)
            .setStartDelay(0)
            .setDuration(if (expandedAlpha > 0) 230 else 110)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { if (mode != Mode.EXPANDED) expandedSlot.visibility = View.INVISIBLE }
            .start()
    }

    /** Once content has gone, drop leftover views so their animations stop. */
    private fun releaseStaleViews() {
        if (primary == null) {
            leadingSlot.removeAllViews()
            trailingSlot.removeAllViews()
            expandedSlot.removeAllViews()
        }
        if (!showingBubble) bubbleSlot.removeAllViews()
    }

    private fun onSpringEnd() {
        if (springs.none { it.isRunning }) updateWindow(animating = false)
    }

    private fun currentPill(out: RectF): RectF {
        if (geometry == null) return out.apply { setEmpty() }
        val w = width.value
        out.set(centerX.value - w / 2, topY.value, centerX.value + w / 2, topY.value + height.value)
        return out
    }

    private fun currentBubble(out: RectF): RectF {
        val g = geometry ?: return out.apply { setEmpty() }
        out.set(bubbleLeft.value, g.top, bubbleLeft.value + bubbleWidth.value, g.top + g.compactHeight)
        return out
    }

    private fun updateWindow(animating: Boolean) {
        val g = geometry ?: return
        val t = target(mode, g)
        val bounds = RectF(t[0] - t[1] / 2, t[4], t[0] + t[1] / 2, t[4] + t[2])
        val a = arrangement
        if (showingBubble && a != null) bounds.union(a.bubbleLeft, g.top, a.bubbleLeft + a.bubbleWidth, g.top + g.compactHeight)
        if (animating) {
            // Cover both where things are and where they're going, plus spring overshoot.
            bounds.union(currentPill(RectF()))
            if (bubbleAlpha.value > 0.01f) bounds.union(currentBubble(RectF()))
            bounds.inset(-dp(12f), 0f)
            bounds.bottom += dp(12f)
        } else {
            bounds.inset(-dp(2f), 0f)
        }
        if (!animating && mode == Mode.HIDDEN) bounds.set(g.anchorX, g.top, g.anchorX + 1, g.top + 1)
        // The empty island stays touchable around the camera for long-press → controls.
        if (!animating && mode == Mode.IDLE) {
            val half = if (g.isPortrait) g.idleWidth / 2 else g.compactHeight / 2
            bounds.set(g.anchorX - half, g.cameraY - g.compactHeight / 2, g.anchorX + half, g.cameraY + g.compactHeight / 2)
        }
        val rect = Rect(
            floor(bounds.left).toInt().coerceAtLeast(0),
            // In portrait, reaching the top edge lets taps right at the screen edge land too.
            if (g.isPortrait) 0 else floor(bounds.top).toInt().coerceAtLeast(0),
            ceil(bounds.right).toInt().coerceAtMost(g.screenWidth),
            ceil(bounds.bottom).toInt(),
        )
        val touchable = mode != Mode.HIDDEN
        if (pointerSequenceActive) {
            pendingWindowUpdate = true
            return
        }
        pendingWindowUpdate = false
        host.onWindowBoundsChanged(rect, touchable, watchOutside = mode == Mode.EXPANDED)
    }

    private fun measureExpanded(g: NotchGeometry) {
        expandedSlot.measure(
            MeasureSpec.makeMeasureSpec(expandedWidthOf(g).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
    }

    /** True while the expanded card is a notification pop-up, which is narrower than the others. */
    private var peekExpanded = false

    /** Notification pop-ups are a small pill; media, timers and controls keep the full width. */
    private fun expandedWidthOf(g: NotchGeometry): Float =
        if (peekExpanded) min(g.expandedWidth, dp(Tweaks.f("peek_width"))) else g.expandedWidth

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        val g = geometry ?: return
        val a = arrangement ?: return
        if (!g.isPortrait) {
            // Landscape capsule: just the leading view, under the camera.
            val icon = exactly(g.compactIconSize)
            leadingSlot.measure(icon, icon)
            trailingSlot.measure(exactly(0f), exactly(0f))
            bubbleSlot.measure(exactly(0f), exactly(0f))
            measureExpanded(g)
            return
        }
        val tall = exactly(g.compactHeight)
        leadingSlot.measure(exactly(a.leadingWidth), tall)
        trailingSlot.measure(exactly(a.trailingWidth), tall)
        bubbleSlot.measure(exactly(a.bubbleWidth), tall)
        measureExpanded(g)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val g = geometry ?: return
        val a = arrangement ?: return
        val expandedLeft = ((g.screenWidth - expandedWidthOf(g)) / 2).toInt()
        val expandedTop = g.expandedTop.toInt()
        expandedSlot.layout(expandedLeft, expandedTop, expandedLeft + expandedSlot.measuredWidth, expandedTop + expandedSlot.measuredHeight)
        expandedSlot.pivotX = expandedSlot.measuredWidth / 2f
        if (!g.isPortrait) {
            val x = (g.anchorX - g.compactIconSize / 2).toInt()
            val y = (g.cameraY + g.cameraGap / 2 + g.cameraSpacing).toInt()
            leadingSlot.layout(x, y, x + leadingSlot.measuredWidth, y + leadingSlot.measuredHeight)
            trailingSlot.layout(x, y, x, y)
            bubbleSlot.layout(x, y, x, y)
            return
        }
        val islandTop = g.top.toInt()
        val leadingLeft = (a.left + g.capPadding).toInt()
        leadingSlot.layout(leadingLeft, islandTop, leadingLeft + leadingSlot.measuredWidth, islandTop + leadingSlot.measuredHeight)
        val trailingRight = if (a.trailingOnLeft) {
            (g.anchorX - g.cameraGap / 2 - g.cameraSpacing).toInt() // Snug against the camera's left.
        } else {
            (a.right - g.capPadding).toInt()
        }
        trailingSlot.layout(trailingRight - trailingSlot.measuredWidth, islandTop, trailingRight, islandTop + trailingSlot.measuredHeight)
        val bubbleX = a.bubbleLeft.toInt()
        bubbleSlot.layout(bubbleX, islandTop, bubbleX + bubbleSlot.measuredWidth, islandTop + bubbleSlot.measuredHeight)
    }

    // --- Drawing -----------------------------------------------------------------------------

    override fun dispatchDraw(canvas: Canvas) {
        val g = geometry ?: return
        getLocationOnScreen(location)
        val save = canvas.save()
        canvas.translate(-location[0].toFloat(), -location[1].toFloat())

        val pillAlphaValue = pillAlpha.value.coerceIn(0f, 1f)
        currentPill(pillRect)
        val radius = min(min(pillRect.width(), pillRect.height()) / 2, max(g.expandedCornerRadius, g.compactHeight / 2))
        pillPath.rewind()
        pillPath.addRoundRect(pillRect, radius, radius, Path.Direction.CW)
        drawShape(canvas, pillPath, pillAlphaValue, keyLineContent())

        val bubbleAlphaValue = bubbleAlpha.value.coerceIn(0f, 1f)
        currentBubble(bubbleRect)
        bubblePath.rewind()
        bubblePath.addRoundRect(bubbleRect, g.compactHeight / 2, g.compactHeight / 2, Path.Direction.CW)

        if (pillAlphaValue > 0.01f || bubbleAlphaValue > 0.01f) {
            // Draw the main card first, then the minimized activity on top. This keeps the
            // underlay visible even when the expanded notification overlaps the camera area.
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child !== bubbleSlot) drawChild(canvas, child, drawingTime)
            }
            if (bubbleAlphaValue > 0.01f) {
                drawShape(canvas, bubblePath, bubbleAlphaValue, secondary)
                drawChild(canvas, bubbleSlot, drawingTime)
            }
        }
        canvas.restoreToCount(save)
    }

    private fun drawShape(canvas: Canvas, path: Path, alpha: Float, content: IslandContent?) {
        if (alpha <= 0.01f) return
        val opacity = Tweaks.f("island_opacity").coerceIn(0f, 100f) / 100f
        when (Tweaks.i("island_fill_mode")) {
            1 -> {
                fillPaint.shader = null
                val tinted = ColorUtils.blendARGB(0xFF08090D.toInt(), renderer.accentOf(content), 0.22f)
                fillPaint.color = tinted
                fillPaint.alpha = (alpha * opacity * Color.alpha(tinted)).toInt().coerceIn(0, 255)
            }
            2 -> {
                fillPaint.shader = null
                val custom = Tweaks.i("island_color")
                fillPaint.color = custom
                fillPaint.alpha = (alpha * opacity * Color.alpha(custom)).toInt().coerceIn(0, 255)
            }
            else -> {
                if (content is IslandContent.Controls) {
                    path.computeBounds(fillBounds, true)
                    val bottom = fillBounds.bottom.coerceAtLeast(fillBounds.top + 1f)
                    fillPaint.shader = LinearGradient(
                        0f, fillBounds.top, 0f, bottom,
                        intArrayOf(0xFF252832.toInt(), 0xFF090A0E.toInt(), 0xFF171920.toInt()),
                        floatArrayOf(0f, 0.58f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    fillPaint.color = Color.WHITE
                    fillPaint.alpha = (alpha * opacity * 255f).toInt().coerceIn(0, 255)
                } else {
                    fillPaint.shader = null
                    fillPaint.color = Color.BLACK
                    fillPaint.alpha = (alpha * opacity * 255f).toInt().coerceIn(0, 255)
                }
            }
        }
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        if (content is IslandContent.CalibrationPreview) {
            // Calibration is deliberately unambiguous: red marks the pill, green marks the camera.
            keyLinePaint.shader = null
            keyLinePaint.strokeWidth = dp(2f)
            keyLinePaint.color = Color.RED
            canvas.drawPath(path, keyLinePaint)
            geometry?.let { g ->
                val halfW = g.cameraGap.coerceAtLeast(dp(18f)) / 2f
                val halfH = (g.compactHeight * 0.22f).coerceAtLeast(dp(7f))
                calibrationRect.set(
                    g.anchorX - halfW,
                    g.cameraY - halfH,
                    g.anchorX + halfW,
                    g.cameraY + halfH,
                )
                calibrationPaint.strokeWidth = dp(2f)
                calibrationPaint.color = 0xFF30D158.toInt()
                canvas.drawRoundRect(calibrationRect, halfH, halfH, calibrationPaint)
            }
            return
        }
        // One solid key line: the same configured style for media and every other card.
        val lineMode = Tweaks.i("keyline_mode")
        val showLine = when (lineMode) {
            1 -> content != null
            2 -> false
            3 -> true
            else -> isNightMode() && content != null
        }
        if (showLine) {
            keyLinePaint.strokeWidth = dp(Tweaks.f("keyline_width"))
            val strength = (alpha * Tweaks.f("keyline_opacity")).toInt().coerceIn(0, 255)
            val lineColor = if (lineMode == 3 || content == null) {
                Tweaks.i("keyline_color")
            } else {
                renderer.accentOf(content)
            }
            keyLinePaint.shader = null
            keyLinePaint.color = ColorUtils.setAlphaComponent(lineColor, strength)
            canvas.drawPath(path, keyLinePaint)
        }
    }

    private fun keyLineContent() = if (mode == Mode.EXPANDED) expandedContent() else primary

    /** Each slot is clipped to the shape it lives in. */
    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        val save = canvas.save()
        canvas.clipPath(if (child === bubbleSlot) bubblePath else pillPath)
        val result = super.drawChild(canvas, child, drawingTime)
        canvas.restoreToCount(save)
        return result
    }

    private fun isNightMode() =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    // --- Touch -------------------------------------------------------------------------------

    /** Handles a touch from the touch window. [ev] is in screen coordinates. */
    fun dispatchScreenTouch(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            // Resizing the touch window as the island expands can produce an outside event for
            // the very gesture that opened it. Only a fresh outside tap should dismiss the card.
            if (!pointerSequenceActive) onOutsideTouch()
            return true
        }
        if (mode == Mode.IDLE) {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) pointerSequenceActive = true
            val handled = idleDetector.onTouchEvent(ev)
            finishPointerSequenceIfNeeded(ev)
            return handled
        }
        // Children are laid out in screen coordinates too, so no translation is needed.
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            touchingBubble = showingBubble && currentBubble(bubbleRect).contains(ev.x, ev.y)
            if (!touchingBubble && !currentPill(pillRect).contains(ev.x, ev.y)) {
                onOutsideTouch()
                return false
            }
            pointerSequenceActive = true
            // Touching an alert keeps it open, as if the user had expanded it.
            if (expandedKey == null && alertKey != null && mode == Mode.EXPANDED) expandedKey = alertKey
            if (primary is IslandContent.Controls ||
                mode == Mode.EXPANDED && (primary is IslandContent.Peek || primary is IslandContent.Media ||
                    primary is IslandContent.Ongoing || primary is IslandContent.Device)
            ) {
                IslandStore.extendTransient()
            }
            scheduleAutoCollapse()
        }
        val handled = if (touchingBubble) {
            bubbleDetector.onTouchEvent(ev)
        } else {
            swipeDetector.onTouchEvent(ev)
            super.dispatchTouchEvent(ev)
        }
        finishPointerSequenceIfNeeded(ev)
        return handled
    }

    private fun finishPointerSequenceIfNeeded(ev: MotionEvent) {
        if (ev.actionMasked != MotionEvent.ACTION_UP && ev.actionMasked != MotionEvent.ACTION_CANCEL) return
        pointerSequenceActive = false
        touchingBubble = false
        if (pendingWindowUpdate) updateWindow(animating = springs.any { it.isRunning })
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = tapDetector.onTouchEvent(event)

    /** Apple: tapping a Live Activity opens its app at the related details. */
    private fun onTap() {
        when (mode) {
            Mode.COMPACT -> when (val p = primary) {
                is IslandContent.Device -> expand(p.key)
                is IslandContent.Charging, is IslandContent.Status,
                IslandContent.Preview, IslandContent.CalibrationPreview -> IslandStore.dismissTransient()
                null -> Unit
                else -> open(p)
            }

            Mode.EXPANDED -> expandedContent()?.let { content ->
                if (content is IslandContent.Device) collapse() else open(content)
            }
            else -> Unit
        }
    }

    /** Apple: touch and hold shows the expanded presentation. */
    private fun onLongPress() {
        if (!Tweaks.b("gesture_long_press")) return
        val p = primary ?: return
        if (mode == Mode.COMPACT && p == IslandContent.Preview && Tweaks.b("gesture_idle_controls")) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.onIdleLongPress()
            return
        }
        if (mode == Mode.COMPACT && renderer.canExpand(p)) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            expand(p.key)
        }
    }

    private fun onSwipeDown() {
        if (!Tweaks.b("gesture_swipe_down")) return
        val p = primary ?: return
        if (mode == Mode.COMPACT && p == IslandContent.Preview) {
            when {
                Tweaks.b("gesture_idle_shade") -> host.onOpenShade()
                Tweaks.b("gesture_idle_controls") -> host.onIdleLongPress()
            }
            return
        }
        if (mode == Mode.COMPACT && renderer.canExpand(p)) expand(p.key)
    }

    /** On the compact music pill: swipe left for the next track, right for the previous one. */
    private fun onSwipeSideways(towardsLeft: Boolean): Boolean {
        val media = primary as? IslandContent.Media ?: return false
        if (mode != Mode.COMPACT || !Tweaks.b("gesture_media_swipe")) return false
        val controls = media.controller.transportControls
        if (towardsLeft && media.canSkipNext) controls.skipToNext()
        else if (!towardsLeft && media.canSkipPrevious) controls.skipToPrevious()
        else return false
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        // Nudge the content in the swipe direction and let it spring back.
        val nudge = if (towardsLeft) -dp(10f) else dp(10f)
        listOf(leadingSlot, trailingSlot).forEach { slot ->
            slot.animate().translationX(nudge).setDuration(90).withEndAction {
                slot.animate().translationX(0f).setInterpolator(OvershootInterpolator(2f)).setDuration(260).start()
            }.start()
        }
        return true
    }

    private fun onSwipeUp() {
        if (!Tweaks.b("gesture_swipe_up")) return
        val p = primary
        when {
            renderer.isComposing -> renderer.cancelCompose()
            p is IslandContent.Peek -> {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                IslandStore.dismissPeek(p.notificationKey)
            }
            p is IslandContent.Controls -> IslandStore.dismissTransient()
            mode == Mode.EXPANDED -> collapse()
            mode == Mode.COMPACT && p.isTransient() -> IslandStore.dismissTransient()
        }
    }

    private fun onOutsideTouch() {
        if (renderer.isComposing) renderer.cancelCompose()
        when {
            primary is IslandContent.Controls -> IslandStore.dismissTransient()
            expandedKey != null || alertKey != null -> collapse()
        }
    }

    private fun expand(key: String) {
        expandedKey = key
        // Keep notification, device and test live-activity cards present while the user interacts.
        if (primary is IslandContent.Peek || primary is IslandContent.Device || primary is IslandContent.Ongoing) {
            IslandStore.extendTransient()
        }
        scheduleAutoCollapse()
        refresh()
    }

    private fun collapse() {
        removeCallbacks(autoCollapse)
        expandedKey = null
        if (alertKey != null) IslandStore.clearAlert() // Publishes a snapshot, which refreshes.
        refresh()
    }

    private fun open(c: IslandContent) {
        if (c.isTransient()) IslandStore.dismissTransient() else collapse()
        host.onOpen(c)
    }

    private fun scheduleAutoCollapse() {
        removeCallbacks(autoCollapse)
        if (expandedKey != null) postDelayed(autoCollapse, (Tweaks.f("autocollapse_s") * 1000f).toLong())
    }

    private fun IslandContent?.isTransient() = this is IslandContent.Peek || this is IslandContent.Charging ||
        this is IslandContent.Status || this is IslandContent.Device || this is IslandContent.Controls ||
        this == IslandContent.Preview || this == IslandContent.CalibrationPreview

    /** Back while typing a reply closes the reply box (the island has key focus then). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && renderer.isComposing) {
            if (event.action == KeyEvent.ACTION_UP) renderer.cancelCompose()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun exactly(size: Float) = MeasureSpec.makeMeasureSpec(size.toInt().coerceAtLeast(0), MeasureSpec.EXACTLY)

    private fun dp(value: Float) = value * resources.displayMetrics.density

    /** The Customize screen can turn the island's vibration feedback off. */
    override fun performHapticFeedback(feedbackConstant: Int): Boolean =
        if (Tweaks.b("haptics")) super.performHapticFeedback(feedbackConstant) else false

    override fun onDetachedFromWindow() {
        springs.forEach { it.cancel() }
        removeCallbacks(autoCollapse)
        pointerSequenceActive = false
        pendingWindowUpdate = false
        touchingBubble = false
        super.onDetachedFromWindow()
    }

    private companion object {
        const val AUTO_COLLAPSE_MS = 6_000L
        const val SENT_MS = 1_200L

        /** Width of the notification pop-up, in dp. */
        const val PEEK_WIDTH_DP = 280f
        val UNSPECIFIED = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
    }
}
