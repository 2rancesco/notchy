package com.notchy.app

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

enum class TestScenario(val labelRes: Int, val captionRes: Int, val iconRes: Int) {
    MEDIA(R.string.test_scenario_media, R.string.test_caption_media, R.drawable.ic_t_music),
    NOTIFICATION(R.string.test_scenario_notification, R.string.test_caption_notification, R.drawable.ic_t_notification),
    MESSAGE(R.string.test_scenario_message, R.string.test_caption_message, R.drawable.ic_t_chat),
    CALL(R.string.test_scenario_call, R.string.test_caption_call, R.drawable.ic_call),
    IN_CALL(R.string.test_scenario_in_call, R.string.test_caption_in_call, R.drawable.ic_call),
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

/** Try-it gallery: scenarios are grouped by the kind of real event they preview. */
class HomeTestingBuilder(
    private val activity: MainActivity,
    private val container: LinearLayout,
    private val onRunScenario: (TestScenario) -> Unit,
    private val onRunAll: () -> Unit,
    private val onStop: () -> Unit,
) {
    private data class TestGroup(
        val title: Int,
        val description: Int,
        val scenarios: List<TestScenario>,
    )

    private lateinit var runAllButton: MaterialButton
    private lateinit var stopButton: MaterialButton

    private val tileColors = listOf(
        0xFF0A84FF.toInt(), 0xFF00B8A9.toInt(), 0xFF30D158.toInt(),
        0xFFBF5AF2.toInt(), 0xFFFF9F0A.toInt(), 0xFF64D2FF.toInt(),
        0xFF5E5CE6.toInt(), 0xFFFF6B00.toInt(), 0xFF00C7BE.toInt(),
    )

    private val groups = listOf(
        TestGroup(R.string.test_group_calls, R.string.test_group_calls_desc, listOf(TestScenario.CALL, TestScenario.IN_CALL)),
        TestGroup(R.string.test_group_messages, R.string.test_group_messages_desc, listOf(TestScenario.MESSAGE)),
        TestGroup(R.string.test_group_notifications, R.string.test_group_notifications_desc, listOf(TestScenario.NOTIFICATION)),
        TestGroup(R.string.test_group_media, R.string.test_group_media_desc, listOf(TestScenario.MEDIA)),
        TestGroup(R.string.test_group_live, R.string.test_group_live_desc, listOf(TestScenario.LIVE_ACTIVITY, TestScenario.CHARGING)),
        TestGroup(R.string.test_group_power, R.string.test_group_power_desc, listOf(
            TestScenario.BATTERY_FULL, TestScenario.BATTERY_LOW, TestScenario.BATTERY_CRITICAL,
        )),
        TestGroup(R.string.test_group_device, R.string.test_group_device_desc, listOf(
            TestScenario.HEADPHONES, TestScenario.RING, TestScenario.VIBRATE, TestScenario.SILENT,
        )),
        TestGroup(R.string.test_group_display, R.string.test_group_display_desc, listOf(
            TestScenario.UNLOCK, TestScenario.IDLE_PILL,
        )),
    )

    fun render() {
        container.removeAllViews()

        val controls = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        runAllButton = actionButton(controls, R.string.testing_run_all, onRunAll)
        stopButton = actionButton(controls, R.string.testing_stop, onStop).apply { isEnabled = false }
        controls.addView(runAllButton, weightedParams(0))
        controls.addView(stopButton, weightedParams(dp(8)))
        container.addView(controls, rowParams(bottom = 10))

        var tintIndex = 0
        groups.forEach { group ->
            val card = LayoutInflater.from(activity)
                .inflate(R.layout.home_settings_card, container, false) as MaterialCardView
            card.findViewById<TextView>(R.id.homeSettingsTitle).setText(group.title)
            card.findViewById<TextView>(R.id.homeSettingsDescription).apply {
                setText(group.description)
                visibility = View.VISIBLE
            }
            val rows = card.findViewById<LinearLayout>(R.id.homeSettingsRows)
            group.scenarios.chunked(COLUMNS).forEach { scenarios ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    isBaselineAligned = false
                }
                if (scenarios.size == 1) {
                    // A category with one event (for example Calls) uses the full card width.
                    row.addView(
                        tile(row, scenarios.single(), tintIndex++),
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ),
                    )
                } else {
                    scenarios.forEachIndexed { column, scenario ->
                        row.addView(tile(row, scenario, tintIndex++), tileParams(column))
                    }
                }
                rows.addView(row, rowParams(bottom = 8))
            }
            container.addView(card)
        }

        val note = TextView(activity).apply {
            setText(R.string.testing_real_device_note)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(dp(12), dp(12), dp(12), dp(8))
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
        val accent = tileColors[tintIndex % tileColors.size]
        tile.findViewById<ImageView>(R.id.tileIcon).apply {
            setImageResource(scenario.iconRes)
            imageTintList = ColorStateList.valueOf(android.graphics.Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(accent)
        }
        tile.findViewById<TextView>(R.id.tileTitle).setText(scenario.labelRes)
        tile.findViewById<TextView>(R.id.tileCaption).setText(scenario.captionRes)
        tile.setOnClickListener {
            tile.animate().cancel()
            tile.scaleX = 0.98f
            tile.scaleY = 0.98f
            tile.animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
            onRunScenario(scenario)
        }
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

    private fun weightedParams(startMargin: Int) = LinearLayout.LayoutParams(
        0,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        1f,
    ).apply { marginStart = startMargin }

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
