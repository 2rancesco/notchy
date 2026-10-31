package com.notchy.app.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.notchy.app.island.FreeSpan
import com.notchy.app.island.NotchGeometry

/**
 * Finds where the status bar's icons are, so the island can avoid covering them (Apple: "try
 * not to obscure key information in the status bar").
 *
 * Only system UI windows are inspected, and only node *bounds* are read, never text or
 * descriptions. The search only descends into the status bar strip, so notification contents
 * in the shade are never visited.
 */
object StatusBarScanner {

    /** The status bar's own containers (clock + notification icons, system icons) are compact
     * groups; anything wider than this is layout scaffolding to look inside. */
    private const val MAX_OBSTACLE_FRACTION = 0.6f

    fun freeSpan(windows: List<AccessibilityWindowInfo>, g: NotchGeometry): FreeSpan {
        val stripBottom = g.statusBarHeight + (g.density * 4).toInt()
        val cameraLeft = g.anchorX - g.cameraGap / 2
        val cameraRight = g.anchorX + g.cameraGap / 2
        var left = 0f
        var right = g.screenWidth.toFloat()
        val bounds = Rect()

        fun visit(node: AccessibilityNodeInfo) {
            if (!node.isVisibleToUser) return
            node.getBoundsInScreen(bounds)
            // Outside the status bar strip: nothing of interest here or below.
            if (bounds.isEmpty || bounds.top >= g.statusBarHeight) return
            val withinStrip = bounds.bottom <= stripBottom
            if (withinStrip && bounds.width() < g.screenWidth * MAX_OBSTACLE_FRACTION) {
                // A group of status bar items. Ones straddling the camera can't be avoided.
                when {
                    bounds.right <= cameraLeft -> left = maxOf(left, bounds.right.toFloat())
                    bounds.left >= cameraRight -> right = minOf(right, bounds.left.toFloat())
                }
                return
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }

        val windowBounds = Rect()
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
            window.getBoundsInScreen(windowBounds)
            if (windowBounds.top > 0) continue
            window.root?.let(::visit)
        }
        return FreeSpan(left, right)
    }
}
