package com.notchy.app

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors

enum class TestScenario(val labelRes: Int, val captionRes: Int, val iconRes: Int) {
    MEDIA(R.string.test_scenario_media, R.string.test_caption_media, R.drawable.ic_t_music),
    NOTIFICATION(R.string.test_scenario_notification, R.string.test_caption_notification, R.drawable.ic_t_notification),
    MESSAGE(R.string.test_scenario_message, R.string.test_caption_message, R.drawable.ic_t_chat),
    CALL(R.string.test_scenario_call, R.string.test_caption_call, R.drawable.ic_call),
    CHARGING(R.string.test_scenario_charging, R.string.test_caption_charging, R.drawable.ic_bolt),
    LIVE_ACTIVITY(R.string.test_scenario_live, R.string.test_caption_live, R.drawable.ic_t_navigation),
    RING(R.string.test_scenario_ring, R.string.test_caption_ring, R.drawable.ic_t_ring),
    VIBRATE(R.string.test_scenario_vibrate, R.string.test_caption_vibrate, R.drawable.ic_vibrate),
    SILENT(R.string.test_scenario_silent, R.string.test_caption_silent, R.drawable.ic_bell_off),
    UNLOCK(R.string.test_scenario_unlock, R.string.test_caption_unlock, R.drawable.ic_lock_open),
    BATTERY_FULL(R.string.test_scenario_battery_full, R.string.test_caption_battery_full, R.drawable.ic_t_battery_full),
    BATTERY_LOW(R.string.test_scenario_battery_low, R.string.test_caption_battery_low, R.drawable.ic_battery_alert),
    BATTERY_CRITICAL(R.string.test_scenario_battery_critical, R.string.test_caption_battery_critical, R.drawable.ic_t_battery_critical),
    HEADPHONES(R.string.test_scenario_headphones, R.string.test_caption_headphones, R.drawable.ic_headphones),
    IDLE_PILL(R.string.test_scenario_idle, R.string.test_caption_idle, R.drawable.ic_t_idle),
}

/**
 * The "Try it" tab: one tile per island event. Tapping a tile shows that event in the real
 * island, without waiting for real notifications or system changes.
 */
class HomeTestingBuilder(
    private val activity: MainActivity,
    private val container: LinearLayout,
    private val onRunScenario: (TestScenario) -> Unit,
    private val onRunAll: () -> Unit,
    private val onStop: () -> Unit,
) {
    private lateinit var runAllButton: MaterialButton
    private lateinit var stopButton: MaterialButton

    fun render() {
        container.removeAllViews()

        val controls = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        runAllButton = actionButton(controls, R.string.testing_run_all, onRunAll)
        stopButton = actionButton(controls, R.string.testing_stop, onStop).apply { isEnabled = false }
        controls.addView(runAllButton, weightedParams(0, 0))
        controls.addView(stopButton, weightedParams(dp(8), 0))
        container.addView(controls, rowParams(bottom = 8))

        TestScenario.values().toList().chunked(COLUMNS).forEachIndexed { rowIndex, scenarios ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
            }
            scenarios.forEachIndexed { column, scenario ->
                val tint = rowIndex * COLUMNS + column
                row.addView(tile(row, scenario, tint), tileParams(column))
            }
            // An odd last row keeps its tile at half width.
            repeat(COLUMNS - scenarios.size) {
                row.addView(View(activity), tileParams(COLUMNS - 1))
            }
            container.addView(row, rowParams(bottom = 8))
        }

        val note = TextView(activity).apply {
            setText(R.string.testing_real_device_note)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(dp(12), dp(8), dp(12), 0)
        }
        container.addView(note)
    }

    fun setDemoRunning(running: Boolean) {
        if (!::runAllButton.isInitialized || !::stopButton.isInitialized) return
        runAllButton.isEnabled = !running
        stopButton.isEnabled = running
    }

    private fun tile(parent: ViewGroup, scenario: TestScenario, tintIndex: Int): View {
        val tile = LayoutInflater.from(activity).inflate(R.layout.home_test_tile, parent, false)
        val (fill, onFill) = when (tintIndex % 3) {
            0 -> com.google.android.material.R.attr.colorPrimaryContainer to com.google.android.material.R.attr.colorOnPrimaryContainer
            1 -> com.google.android.material.R.attr.colorSecondaryContainer to com.google.android.material.R.attr.colorOnSecondaryContainer
            else -> com.google.android.material.R.attr.colorTertiaryContainer to com.google.android.material.R.attr.colorOnTertiaryContainer
        }
        tile.findViewById<ImageView>(R.id.tileIcon).apply {
            setImageResource(scenario.iconRes)
            imageTintList = ColorStateList.valueOf(themeColor(onFill))
            backgroundTintList = ColorStateList.valueOf(themeColor(fill))
        }
        tile.findViewById<TextView>(R.id.tileTitle).setText(scenario.labelRes)
        tile.findViewById<TextView>(R.id.tileCaption).setText(scenario.captionRes)
        tile.setOnClickListener { onRunScenario(scenario) }
        return tile
    }

    private fun actionButton(parent: ViewGroup, textRes: Int, onClick: () -> Unit): MaterialButton {
        val button = LayoutInflater.from(activity)
            .inflate(R.layout.home_settings_action, parent, false) as MaterialButton
        button.setText(textRes)
        button.setOnClickListener { onClick() }
        return button
    }

    private fun themeColor(attr: Int) = MaterialColors.getColor(activity, attr, 0xFF888888.toInt())

    private fun rowParams(bottom: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { bottomMargin = dp(bottom) }

    private fun weightedParams(startMargin: Int, endMargin: Int) = LinearLayout.LayoutParams(
        0,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        1f,
    ).apply {
        marginStart = startMargin
        marginEnd = endMargin
    }

    private fun tileParams(column: Int) = LinearLayout.LayoutParams(
        0,
        ViewGroup.LayoutParams.MATCH_PARENT,
        1f,
    ).apply {
        if (column > 0) marginStart = dp(8)
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    private companion object {
        const val COLUMNS = 2
    }
}
