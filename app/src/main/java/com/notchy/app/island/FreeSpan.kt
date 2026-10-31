package com.notchy.app.island

/**
 * Horizontal room the compact island may use without covering status bar icons, in screen
 * pixels: everything left of [left] and right of [right] is taken.
 */
data class FreeSpan(val left: Float, val right: Float)
