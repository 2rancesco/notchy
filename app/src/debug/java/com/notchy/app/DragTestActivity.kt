package com.notchy.app

import android.app.Activity
import android.content.ClipData
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Debug-only drag-and-drop playground for the shelf:
 * long-press "Drag me" and drop it on the island; drag shelf items into the text field.
 *   adb shell am start -n com.notchy.app/.DragTestActivity
 */
class DragTestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val source = TextView(this).apply {
            text = "Drag me to the island"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(10, 132, 255))
            setPadding(pad, pad, pad, pad)
            setOnLongClickListener {
                startDragAndDrop(
                    ClipData.newPlainText("note", "Pick up milk on the way home"),
                    View.DragShadowBuilder(this),
                    null,
                    View.DRAG_FLAG_GLOBAL,
                )
            }
        }
        val target = EditText(this).apply {
            hint = "Drop shelf items here"
            textSize = 18f
            minLines = 3
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad * 6, pad, pad)
                addView(source)
                addView(target, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad * 2 })
            },
        )
    }
}
