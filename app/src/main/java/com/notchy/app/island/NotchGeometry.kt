package com.notchy.app.island

import com.notchy.app.Tweaks
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.DisplayCutout
import android.view.Surface
import com.notchy.app.Prefs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Where the island lives, in screen pixels. Derived from the display cutout (the camera hole)
 * plus the user's calibration offsets.
 */
data class NotchGeometry(
    val screenWidth: Int,
    val screenHeight: Int,
    val density: Float,
    /** Horizontal centre of the camera / compact island. */
    val anchorX: Float,
    /** Top edge of the island. */
    val top: Float,
    /** Height of the compact island. */
    val compactHeight: Float,
    /** Width of the region in the middle of the compact island that the camera occupies. */
    val cameraGap: Float,
    val isPortrait: Boolean,
    val hasCutout: Boolean,
    val statusBarHeight: Int,
    /** Vertical centre of the camera. In landscape the camera sits on a side edge. */
    val cameraY: Float,
) {
    fun dp(value: Float) = value * density

    /** Size of icons and art in the compact and minimal presentations. */
    val compactIconSize get() = compactHeight * 0.64f * (Tweaks.f("compact_icon_scale") / 100f).coerceIn(0.6f, 1.4f)

    /**
     * Space between compact content and the pill's rounded end. Equal to the gap above and
     * below the icon, so round icons sit concentric with the end cap.
     */
    val capPadding get() = (compactHeight - compactIconSize) / 2

    /** Apple: content sits snug against the camera, with no padding beyond a hairline. */
    val cameraSpacing get() = dp(Tweaks.f("camera_spacing").coerceIn(0f, 16f))

    /** Gap between the island and a detached minimal bubble. */
    val bubbleGap get() = dp(6f)

    val idleWidth get() = cameraGap + compactHeight * 0.9f

    val expandedWidth get() = if (isPortrait) min(screenWidth - dp(16f), dp(Tweaks.f("expanded_width"))) else min(screenWidth * 0.5f, dp(Tweaks.f("expanded_width")))

    /** Top of the expanded island: around the camera in portrait, a banner in landscape. */
    val expandedTop get() = if (isPortrait) top else dp(8f)
    val expandedCornerRadius get() = dp(Tweaks.f("corner_radius"))

    /** Margin inside the expanded island; inner corners use radius − margin to stay concentric. */
    val expandedMargin get() = dp(Tweaks.f("expanded_margin"))

    /** Keeps an island of [width] centred on the camera but inside the screen. */
    fun clampCenter(width: Float): Float {
        val margin = dp(6f)
        val lo = width / 2 + margin
        val hi = screenWidth - width / 2 - margin
        return if (lo > hi) screenWidth / 2f else anchorX.coerceIn(lo, hi)
    }

    companion object {
        private const val TAG = "NotchGeometry"

        /**
         * Bounds of the cutout at the top edge. The cutout path traces the actual camera hole,
         * while some OEMs report bounding rects that don't match it (the Nothing CMF Phone 1
         * reports only the left half of its hole), so prefer the path when there is one.
         */
        private fun topCutoutBounds(cutout: DisplayCutout): Rect? {
            val rect = cutout.boundingRectTop.takeIf { !it.isEmpty }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val path = cutout.cutoutPath
                if (path != null && !path.isEmpty) {
                    val bounds = RectF()
                    path.computeBounds(bounds, true)
                    // Only trust the path near the top edge, i.e. the front camera.
                    if (!bounds.isEmpty && (rect == null || bounds.top < rect.bottom + bounds.height())) {
                        return Rect(
                            bounds.left.toInt(), bounds.top.toInt(),
                            ceil(bounds.right).toInt(), ceil(bounds.bottom).toInt(),
                        )
                    }
                }
            }
            return rect
        }

        /** In landscape the camera is on a side edge; the cutout path still traces it. */
        private fun anyCutoutBounds(cutout: DisplayCutout): RectF? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val path = cutout.cutoutPath
                if (path != null && !path.isEmpty) {
                    val bounds = RectF()
                    path.computeBounds(bounds, true)
                    if (!bounds.isEmpty) return bounds
                }
            }
            return cutout.boundingRects.firstOrNull { !it.isEmpty }?.let(::RectF)
        }

        /**
         * Landscape: Apple's limited-width presentation. The island becomes a small capsule
         * rounded around the camera on the side edge, with the leading view below it.
         */
        private fun landscape(prefs: Prefs, display: Display, size: Point, density: Float, statusBarHeight: Int): NotchGeometry {
            val bounds = display.cutout?.let(::anyCutoutBounds)
            val diameter = (bounds?.let { min(it.width(), it.height()) } ?: (22 * density)).coerceIn(14 * density, 40 * density)
            val scale = prefs.sizeScale.coerceIn(0.4f, 2.5f)
            val thickness = (diameter + 10 * density) * scale * (Tweaks.f("compact_height_scale") / 100f).coerceIn(0.75f, 1.5f)
            val cameraY = bounds?.centerY() ?: (size.y / 2f)
            return NotchGeometry(
                screenWidth = size.x,
                screenHeight = size.y,
                density = density,
                anchorX = bounds?.centerX() ?: 0f,
                top = cameraY - thickness / 2,
                compactHeight = thickness,
                cameraGap = diameter * scale,
                isPortrait = false,
                hasCutout = bounds != null,
                statusBarHeight = statusBarHeight,
                cameraY = cameraY,
            )
        }

        @SuppressLint("DiscouragedApi")
        fun compute(context: Context, prefs: Prefs): NotchGeometry {
            val density = context.resources.displayMetrics.density
            val display = context.getSystemService(DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY)

            val size = Point()
            @Suppress("DEPRECATION")
            display.getRealSize(size)
            val rotation = display.rotation
            val isPortrait = rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_180

            val statusBarHeight = context.resources
                .getIdentifier("status_bar_height", "dimen", "android")
                .takeIf { it != 0 }
                ?.let { context.resources.getDimensionPixelSize(it) }
                ?: (24 * density).toInt()

            if (!isPortrait) return landscape(prefs, display, size, density, statusBarHeight)

            val cutout: Rect? = display.cutout?.let(::topCutoutBounds)

            var cameraDiameter: Float
            var cameraCenterY: Float
            val anchorX: Float
            val cameraGap: Float
            if (cutout != null) {
                // Punch holes report a rect from the top edge down to the bottom of the hole,
                // so the camera is the bottom-most circle of the rect's width. Wide notches
                // (waterdrop, iPhone-style) are capped to their height.
                cameraDiameter = min(cutout.width(), cutout.height()).toFloat()
                cameraCenterY = cutout.bottom - cameraDiameter / 2f
                anchorX = cutout.exactCenterX()
                cameraGap = max(cutout.width().toFloat(), cameraDiameter)
            } else {
                cameraDiameter = 22 * density
                cameraCenterY = statusBarHeight / 2f
                anchorX = size.x / 2f
                cameraGap = cameraDiameter
            }

            // Some OEMs report a much larger rect than the visible hole; keep the island
            // within the status bar so it doesn't look bloated.
            cameraDiameter = cameraDiameter.coerceIn(14 * density, max(14 * density, statusBarHeight * 0.85f))
            cameraCenterY = cameraCenterY.coerceAtMost(statusBarHeight.toFloat())

            val scale = prefs.sizeScale.coerceIn(0.4f, 2.5f)
            var compactHeight = (cameraDiameter + 10 * density) * scale *
                (Tweaks.f("compact_height_scale") / 100f).coerceIn(0.75f, 1.5f)
            // Cameras close to the top edge: shrink the pill so it stays centred on the lens
            // instead of being pushed down.
            val minTop = 1.5f * density
            if (cameraCenterY - compactHeight / 2f < minTop) {
                compactHeight = max(2 * (cameraCenterY - minTop), cameraDiameter + 4 * density)
            }
            val top = (cameraCenterY - compactHeight / 2f + prefs.offsetYDp * density).coerceAtLeast(0f)

            Log.d(TAG, "cutout=$cutout camera=(${anchorX}, $cameraCenterY) d=$cameraDiameter statusBar=$statusBarHeight")

            return NotchGeometry(
                screenWidth = size.x,
                screenHeight = size.y,
                density = density,
                anchorX = anchorX + prefs.offsetXDp * density,
                top = top,
                compactHeight = compactHeight,
                cameraGap = cameraGap * scale,
                isPortrait = isPortrait,
                hasCutout = cutout != null,
                statusBarHeight = statusBarHeight,
                cameraY = cameraCenterY + prefs.offsetYDp * density,
            )
        }
    }
}
