package com.notchy.app

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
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
 * Renders every advanced island option directly into the homepage. It deliberately inflates the
 * same Material 3 card, switch and button styles used by activity_main.xml so the generated rows
 * inherit Theme.Notchy rather than introducing a second visual system.
 */
class HomeSettingsBuilder(
    private val activity: AppCompatActivity,
    private val advancedContainer: LinearLayout,
    private val musicContainer: LinearLayout,
    private val onSaveSettings: () -> Unit,
    private val onImportSettings: () -> Unit,
) {
    private data class CardParts(
        val card: MaterialCardView,
        val rows: LinearLayout,
    )

    private val palette = intArrayOf(
        0xFF000000.toInt(), 0xFF0B1020.toInt(), 0xFF1C1C1E.toInt(), 0xFF3A3A3C.toInt(),
        0xFFFFFFFF.toInt(), 0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(),
        0xFF34C759.toInt(), 0xFF00E5FF.toInt(), 0xFF0A84FF.toInt(), 0xFF5E5CE6.toInt(),
        0xFFBF5AF2.toInt(), 0xFFFF2D55.toInt(), 0xFF8E8E93.toInt(), 0x80000000.toInt(),
    )

    /** One expandable category card, so search and reset can reach its rows. */
    private class Section(
        val name: String,
        val parts: CardParts,
        val title: TextView,
        val description: TextView,
    ) {
        fun setExpanded(expanded: Boolean) {
            parts.rows.visibility = if (expanded) View.VISIBLE else View.GONE
            title.text = name + if (expanded) "  ⌄" else "  ›"
            description.visibility = if (expanded && description.text.isNotEmpty()) View.VISIBLE else View.GONE
        }
    }

    private val sections = mutableListOf<Section>()
    private val rowViews = mutableMapOf<String, View>()
    private val expandedGroups = mutableSetOf("Appearance")
    private var backupCard: View? = null
    private var searchBox: EditText? = null
    private var query = ""

    /** Options that only matter when another switch is on; they dim while it is off. */
    private val dependencies = mapOf(
        "peek_icon_dp" to "peek_avatar",
        "peek_corner_style" to "peek_context_source",
    )

    private val categoryOrder = listOf(
        "Appearance",
        "Island size",
        "Notification layout",
        "Notification behaviour",
        "Live updates",
        "Quick actions",
        "Camera",
        "Gestures",
        "Motion & feedback",
        "Display timing",
    )

    private val categoryDescriptions = mapOf(
        "Appearance" to R.string.home_appearance_desc,
        "Island size" to R.string.home_shape_desc,
        "Notification layout" to R.string.home_popup_layout_desc,
        "Notification behaviour" to R.string.home_notifications_desc,
        "Live updates" to R.string.home_live_desc,
        "Quick actions" to R.string.home_controls_desc,
        "Camera" to R.string.home_quickshot_desc,
        "Gestures" to R.string.home_gestures_desc,
        "Motion & feedback" to R.string.home_animation_desc,
        "Display timing" to R.string.home_timing_desc,
    )

    private val settingHelp = mapOf(
        "island_fill_mode" to "Choose the island background: dark, tinted to the current activity, or your own colour.",
        "island_color" to "Used only when Background style is set to Custom colour.",
        "island_opacity" to "Lower values make the island more transparent; 100% is fully opaque.",
        "keyline_mode" to "Choose when the thin border around the island is visible.",
        "keyline_color" to "Used only when Border style is set to a custom colour.",
        "keyline_width" to "Controls how thick the border looks around the island.",
        "keyline_opacity" to "Controls how visible the border is. Lower values make it subtler.",
        "corner_radius" to "Controls how rounded the corners of expanded cards appear.",
        "expanded_margin" to "Adds space between the edge of an expanded card and its content.",
        "expanded_width" to "Sets the maximum width of expanded cards on your screen.",
        "text_scale" to "Changes the size of text shown inside the island.",
        "text_primary" to "Choose the colour used for titles and main information.",
        "text_secondary" to "Choose the colour used for smaller, secondary information.",
        "compact_height_scale" to "Changes the height of the small pill around the camera.",
        "compact_icon_scale" to "Changes the size of the icon inside the small pill.",
        "camera_spacing" to "Adds or removes space between the camera cutout and the island content.",
        "peek_width" to "Sets how wide notification previews can become.",
        "peek_lines" to "Choose how many lines of a message can be shown in a preview.",
        "peek_avatar" to "Show the sender’s photo or the app icon beside a notification.",
        "peek_icon_dp" to "Changes the size of the sender photo or app icon.",
        "peek_badge" to "Show a small count when several notifications arrive together.",
        "peek_context_source" to "Show the app name and whether the preview is a message or notification.",
        "peek_context_time" to "Show the date and time in the top-right corner of a preview.",
        "peek_corner_style" to "Choose which information appears in the left corner of the preview.",
        "peek_corner_text_size" to "Changes the size of the small information labels in the preview corners.",
        "peek_copy_code" to "Show a Copy action when a notification contains a verification code.",
        "peek_code_clear_s" to "Choose when a copied verification code is removed from the clipboard. Set 0 to keep it.",
        "peek_reply" to "Show the reply field and suggested replies when the notification supports them.",
        "peek_s" to "How long a full notification preview stays visible.",
        "compact_peek_s" to "How long a compact notification preview stays visible.",
        "queued_peek_s" to "Minimum time each preview gets when several notifications arrive together.",
        "show_downloads" to "Show download progress and the estimated time left when Android provides it.",
        "battery_full_alert" to "Show a brief alert when the battery finishes charging.",
        "low_battery_level" to "Show the first low-battery warning at this battery percentage.",
        "media_artwork" to "Show the album or track artwork in the expanded music card.",
        "media_progress" to "Show the playback progress bar and elapsed track time.",
        "media_grace" to "Keep the last track visible briefly after playback is paused.",
        "ctl_torch" to "Show the flashlight shortcut in quick actions.",
        "ctl_quickshot" to "Show the camera shortcut in quick actions.",
        "ctl_screenshot" to "Show the screenshot shortcut in quick actions.",
        "ctl_lock" to "Show the screen-lock shortcut in quick actions.",
        "controls_s" to "Close the quick-actions panel automatically after this time.",
        "qs_delay" to "Wait this long before taking a photo. Set 0 for no countdown.",
        "qs_sound" to "Play the camera shutter sound when a photo is taken.",
        "qs_front" to "Use the front-facing camera instead of the rear camera.",
        "qs_quality" to "Higher values create larger JPEG files with less compression.",
        "qs_warmup" to "Give the camera more time to focus and adjust exposure before the photo.",
        "qs_max_mp" to "Limit the maximum photo resolution to help control file size.",
        "qs_folder" to "Choose the folder name used when saving Quick Shot photos.",
        "anim_speed" to "Higher values make the island expand and collapse faster.",
        "anim_bounce" to "Controls how springy the island feels when it expands.",
        "animate_ringer" to "Animate the icon when Ring mode is activated.",
        "animate_vibrate" to "Animate the icon when Vibrate mode is activated.",
        "animate_silent" to "Animate the icon when Silent mode is activated.",
        "animate_unlock" to "Play the lock animation when the phone is unlocked.",
        "status_anim_speed" to "Changes the speed of ringer and unlock animations.",
        "haptics" to "Use a small vibration when you interact with the island.",
        "autocollapse_s" to "How long an expanded card stays open before it closes.",
        "alert_s" to "How long an incoming live-activity alert stays expanded.",
        "device_s" to "How long a connected-headphones alert stays visible.",
        "charging_s" to "How long the charging alert stays visible.",
        "status_s" to "How long Ring, Vibrate and Silent changes stay visible.",
        "unlock_s" to "How long the unlock animation lasts.",
        "battery_alert_s" to "How long a low-battery warning stays visible.",
        "gesture_tap" to "Open the app that sent the current island event when you tap it.",
        "gesture_long_press" to "Expand the current island card when you touch and hold it.",
        "gesture_double_tap" to "Open quick actions when you double tap the island.",
        "gesture_swipe_up" to "Dismiss a preview or collapse an expanded card with an upward swipe.",
        "gesture_swipe_down" to "Expand the island with a downward swipe.",
        "gesture_media_swipe" to "Move to the previous or next track with a sideways swipe.",
        "gesture_idle_controls" to "Open quick actions by holding or double-tapping an empty island.",
        "gesture_idle_shade" to "Open Android notifications by swiping down on an empty island."
    )

    fun render() {
        advancedContainer.removeAllViews()
        musicContainer.removeAllViews()
        sections.clear()
        rowViews.clear()
        advancedContainer.addView(
            searchField(),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) },
        )

        // Media-specific options stay immediately beneath the switch that enables the player.
        addSettingsRows(musicContainer, Tweaks.defs.filter { it.group == "Music & media" })

        // Existing homepage controls own position, app visibility and the master feature switches.
        val settingsByGroup = Tweaks.defs
            .filter { it.group != "Position & size" && it.group != "Music & media" }
            .groupBy { it.group }

        // Any group missing from the list above still shows up at the end instead of vanishing.
        (categoryOrder + settingsByGroup.keys.filter { it !in categoryOrder }).forEach { group ->
            val definitions = settingsByGroup[group] ?: return@forEach
            addSectionCard(group, categoryDescriptions[group], definitions)
        }

        // Backup actions come last so the setting categories remain the main focus.
        addSettingsBackupCard()
        updateDependencies()
        if (query.isNotEmpty()) applySearch()
    }

    private fun searchField(): EditText {
        searchBox?.let { return it }
        val box = EditText(activity).apply {
            hint = activity.getString(R.string.home_search_hint)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setHintTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            background = GradientDrawable().apply {
                setColor(themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, R.color.ios_fill))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), themeColor(com.google.android.material.R.attr.colorOutlineVariant, R.color.ios_secondary_label))
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString().orEmpty().trim().lowercase()
                    applySearch()
                }
            })
        }
        searchBox = box
        return box
    }

    /** Filters rows by title; matching categories open, everything else hides. */
    private fun applySearch() {
        backupCard?.visibility = if (query.isEmpty()) View.VISIBLE else View.GONE
        sections.forEach { section ->
            val rows = section.parts.rows
            if (query.isEmpty()) {
                for (i in 0 until rows.childCount) rows.getChildAt(i).visibility = View.VISIBLE
                section.parts.card.visibility = View.VISIBLE
                section.setExpanded(section.name in expandedGroups)
                return@forEach
            }
            val nameHit = section.name.lowercase().contains(query)
            var any = nameHit
            for (i in 0 until rows.childCount) {
                val row = rows.getChildAt(i)
                val hit = nameHit || (row.tag as? String)?.contains(query) == true
                row.visibility = if (hit) View.VISIBLE else View.GONE
                if (hit && !nameHit) any = true
            }
            section.parts.card.visibility = if (any) View.VISIBLE else View.GONE
            section.setExpanded(any)
        }
    }

    private fun updateDependencies() {
        dependencies.forEach { (child, parent) ->
            rowViews[child]?.let { setRowEnabled(it, Tweaks.b(parent)) }
        }
    }

    private fun setRowEnabled(view: View, enabled: Boolean) {
        view.alpha = if (enabled) 1f else 0.4f
        setEnabledDeep(view, enabled)
    }

    private fun setEnabledDeep(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) for (i in 0 until view.childCount) setEnabledDeep(view.getChildAt(i), enabled)
    }

    private fun resetCategory(name: String, definitions: List<Tweaks.Def>) {
        definitions.filter { it.inReset }.forEach { Tweaks.reset(it.key) }
        render()
        Toast.makeText(activity, activity.getString(R.string.home_category_reset, name), Toast.LENGTH_SHORT).show()
    }

    private fun addSectionCard(name: String, descriptionRes: Int?, definitions: List<Tweaks.Def>) {
        val parts = createCard(name, descriptionRes)
        addSettingsRows(parts.rows, definitions)
        parts.rows.addView(
            actionButton(parts.rows, R.string.home_reset_category) { resetCategory(name, definitions) },
            rowParams(8),
        )
        // Familiar Android Settings behaviour: each category is a compact row that expands
        // only when requested, and stays open while its own settings are being changed.
        val title = parts.card.findViewById<TextView>(R.id.homeSettingsTitle)
        val description = parts.card.findViewById<TextView>(R.id.homeSettingsDescription)
        val section = Section(name, parts, title, description)
        title.isClickable = true
        title.isFocusable = true
        title.setPadding(0, dp(4), 0, dp(4))
        title.setOnClickListener {
            val expanded = parts.rows.visibility != View.VISIBLE
            if (expanded) expandedGroups.add(name) else expandedGroups.remove(name)
            section.setExpanded(expanded)
        }
        section.setExpanded(name in expandedGroups)
        sections.add(section)
        advancedContainer.addView(parts.card)
    }

    private fun addSettingsBackupCard() {
        val parts = createCard(
            activity.getString(R.string.home_backup_title),
            R.string.home_backup_desc,
        )

        val saveImportRow = horizontalRow().apply {
            addView(
                actionButton(this, R.string.home_save_settings, onSaveSettings),
                weightedButtonParams(),
            )
            addView(
                actionButton(this, R.string.home_import_settings, onImportSettings),
                weightedButtonParams(dp(8)),
            )
        }
        parts.rows.addView(saveImportRow, rowParams(8))
        parts.rows.addView(
            actionButton(parts.rows, R.string.home_reset_settings) { confirmReset() },
            rowParams(8),
        )

        backupCard = parts.card
        advancedContainer.addView(parts.card)
    }

    private fun createCard(title: String, descriptionRes: Int?): CardParts {
        val card = LayoutInflater.from(activity)
            .inflate(R.layout.home_settings_card, advancedContainer, false) as MaterialCardView
        card.findViewById<TextView>(R.id.homeSettingsTitle).text = title

        val description = card.findViewById<TextView>(R.id.homeSettingsDescription)
        if (descriptionRes == null) {
            description.visibility = View.GONE
        } else {
            description.setText(descriptionRes)
            description.visibility = View.VISIBLE
        }

        return CardParts(card, card.findViewById(R.id.homeSettingsRows))
    }

    private fun addSettingsRows(container: LinearLayout, definitions: List<Tweaks.Def>) {
        definitions.forEach { def ->
            val before = container.childCount
            when (def.kind) {
                Tweaks.Kind.SWITCH -> addSwitch(container, def)
                Tweaks.Kind.SLIDER -> addSlider(container, def)
                Tweaks.Kind.COLOR -> addColor(container, def)
                Tweaks.Kind.CHOICE -> addChoice(container, def)
                Tweaks.Kind.TEXT -> addTextSetting(container, def)
            }
            if (container.childCount > before) {
                val row = container.getChildAt(container.childCount - 1)
                row.tag = (def.title + " " + settingHelp[def.key].orEmpty()).lowercase()
                rowViews[def.key] = row
            }
        }
    }

    private fun addSwitch(container: LinearLayout, def: Tweaks.Def) {
        val row = horizontalRow().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(10), dp(4), dp(10))
        }
        val copy = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val title = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
        }
        val helper = settingLabel(settingHelp[def.key].orEmpty(), com.google.android.material.R.attr.textAppearanceBodySmall).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
        }
        copy.addView(title)
        copy.addView(helper, rowParams(2))
        val toggle = MaterialSwitch(activity).apply {
            isChecked = Tweaks.b(def.key)
            contentDescription = def.title
            setOnCheckedChangeListener { _, checked ->
                Tweaks.put(def.key, checked)
                updateDependencies()
            }
        }
        row.addView(copy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(toggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
        row.setOnLongClickListener { resetOne(def); true }
        container.addView(row, rowParams(2))
    }

    private fun addSlider(container: LinearLayout, def: Tweaks.Def) {
        val initial = Tweaks.f(def.key).coerceIn(def.min, def.max)
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setOnLongClickListener { resetOne(def); true }
        }
        val value = settingLabel(format(def, initial), com.google.android.material.R.attr.textAppearanceLabelMedium).apply {
            gravity = Gravity.END
            setTextColor(themeColor(com.google.android.material.R.attr.colorPrimaryContainer, R.color.ios_blue))
        }
        val header = horizontalRow().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val helper = settingLabel(settingHelp[def.key].orEmpty(), com.google.android.material.R.attr.textAppearanceBodySmall).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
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
        val group = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(helper, rowParams(2))
            addView(slider, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(2) })
        }
        container.addView(group, rowParams(12))
    }

    private fun addColor(container: LinearLayout, def: Tweaks.Def) {
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setOnLongClickListener { resetOne(def); true }
        }
        val swatch = View(activity).apply { background = swatchDrawable(Tweaks.i(def.key)) }
        val choose = actionButton(container, hex(Tweaks.i(def.key))) { pickColor(def) }
        val controls = horizontalRow().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(swatch, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
            addView(choose, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val group = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(controls)
            addView(settingLabel(settingHelp[def.key].orEmpty(), com.google.android.material.R.attr.textAppearanceBodySmall).apply {
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            }, rowParams(2))
        }
        container.addView(group, rowParams(12))
    }

    private fun addChoice(container: LinearLayout, def: Tweaks.Def) {
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setOnLongClickListener { resetOne(def); true }
        }
        val helper = settingLabel(settingHelp[def.key].orEmpty(), com.google.android.material.R.attr.textAppearanceBodySmall).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
        }
        val selected = def.options.getOrElse(Tweaks.i(def.key)) { def.options.firstOrNull().orEmpty() }
        val choose = actionButton(container, selected) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(def.title)
                .setSingleChoiceItems(def.options.toTypedArray(), Tweaks.i(def.key)) { dialog, index ->
                    Tweaks.put(def.key, index)
                    dialog.dismiss()
                    render()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        val group = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(helper, rowParams(2))
            addView(choose, rowParams(5))
        }
        container.addView(group, rowParams(12))
    }

    private fun addTextSetting(container: LinearLayout, def: Tweaks.Def) {
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setOnLongClickListener { resetOne(def); true }
        }
        val helper = settingLabel(settingHelp[def.key].orEmpty(), com.google.android.material.R.attr.textAppearanceBodySmall).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
        }
        val edit = actionButton(container, Tweaks.s(def.key)) {
            val input = EditText(activity).apply {
                setText(Tweaks.s(def.key))
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(def.title)
                .setView(input)
                .setPositiveButton(R.string.done) { _, _ ->
                    Tweaks.put(def.key, input.text.toString().trim())
                    render()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        val group = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(helper, rowParams(2))
            addView(edit, rowParams(5))
        }
        container.addView(group, rowParams(12))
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
                contentDescription = hex(colour)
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
            .setPositiveButton(R.string.done) { _, _ ->
                val colour = runCatching { Color.parseColor(input.text.toString().trim()) }.getOrNull()
                if (colour == null) {
                    Toast.makeText(activity, R.string.home_invalid_colour, Toast.LENGTH_SHORT).show()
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
        Toast.makeText(
            activity,
            activity.getString(R.string.home_setting_reset, def.title),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun confirmReset() {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.home_reset_confirm_title)
            .setMessage(R.string.home_reset_confirm_message)
            .setPositiveButton(R.string.home_reset_settings) { _, _ ->
                Tweaks.resetAll()
                render()
                Toast.makeText(activity, R.string.home_settings_reset, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun actionButton(
        parent: ViewGroup,
        text: String,
        onClick: () -> Unit,
    ): MaterialButton {
        val button = LayoutInflater.from(activity)
            .inflate(R.layout.home_settings_action, parent, false) as MaterialButton
        button.text = text
        button.setOnClickListener { onClick() }
        return button
    }

    private fun actionButton(
        parent: ViewGroup,
        textRes: Int,
        onClick: () -> Unit,
    ): MaterialButton = actionButton(parent, activity.getString(textRes), onClick)

    private fun settingLabel(text: String, appearanceAttr: Int): TextView {
        val label = TextView(activity).apply { this.text = text }
        val appearance = activity.obtainStyledAttributes(intArrayOf(appearanceAttr))
        val appearanceRes = appearance.getResourceId(0, 0)
        appearance.recycle()
        if (appearanceRes != 0) label.setTextAppearance(appearanceRes)
        return label
    }

    private fun swatchDrawable(colour: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(colour)
        setStroke(
            dp(1),
            themeColor(com.google.android.material.R.attr.colorOutlineVariant, R.color.ios_secondary_label),
        )
    }

    private fun themeColor(attribute: Int, fallback: Int): Int {
        val value = TypedValue()
        if (activity.theme.resolveAttribute(attribute, value, true)) {
            return if (value.resourceId != 0) activity.getColor(value.resourceId) else value.data
        }
        return activity.getColor(fallback)
    }

    private fun horizontalRow() = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
    }

    private fun weightedButtonParams(startMargin: Int = 0) = LinearLayout.LayoutParams(
        0,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        1f,
    ).apply {
        this.marginStart = startMargin
    }

    private fun rowParams(topMargin: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply {
        this.topMargin = dp(topMargin)
    }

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
}