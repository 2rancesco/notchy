package com.notchy.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

/**
 * Renders every advanced island option directly into the homepage. The home screen's existing
 * Show and Position controls remain authoritative; only settings without an existing home row
 * are generated here.
 */
class HomeSettingsBuilder(
    private val activity: AppCompatActivity,
    private val advancedContainer: LinearLayout,
    private val musicContainer: LinearLayout,
) {
    private val palette = intArrayOf(
        0xFF000000.toInt(), 0xFF0B1020.toInt(), 0xFF1C1C1E.toInt(), 0xFF3A3A3C.toInt(),
        0xFFFFFFFF.toInt(), 0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(),
        0xFF34C759.toInt(), 0xFF00E5FF.toInt(), 0xFF0A84FF.toInt(), 0xFF5E5CE6.toInt(),
        0xFFBF5AF2.toInt(), 0xFFFF2D55.toInt(), 0xFF8E8E93.toInt(), 0x80000000.toInt(),
    )

    fun render() {
        advancedContainer.removeAllViews()
        musicContainer.removeAllViews()
        addToolsCard()

        // These already have their own homepage controls or live directly below the media switch.
        Tweaks.defs
            .filter { it.group != "Position & size" && it.group != "Music player" }
            .groupBy { it.group }
            .forEach { (name, definitions) -> addSectionCard(advancedContainer, name, definitions) }

        addSettingsRows(musicContainer, Tweaks.defs.filter { it.group == "Music player" })
    }

    private fun addToolsCard() {
        val card = card()
        val body = cardBody()
        body.addView(heading(activity.getString(R.string.home_tools_title)))
        body.addView(subtitle(activity.getString(R.string.home_tools_desc)), rowParams(3))

        val firstRow = horizontalRow().apply {
            addView(actionButton(R.string.home_presets) { choosePreset() }, weightedButtonParams())
            addView(actionButton(R.string.home_copy_settings) { copySettings() }, weightedButtonParams(dp(8)))
        }
        body.addView(firstRow, rowParams(10))

        val secondRow = horizontalRow().apply {
            addView(actionButton(R.string.home_paste_settings) { pasteSettings() }, weightedButtonParams())
            addView(actionButton(R.string.home_reset_settings) { confirmReset() }, weightedButtonParams(dp(8)))
        }
        body.addView(secondRow, rowParams(6))

        card.addView(body)
        advancedContainer.addView(card, rowParams(14))
    }

    private fun addSectionCard(container: LinearLayout, name: String, definitions: List<Tweaks.Def>) {
        val card = card()
        val body = cardBody()
        body.addView(heading(name))
        addSettingsRows(body, definitions)
        card.addView(body)
        container.addView(card, rowParams(14))
    }

    private fun addSettingsRows(container: LinearLayout, definitions: List<Tweaks.Def>) {
        definitions.forEach { def ->
            when (def.kind) {
                Tweaks.Kind.SWITCH -> addSwitch(container, def)
                Tweaks.Kind.SLIDER -> addSlider(container, def)
                Tweaks.Kind.COLOR -> addColor(container, def)
                Tweaks.Kind.CHOICE -> addChoice(container, def)
                Tweaks.Kind.TEXT -> addTextSetting(container, def)
            }
        }
    }

    private fun addSwitch(container: LinearLayout, def: Tweaks.Def) {
        val row = MaterialSwitch(activity).apply {
            text = def.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            minHeight = dp(52)
            isChecked = Tweaks.b(def.key)
            setOnCheckedChangeListener { _, checked -> Tweaks.put(def.key, checked) }
            setOnLongClickListener { resetOne(def); true }
        }
        container.addView(row, rowParams(8))
    }

    private fun addSlider(container: LinearLayout, def: Tweaks.Def) {
        val initial = Tweaks.f(def.key).coerceIn(def.min, def.max)
        val label = settingLabel(def.title)
        val value = TextView(activity).apply {
            text = format(def, initial)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(SECONDARY_TEXT)
            gravity = Gravity.END
        }
        label.setOnLongClickListener { resetOne(def); true }
        val header = horizontalRow().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(value)
        }
        val slider = Slider(activity).apply {
            valueFrom = def.min
            valueTo = def.max
            stepSize = def.step
            this.value = initial
            addOnChangeListener { _, next, fromUser ->
                value.text = format(def, next)
                if (fromUser) Tweaks.put(def.key, next)
            }
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
        }
        container.addView(box, rowParams(10))
    }

    private fun addColor(container: LinearLayout, def: Tweaks.Def) {
        val label = settingLabel(def.title)
        label.setOnLongClickListener { resetOne(def); true }
        val swatch = View(activity).apply { background = swatchDrawable(Tweaks.i(def.key)) }
        val button = actionButtonText(hex(Tweaks.i(def.key))) { pickColor(def) }
        val row = horizontalRow().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(swatch, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
            addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)))
        }
        container.addView(row, rowParams(12))
    }

    private fun addChoice(container: LinearLayout, def: Tweaks.Def) {
        val label = settingLabel(def.title)
        label.setOnLongClickListener { resetOne(def); true }
        val button = actionButtonText(def.options.getOrElse(Tweaks.i(def.key)) { def.options.first() }) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(def.title)
                .setSingleChoiceItems(def.options.toTypedArray(), Tweaks.i(def.key)) { dialog, selected ->
                    Tweaks.put(def.key, selected)
                    dialog.dismiss()
                    render()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(button, rowParams(4))
        }
        container.addView(box, rowParams(12))
    }

    private fun addTextSetting(container: LinearLayout, def: Tweaks.Def) {
        val label = settingLabel(def.title)
        label.setOnLongClickListener { resetOne(def); true }
        val button = actionButtonText(Tweaks.s(def.key)) {
            val input = EditText(activity).apply {
                setText(Tweaks.s(def.key))
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(def.title)
                .setView(input)
                .setPositiveButton("Apply") { _, _ ->
                    Tweaks.put(def.key, input.text.toString().trim())
                    render()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(button, rowParams(4))
        }
        container.addView(box, rowParams(12))
    }

    private fun pickColor(def: Tweaks.Def) {
        val input = EditText(activity).apply {
            setText(hex(Tweaks.i(def.key)))
            hint = "#RRGGBB or #AARRGGBB"
            setSingleLine()
        }
        val grid = GridLayout(activity).apply { columnCount = 8 }
        palette.forEach { colour ->
            val dot = View(activity).apply {
                background = swatchDrawable(colour)
                setOnClickListener { input.setText(hex(colour)) }
            }
            grid.addView(dot, GridLayout.LayoutParams().apply {
                width = dp(34)
                height = dp(34)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(grid)
            addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) })
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(def.title)
            .setView(content)
            .setPositiveButton("Apply") { _, _ ->
                val colour = runCatching { Color.parseColor(input.text.toString().trim()) }.getOrNull()
                if (colour == null) {
                    Toast.makeText(activity, "Enter a valid colour such as #4285F4.", Toast.LENGTH_SHORT).show()
                } else {
                    Tweaks.put(def.key, colour)
                    render()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun resetOne(def: Tweaks.Def) {
        Tweaks.reset(def.key)
        render()
        Toast.makeText(activity, "${def.title}: reset", Toast.LENGTH_SHORT).show()
    }

    private fun choosePreset() {
        val names = Tweaks.presets.keys.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.home_presets)
            .setItems(names) { _, selected ->
                Tweaks.applyPreset(names[selected])
                render()
                Toast.makeText(activity, "Applied: ${names[selected]}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun copySettings() {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Notchy settings", Tweaks.exportJson()))
        Toast.makeText(activity, R.string.home_settings_copied, Toast.LENGTH_SHORT).show()
    }

    private fun pasteSettings() {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val content = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?.coerceToText(activity)?.toString().orEmpty()
        val applied = Tweaks.importJson(content)
        if (applied < 0) {
            Toast.makeText(activity, R.string.home_settings_invalid, Toast.LENGTH_SHORT).show()
        } else {
            render()
            Toast.makeText(activity, activity.getString(R.string.home_settings_applied, applied), Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmReset() {
        MaterialAlertDialogBuilder(activity)
            .setTitle("Reset settings?")
            .setMessage("All appearance and behaviour settings will return to their defaults. Position and size calibration will be kept.")
            .setPositiveButton("Reset") { _, _ ->
                Tweaks.resetAll()
                render()
                Toast.makeText(activity, R.string.home_settings_reset, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun actionButton(resId: Int, onClick: () -> Unit) =
        actionButtonText(activity.getString(resId), onClick)

    private fun actionButtonText(label: String, onClick: () -> Unit) =
        MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label
            isAllCaps = false
            maxLines = 1
            setOnClickListener { onClick() }
        }

    private fun card() = MaterialCardView(activity).apply {
        radius = dp(16).toFloat()
        cardElevation = 0f
        setCardBackgroundColor(activity.getColor(R.color.ios_card))
        strokeWidth = 0
    }

    private fun cardBody() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(14))
    }

    private fun heading(text: String) = TextView(activity).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTextColor(Color.BLACK)
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun subtitle(text: String) = TextView(activity).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(SECONDARY_TEXT)
    }

    private fun settingLabel(text: String) = TextView(activity).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(Color.BLACK)
    }

    private fun swatchDrawable(colour: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(colour)
        setStroke(dp(1), 0x66888888)
    }

    private fun horizontalRow() = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }

    private fun weightedButtonParams(startMargin: Int = 0) = LinearLayout.LayoutParams(
        0, dp(44), 1f,
    ).apply { this.marginStart = startMargin }

    private fun rowParams(topMargin: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { this.topMargin = dp(topMargin) }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()

    private fun format(def: Tweaks.Def, value: Float): String {
        val number = when {
            def.step >= 1f -> value.roundToInt().toString()
            def.step >= 0.1f -> "%.1f".format(value)
            else -> "%.2f".format(value)
        }
        return number + def.unit
    }

    private fun hex(colour: Int) = "#%08X".format(colour)

    companion object {
        private const val SECONDARY_TEXT = 0xFF8E8E93.toInt()
    }
}
