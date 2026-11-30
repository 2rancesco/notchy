package com.notchy.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

enum class TestScenario(val labelRes: Int) {
    MEDIA(R.string.test_scenario_media),
    NOTIFICATION(R.string.test_scenario_notification),
    MESSAGE(R.string.test_scenario_message),
    CHARGING(R.string.test_scenario_charging),
    LIVE_ACTIVITY(R.string.test_scenario_live),
    RING(R.string.test_scenario_ring),
    VIBRATE(R.string.test_scenario_vibrate),
    SILENT(R.string.test_scenario_silent),
    UNLOCK(R.string.test_scenario_unlock),
    BATTERY_FULL(R.string.test_scenario_battery_full),
    BATTERY_LOW(R.string.test_scenario_battery_low),
    BATTERY_CRITICAL(R.string.test_scenario_battery_critical),
    HEADPHONES(R.string.test_scenario_headphones),
    IDLE_PILL(R.string.test_scenario_idle),
}

/** The test card previews island events without waiting for real notifications or system changes. */
class HomeTestingBuilder(
    private val activity: MainActivity,
    private val container: LinearLayout,
    private val onRunScenario: (TestScenario) -> Unit,
    private val onRunAll: () -> Unit,
    private val onStop: () -> Unit,
) {
    private var selectedScenario = TestScenario.MESSAGE
    private lateinit var chooseButton: MaterialButton
    private lateinit var runAllButton: MaterialButton
    private lateinit var stopButton: MaterialButton

    fun render() {
        container.removeAllViews()
        val card = LayoutInflater.from(activity)
            .inflate(R.layout.home_settings_card, container, false)
        card.findViewById<TextView>(R.id.homeSettingsTitle).setText(R.string.testing_title)
        card.findViewById<TextView>(R.id.homeSettingsDescription).setText(R.string.testing_description)

        val rows = card.findViewById<LinearLayout>(R.id.homeSettingsRows)
        chooseButton = actionButton(rows, selectedScenario.labelRes) { chooseScenario() }
        rows.addView(chooseButton, rowParams(10))

        val actionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val runButton = actionButton(rows, R.string.testing_run) { onRunScenario(selectedScenario) }
        runAllButton = actionButton(rows, R.string.testing_run_all, onRunAll)
        actionRow.addView(runButton, weightedButtonParams())
        actionRow.addView(runAllButton, weightedButtonParams(dp(8)))
        rows.addView(actionRow, rowParams(8))

        stopButton = actionButton(rows, R.string.testing_stop, onStop).apply {
            isEnabled = false
        }
        rows.addView(stopButton, rowParams(8))

        val note = TextView(activity).apply {
            setText(R.string.testing_real_device_note)
            setTextAppearance(com.google.android.material.R.attr.textAppearanceBodySmall)
            val typed = activity.obtainStyledAttributes(intArrayOf(com.google.android.material.R.attr.colorOnSurfaceVariant))
            val colour = typed.getColor(0, 0xFF888888.toInt())
            typed.recycle()
            setTextColor(colour)
            setPadding(0, dp(10), 0, 0)
        }
        rows.addView(note, rowParams(4))
        container.addView(card)
    }

    fun setDemoRunning(running: Boolean) {
        if (!::runAllButton.isInitialized || !::stopButton.isInitialized) return
        runAllButton.isEnabled = !running
        stopButton.isEnabled = running
    }

    private fun chooseScenario() {
        val scenarios = TestScenario.values()
        val labels = scenarios.map { activity.getString(it.labelRes) }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.testing_choose)
            .setSingleChoiceItems(labels, scenarios.indexOf(selectedScenario)) { dialog, which ->
                selectedScenario = scenarios[which]
                chooseButton.text = activity.getString(selectedScenario.labelRes)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun actionButton(parent: ViewGroup, textRes: Int, onClick: () -> Unit): MaterialButton {
        val button = LayoutInflater.from(activity)
            .inflate(R.layout.home_settings_action, parent, false) as MaterialButton
        button.setText(textRes)
        button.setOnClickListener { onClick() }
        return button
    }

    private fun rowParams(topMargin: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { this.topMargin = dp(topMargin) }

    private fun weightedButtonParams(startMargin: Int = 0) = LinearLayout.LayoutParams(
        0,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        1f,
    ).apply { marginStart = startMargin }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
