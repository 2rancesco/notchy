package com.notchy.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore
import com.notchy.app.service.NotchyAccessibilityService
import kotlin.math.roundToInt

/**
 * Customize everything: this screen is generated from [Tweaks.defs], so every option the island
 * understands shows up here, grouped by topic. Changes apply live. Long-press an option's name to
 * put just that option back to its original value.
 */
class CustomizeActivity : AppCompatActivity() {

    private lateinit var root: LinearLayout

    /** Where the option rows go: the rounded card of the current section. */
    private lateinit var current: LinearLayout

    private val selectedGroup: String?
        get() = intent.getStringExtra(EXTRA_GROUP)

    companion object {
        const val EXTRA_GROUP = "com.notchy.app.extra.CUSTOMIZE_GROUP"
        const val GROUP_MUSIC = "Music player"
        private const val GROUP_POSITION = "Position & size"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        title = selectedGroup ?: "Customize everything"
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pad = dp(16)
        root.setPadding(pad, pad, pad, pad)
        scroll.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        scroll.setBackgroundColor(getColor(R.color.ios_bg))
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.updatePadding(top = pad + bars.top, bottom = pad + bars.bottom)
            insets
        }
        build()
    }

    private fun rebuild() {
        root.removeAllViews()
        build()
    }

    private fun build() {
        current = root
        if (selectedGroup == null) {
            addText("Customize Notchy", 34f, bold = true)
            addText(
                "Fine-tune the island's appearance, notifications, controls, gestures and behaviour. " +
                    "Changes apply live. Long-press an option's name to reset just that option.",
                14f, topMargin = 4,
            )
            addButton("Preview a pop-up") { previewPopup() }
            addButton("Presets…") { choosePreset() }
            addButton("Copy my settings") { copySettings() }
            addButton("Paste settings") { pasteSettings() }
            addButton("Reset everything") { confirmReset() }
        } else {
            addText(selectedGroup!!, 30f, bold = true)
            addText(
                "These options are shown here because Music & media is enabled on the home screen. " +
                    "Changes apply to the player immediately.",
                14f, topMargin = 4,
            )
        }

        val visibleDefinitions = Tweaks.defs.filter { definition ->
            definition.group != GROUP_POSITION &&
                (if (selectedGroup == null) definition.group != GROUP_MUSIC else definition.group == selectedGroup)
        }
        var group = ""
        visibleDefinitions.forEach { d ->
            if (d.group != group) {
                group = d.group
                addSection(group)
            }
            when (d.kind) {
                Tweaks.Kind.SWITCH -> switchRow(d)
                Tweaks.Kind.SLIDER -> sliderRow(d)
                Tweaks.Kind.COLOR -> colorRow(d)
                Tweaks.Kind.CHOICE -> choiceRow(d)
                Tweaks.Kind.TEXT -> textRow(d)
            }
        }
    }

    // --- Rows --------------------------------------------------------------------------------

    private fun switchRow(d: Tweaks.Def) {
        val row = MaterialSwitch(this).apply {
            text = d.title
            isChecked = Tweaks.b(d.key)
            setOnCheckedChangeListener { _, checked -> Tweaks.put(d.key, checked) }
            setOnLongClickListener { resetOne(d); true }
        }
        current.addView(row, rowParams(10))
    }

    private fun sliderRow(d: Tweaks.Def) {
        val steps = ((d.max - d.min) / d.step).roundToInt()
        val valueNow = Tweaks.f(d.key)
        val title = label(d.title)
        val value = TextView(this).apply { text = format(d, valueNow) }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(value)
        }
        title.setOnLongClickListener { resetOne(d); true }
        val bar = SeekBar(this).apply {
            max = steps
            progress = ((valueNow - d.min) / d.step).roundToInt().coerceIn(0, steps)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val v = ((d.min + progress * d.step) * 1000f).roundToInt() / 1000f
                    value.text = format(d, v)
                    if (fromUser) Tweaks.put(d.key, v)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(head)
            addView(bar)
        }
        current.addView(box, rowParams(10))
    }

    private fun colorRow(d: Tweaks.Def) {
        val title = label(d.title)
        title.setOnLongClickListener { resetOne(d); true }
        val swatch = View(this)
        paintSwatch(swatch, Tweaks.i(d.key))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(swatch, LinearLayout.LayoutParams(dp(36), dp(36)))
            setOnClickListener { pickColor(d, swatch) }
        }
        swatch.setOnClickListener { pickColor(d, swatch) }
        current.addView(row, rowParams(14))
    }

    private fun choiceRow(d: Tweaks.Def) {
        val title = label(d.title)
        title.setOnLongClickListener { resetOne(d); true }
        val button = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = d.options.getOrElse(Tweaks.i(d.key)) { d.options.first() }
            isAllCaps = false
            setOnClickListener {
                MaterialAlertDialogBuilder(this@CustomizeActivity)
                    .setTitle(d.title)
                    .setSingleChoiceItems(d.options.toTypedArray(), Tweaks.i(d.key)) { dialog, which ->
                        Tweaks.put(d.key, which)
                        text = d.options[which]
                        dialog.dismiss()
                    }
                    .show()
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(button)
        }
        current.addView(box, rowParams(10))
    }

    private fun textRow(d: Tweaks.Def) {
        val title = label(d.title)
        title.setOnLongClickListener { resetOne(d); true }
        val button = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = Tweaks.s(d.key)
            isAllCaps = false
            setOnClickListener {
                val input = EditText(this@CustomizeActivity).apply { setText(Tweaks.s(d.key)); setSingleLine() }
                val frame = LinearLayout(this@CustomizeActivity).apply {
                    setPadding(dp(24), dp(8), dp(24), 0)
                    addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
                MaterialAlertDialogBuilder(this@CustomizeActivity)
                    .setTitle(d.title)
                    .setView(frame)
                    .setPositiveButton("Apply") { _, _ ->
                        val v = input.text.toString().trim()
                        Tweaks.put(d.key, v)
                        text = v.ifEmpty { Tweaks.s(d.key) }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(button)
        }
        current.addView(box, rowParams(10))
    }

    // --- Colour picker -----------------------------------------------------------------------

    private fun pickColor(d: Tweaks.Def, swatch: View) {
        val palette = intArrayOf(
            0xFF000000.toInt(), 0xFF0B1020.toInt(), 0xFF1C1C1E.toInt(), 0xFF3A3A3C.toInt(),
            0xFFFFFFFF.toInt(), 0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(),
            0xFF34C759.toInt(), 0xFF00E5FF.toInt(), 0xFF0A84FF.toInt(), 0xFF5E5CE6.toInt(),
            0xFFBF5AF2.toInt(), 0xFFFF2D55.toInt(), 0xFF8E8E93.toInt(), 0x80000000.toInt(),
        )
        val input = EditText(this).apply {
            setText(hex(Tweaks.i(d.key)))
            hint = "#RRGGBB or #AARRGGBB"
            setSingleLine()
        }
        val grid = GridLayout(this).apply { columnCount = 8 }
        palette.forEach { c ->
            val dot = View(this)
            paintSwatch(dot, c)
            dot.setOnClickListener { input.setText(hex(c)) }
            grid.addView(dot, GridLayout.LayoutParams().apply {
                width = dp(36)
                height = dp(36)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(grid)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(d.title)
            .setView(box)
            .setPositiveButton("Apply") { _, _ ->
                val parsed = runCatching { Color.parseColor(input.text.toString().trim()) }.getOrNull()
                if (parsed == null) {
                    Toast.makeText(this, "Not a valid colour. Use #RRGGBB or #AARRGGBB.", Toast.LENGTH_SHORT).show()
                } else {
                    Tweaks.put(d.key, parsed)
                    paintSwatch(swatch, parsed)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun paintSwatch(view: View, color: Int) {
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(1), 0x66888888)
        }
    }

    private fun hex(color: Int) = "#%08X".format(color)

    // --- Actions -----------------------------------------------------------------------------

    private fun previewPopup() {
        if (!NotchyAccessibilityService.isRunning) {
            Toast.makeText(this, R.string.test_needs_overlay, Toast.LENGTH_SHORT).show()
            return
        }
        IslandStore.showPeek(
            IslandContent.Peek(
                notificationKey = "notchy-preview-${SystemClock.uptimeMillis()}",
                packageName = packageName,
                icon = applicationInfo.loadIcon(packageManager),
                title = getString(R.string.test_title),
                text = getString(R.string.test_text),
                contentIntent = null,
                accentColor = Color.WHITE,
            ),
            force = true,
        )
    }

    private fun choosePreset() {
        val names = Tweaks.presets.keys.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Presets")
            .setItems(names) { _, which ->
                Tweaks.applyPreset(names[which])
                rebuild()
                Toast.makeText(this, "Applied: ${names[which]}", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun copySettings() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Notchy settings", Tweaks.exportJson()))
        Toast.makeText(this, "Settings copied", Toast.LENGTH_SHORT).show()
    }

    private fun pasteSettings() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val count = Tweaks.importJson(text)
        if (count < 0) {
            Toast.makeText(this, "The clipboard doesn't hold Notchy settings", Toast.LENGTH_SHORT).show()
        } else {
            rebuild()
            Toast.makeText(this, "Applied $count settings", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmReset() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Reset everything?")
            .setMessage("All options on this screen go back to Notchy's original values. Island size and position are kept.")
            .setPositiveButton("Reset") { _, _ ->
                Tweaks.resetAll()
                rebuild()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun resetOne(d: Tweaks.Def) {
        Tweaks.reset(d.key)
        rebuild()
        Toast.makeText(this, "${d.title}: back to original", Toast.LENGTH_SHORT).show()
    }

    // --- Helpers -----------------------------------------------------------------------------

    private fun format(d: Tweaks.Def, v: Float): String {
        val number = when {
            d.step >= 1f -> v.roundToInt().toString()
            d.step >= 0.1f -> "%.1f".format(v)
            else -> "%.2f".format(v)
        }
        return number + d.unit
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    }

    private fun addText(text: String, sp: Float, bold: Boolean = false, topMargin: Int = 0) {
        val view = TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        root.addView(view, rowParams(topMargin))
    }

    /** iOS grouped list: a small grey heading, then a rounded card that holds the section's rows. */
    private fun addSection(name: String) {
        val headingColor = getColor(R.color.ios_secondary_label)
        val cardColor = getColor(R.color.ios_card)
        val heading = TextView(this).apply {
            text = name.uppercase()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(headingColor)
            setPadding(dp(16), 0, 0, 0)
        }
        root.addView(heading, rowParams(26))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(cardColor)
            }
        }
        root.addView(card, rowParams(8))
        current = card
    }

    private fun addButton(text: String, onClick: () -> Unit) {
        val button = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            this.text = text
            isAllCaps = false
            setOnClickListener { onClick() }
        }
        root.addView(button, rowParams(8))
    }

    private fun rowParams(topMarginDp: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(topMarginDp) }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}
