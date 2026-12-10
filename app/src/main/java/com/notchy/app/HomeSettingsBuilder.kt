package com.notchy.app

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

/**
 * Settings-app style navigation for Notchy's island controls.
 *
 * The first page is a compact category index. Each category opens its own page, where related
 * controls live in one grouped surface. Setting keys and their underlying behaviour stay in
 * Tweaks; this class only presents those settings.
 */
class HomeSettingsBuilder(
    private val activity: AppCompatActivity,
    private val advancedContainer: LinearLayout,
    private val musicContainer: LinearLayout,
    private val onSaveSettings: () -> Unit,
    private val onImportSettings: () -> Unit,
) {
    private data class Category(
        val name: String,
        val group: String,
        val descriptionRes: Int,
        val iconRes: Int,
        val fillAttr: Int,
        val iconTintAttr: Int,
    )

    private data class GroupViews(
        val heading: TextView,
        val card: MaterialCardView,
        val categories: List<String>,
    )

    private val palette = intArrayOf(
        0xFF000000.toInt(), 0xFF0B1020.toInt(), 0xFF1C1C1E.toInt(), 0xFF3A3A3C.toInt(),
        0xFFFFFFFF.toInt(), 0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(),
        0xFF34C759.toInt(), 0xFF00E5FF.toInt(), 0xFF0A84FF.toInt(), 0xFF5E5CE6.toInt(),
        0xFFBF5AF2.toInt(), 0xFFFF2D55.toInt(), 0xFF8E8E93.toInt(), 0x80000000.toInt(),
    )

    private val categories = listOf(
        Category("Appearance", "PERSONALISATION", R.string.home_appearance_desc,
            R.drawable.ic_tab_island, com.google.android.material.R.attr.colorPrimaryContainer,
            com.google.android.material.R.attr.colorOnPrimaryContainer),
        Category("Island size", "PERSONALISATION", R.string.home_shape_desc,
            R.drawable.ic_t_idle, com.google.android.material.R.attr.colorSecondaryContainer,
            com.google.android.material.R.attr.colorOnSecondaryContainer),
        Category("Notifications", "NOTIFICATIONS", R.string.home_notifications_desc,
            R.drawable.ic_t_notification, com.google.android.material.R.attr.colorTertiaryContainer,
            com.google.android.material.R.attr.colorOnTertiaryContainer),
        Category("Live updates", "NOTIFICATIONS", R.string.home_live_desc,
            R.drawable.ic_t_navigation, com.google.android.material.R.attr.colorSecondaryContainer,
            com.google.android.material.R.attr.colorOnSecondaryContainer),
        Category("Quick actions", "CONTROLS", R.string.home_controls_desc,
            R.drawable.ic_flashlight, com.google.android.material.R.attr.colorTertiaryContainer,
            com.google.android.material.R.attr.colorOnTertiaryContainer),
        Category("Camera", "CONTROLS", R.string.home_quickshot_desc,
            R.drawable.ic_camera, com.google.android.material.R.attr.colorPrimaryContainer,
            com.google.android.material.R.attr.colorOnPrimaryContainer),
        Category("Gestures", "CONTROLS", R.string.home_gestures_desc,
            R.drawable.ic_t_run, com.google.android.material.R.attr.colorSecondaryContainer,
            com.google.android.material.R.attr.colorOnSecondaryContainer),
        Category("Motion & feedback", "BEHAVIOUR", R.string.home_animation_desc,
            R.drawable.ic_vibrate, com.google.android.material.R.attr.colorTertiaryContainer,
            com.google.android.material.R.attr.colorOnTertiaryContainer),
        Category("Display timing", "BEHAVIOUR", R.string.home_timing_desc,
            R.drawable.ic_bolt, com.google.android.material.R.attr.colorPrimaryContainer,
            com.google.android.material.R.attr.colorOnPrimaryContainer),
        Category("Settings backup", "GENERAL", R.string.home_backup_desc,
            R.drawable.ic_file, com.google.android.material.R.attr.colorSurfaceVariant,
            com.google.android.material.R.attr.colorOnSurfaceVariant),
    )

    private val categoryGroups = listOf(
        "PERSONALISATION", "NOTIFICATIONS", "CONTROLS", "BEHAVIOUR", "GENERAL",
    )

    private val dependencies = mapOf(
        "peek_icon_dp" to "peek_avatar",
        "peek_corner_style" to "peek_context_source",
        "peek_lines" to "peek_text",
        "peek_code_clear_s" to "peek_copy_code",
    )

    private var activeCategory: String? = null
    private var query = ""
    private val rowViews = mutableMapOf<String, View>()
    private var settingsPreviewView: IslandSettingsPreviewView? = null
    private val rootCategoryViews = mutableMapOf<String, View>()
    private val rootGroupViews = mutableListOf<GroupViews>()
    private var noResultsView: TextView? = null

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            activeCategory = null
            renderSettingsPage()
        }
    }

    init {
        activity.onBackPressedDispatcher.addCallback(activity, backCallback)
    }

    /** Rebuilds the visible controls without changing any saved preferences. */
    fun render() {
        musicContainer.removeAllViews()
        rowViews.clear()
        settingsPreviewView = null

        // Player-specific settings remain beside the switch that enables the music player.
        // The live card preview belongs exclusively to the Settings tab.
        addSettingsRows(musicContainer, Tweaks.defs.filter { it.group == "Music & media" })
        animateIn(musicContainer)
        renderSettingsPage()
    }

    private fun renderSettingsPage() {
        advancedContainer.removeAllViews()
        settingsPreviewView = null
        rootCategoryViews.clear()
        rootGroupViews.clear()
        noResultsView = null

        val isRoot = activeCategory == null
        backCallback.isEnabled = !isRoot
        activity.findViewById<TextView>(R.id.advancedSettingsTitle).visibility =
            if (isRoot) View.VISIBLE else View.GONE
        activity.findViewById<TextView>(R.id.advancedSettingsDescription).visibility =
            if (isRoot) View.VISIBLE else View.GONE

        if (isRoot) renderOverview() else renderCategory(activeCategory.orEmpty())
        animateIn(advancedContainer)
    }

    /** Main Settings page: grouped category rows, similar to a native phone settings app. */
    private fun renderOverview() {
        advancedContainer.addView(searchField(), rowParams(10))

        categoryGroups.forEach { groupName ->
            val groupCategories = categories.filter { it.group == groupName }
            if (groupCategories.isEmpty()) return@forEach

            val heading = settingLabel(groupName, com.google.android.material.R.attr.textAppearanceLabelLarge).apply {
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
                letterSpacing = 0.06f
                setPadding(dp(8), dp(12), dp(8), dp(7))
            }
            advancedContainer.addView(heading, rowParams(2))

            val card = createGroupCard()
            val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            groupCategories.forEachIndexed { index, category ->
                val row = categoryRow(category)
                rootCategoryViews[category.name] = row
                rows.addView(row, rowParams(0))
                if (index < groupCategories.lastIndex) rows.addView(divider(dp(68)))
            }
            card.addView(rows)
            advancedContainer.addView(card, rowParams(0))
            rootGroupViews.add(GroupViews(heading, card, groupCategories.map { it.name }))
        }

        noResultsView = settingLabel(
            "No matching settings",
            com.google.android.material.R.attr.textAppearanceBodyMedium,
        ).apply {
            gravity = Gravity.CENTER
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            setPadding(dp(18), dp(28), dp(18), dp(28))
            visibility = View.GONE
        }
        advancedContainer.addView(noResultsView, rowParams(8))
        applyRootSearch()
    }

    private fun categoryRow(category: Category): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(16), dp(13), dp(16), dp(13))
            background = selectableBackground()
            setOnClickListener {
                activeCategory = category.name
                renderSettingsPage()
            }
        }

        val icon = ImageView(activity).apply {
            setImageResource(category.iconRes)
            imageTintList = android.content.res.ColorStateList.valueOf(themeColor(category.iconTintAttr, R.color.ios_label))
            background = roundedFill(themeColor(category.fillAttr, R.color.ios_fill), 14)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = null
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)))

        val textColumn = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
        }
        val title = settingLabel(category.name, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setTypeface(typeface, Typeface.BOLD)
        }
        val summary = settingLabel(
            activity.getString(category.descriptionRes),
            com.google.android.material.R.attr.textAppearanceBodySmall,
        ).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            maxLines = 2
        }
        textColumn.addView(title)
        textColumn.addView(summary, rowParams(2))
        row.addView(textColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val arrow = settingLabel("›", com.google.android.material.R.attr.textAppearanceHeadlineMedium).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            gravity = Gravity.CENTER
        }
        row.addView(arrow, LinearLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    private fun applyRootSearch() {
        val q = query.trim().lowercase()
        var visibleCount = 0
        rootCategoryViews.forEach { (name, view) ->
            val category = categories.firstOrNull { it.name == name } ?: return@forEach
            val matches = q.isEmpty() ||
                name.lowercase().contains(q) ||
                activity.getString(category.descriptionRes).lowercase().contains(q) ||
                Tweaks.defs.any { it.group == name && it.title.lowercase().contains(q) } ||
                (name == "Settings backup" && listOf("save", "import", "reset", "backup").any { it.contains(q) || q.contains(it) })
            view.visibility = if (matches) View.VISIBLE else View.GONE
            if (matches) visibleCount++
        }
        rootGroupViews.forEach { group ->
            val hasVisible = group.categories.any { rootCategoryViews[it]?.visibility == View.VISIBLE }
            group.card.visibility = if (hasVisible) View.VISIBLE else View.GONE
            group.heading.visibility = if (hasVisible) View.VISIBLE else View.GONE
        }
        noResultsView?.visibility = if (visibleCount == 0) View.VISIBLE else View.GONE
    }

    private fun searchField(): EditText {
        return EditText(activity).apply {
            hint = activity.getString(R.string.home_search_hint)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(18), dp(13), dp(18), dp(13))
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setHintTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            background = GradientDrawable().apply {
                setColor(themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, R.color.ios_fill))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), themeColor(com.google.android.material.R.attr.colorOutlineVariant, R.color.ios_secondary_label))
            }
            setText(query)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    query = s?.toString().orEmpty()
                    applyRootSearch()
                }
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
    }

    /** A category detail page contains one grouped settings surface and a visible reset action. */
    private fun renderCategory(name: String) {
        addDetailHeader(name)
        if (name == "Settings backup") {
            renderBackupSettings()
            return
        }

        val definitions = Tweaks.defs.filter { it.group == name }
        addLivePreview(advancedContainer, name)
        if (name == "Notifications") {
            renderNotificationSections(definitions)
        } else {
            val card = createGroupCard()
            val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            addSettingsRows(rows, definitions)
            card.addView(rows)
            advancedContainer.addView(card, rowParams(12))
        }

        val reset = settingLabel(
            activity.getString(R.string.home_reset_category),
            com.google.android.material.R.attr.textAppearanceLabelLarge,
        ).apply {
            gravity = Gravity.CENTER
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnPrimaryContainer, R.color.ios_blue))
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            isFocusable = true
            background = selectableBackground()
            setOnClickListener { resetCategory(name, definitions) }
        }
        advancedContainer.addView(reset, rowParams(8))
    }

    /** Notification settings are grouped by purpose, but share the same row and card components. */
    private fun renderNotificationSections(definitions: List<Tweaks.Def>) {
        val sections = listOf(
            "Visibility & content" to listOf(
                "show_notifications", "hide_content_locked", "peek_title", "peek_text", "peek_lines",
            ),
            "Card layout" to listOf(
                "peek_width", "peek_avatar", "peek_icon_dp", "peek_badge",
                "peek_context_source", "peek_context_time", "peek_corner_style", "peek_corner_text_size",
            ),
            "Interactions" to listOf(
                "peek_copy_code", "peek_code_clear_s", "peek_reply",
            ),
            "Timing" to listOf(
                "peek_s", "compact_peek_s", "queued_peek_s",
            ),
        )
        val byKey = definitions.associateBy { it.key }
        sections.forEachIndexed { index, (title, keys) ->
            val rowsForSection = keys.mapNotNull(byKey::get)
            if (rowsForSection.isEmpty()) return@forEachIndexed

            val heading = settingLabel(
                title.uppercase(),
                com.google.android.material.R.attr.textAppearanceLabelLarge,
            ).apply {
                setTextColor(themeColor(
                    com.google.android.material.R.attr.colorOnSurfaceVariant,
                    R.color.ios_secondary_label,
                ))
                letterSpacing = 0.06f
                setPadding(dp(8), dp(if (index == 0) 4 else 12), dp(8), dp(7))
            }
            advancedContainer.addView(heading, rowParams(2))

            val card = createGroupCard()
            val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            addSettingsRows(rows, rowsForSection)
            card.addView(rows)
            advancedContainer.addView(card, rowParams(0))
        }
    }

    private fun addDetailHeader(name: String) {
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(8))
        }
        val back = settingLabel("‹", com.google.android.material.R.attr.textAppearanceHeadlineLarge).apply {
            gravity = Gravity.CENTER
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            background = roundedFill(themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, R.color.ios_fill), 50)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                activeCategory = null
                renderSettingsPage()
            }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(46), dp(46)))
        val title = settingLabel(name, com.google.android.material.R.attr.textAppearanceHeadlineSmall).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(14), 0, 0, 0)
        }
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        advancedContainer.addView(header, rowParams(0))
    }

    private fun renderBackupSettings() {
        val card = createGroupCard()
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addBackupAction(rows, activity.getString(R.string.home_save_settings), onSaveSettings)
        rows.addView(divider(dp(16)))
        addBackupAction(rows, activity.getString(R.string.home_import_settings), onImportSettings)
        rows.addView(divider(dp(16)))
        addBackupAction(rows, activity.getString(R.string.home_reset_settings), ::confirmReset, destructive = true)
        card.addView(rows)
        advancedContainer.addView(card, rowParams(12))
    }

    private fun addBackupAction(
        container: LinearLayout,
        title: String,
        onClick: () -> Unit,
        destructive: Boolean = false,
    ) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = selectableBackground()
            setPadding(dp(18), dp(17), dp(18), dp(17))
            setOnClickListener { onClick() }
        }
        val label = settingLabel(title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(
                if (destructive) themeColor(com.google.android.material.R.attr.colorOnErrorContainer, R.color.ios_blue)
                else themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label),
            )
        }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(settingLabel("›", com.google.android.material.R.attr.textAppearanceHeadlineMedium).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
        })
        container.addView(row, rowParams(0))
    }

    private fun createGroupCard(): MaterialCardView {
        return MaterialCardView(activity).apply {
            radius = dp(25).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            useCompatPadding = false
            setCardBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, R.color.ios_fill))
        }
    }

    private fun addLivePreview(container: LinearLayout, category: String) {
        val card = createGroupCard()
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }
        val heading = settingLabel(
            activity.getString(R.string.home_live_preview_title),
            com.google.android.material.R.attr.textAppearanceLabelLarge,
        ).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            letterSpacing = 0.08f
            setPadding(dp(2), 0, dp(2), dp(8))
        }
        val preview = IslandSettingsPreviewView(activity, category)
        settingsPreviewView = preview
        content.addView(heading)
        content.addView(preview, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(150),
        ))
        card.addView(content)
        container.addView(card, rowParams(8))
    }

    private fun refreshLivePreviews() {
        settingsPreviewView?.refresh()
    }

    private fun animateIn(view: View) {
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = dp(7).toFloat()
        view.post {
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(190L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    private fun addSettingsRows(container: LinearLayout, definitions: List<Tweaks.Def>) {
        definitions.forEachIndexed { index, def ->
            if (index > 0) container.addView(divider(dp(16)))
            val row = when (def.kind) {
                Tweaks.Kind.SWITCH -> createSwitchRow(def)
                Tweaks.Kind.SLIDER -> createSliderRow(def)
                Tweaks.Kind.COLOR -> createColorRow(def)
                Tweaks.Kind.CHOICE -> createChoiceRow(def)
                Tweaks.Kind.TEXT -> createTextRow(def)
            }
            row.tag = def.title.lowercase()
            rowViews[def.key] = row
            container.addView(row, rowParams(0))
        }
        updateDependencies()
    }

    private fun updateDependencies() {
        dependencies.forEach { (child, parent) ->
            rowViews[child]?.let { setRowEnabled(it, Tweaks.b(parent)) }
        }
        // Corner text size remains useful while either corner label is visible.
        rowViews["peek_corner_text_size"]?.let {
            setRowEnabled(it, Tweaks.b("peek_context_source") || Tweaks.b("peek_context_time"))
        }
    }

    private fun setRowEnabled(view: View, enabled: Boolean) {
        view.alpha = if (enabled) 1f else 0.4f
        setEnabledDeep(view, enabled)
    }

    private fun setEnabledDeep(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) setEnabledDeep(view.getChildAt(index), enabled)
        }
    }

    private fun createSwitchRow(def: Tweaks.Def): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = selectableBackground()
            setPadding(dp(18), dp(12), dp(16), dp(12))
        }
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setOnLongClickListener { resetOne(def); true }
        }
        val toggle = android.view.LayoutInflater.from(activity)
            .inflate(R.layout.home_settings_switch, row, false) as MaterialSwitch
        toggle.apply {
            isChecked = Tweaks.b(def.key)
            contentDescription = def.title
            setOnCheckedChangeListener { _, checked ->
                Tweaks.put(def.key, checked)
                updateDependencies()
                refreshLivePreviews()
            }
        }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(toggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)))
        row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
        row.setOnLongClickListener { resetOne(def); true }
        return row
    }

    private fun createSliderRow(def: Tweaks.Def): View {
        val value = Tweaks.f(def.key).coerceIn(def.min, def.max)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(13), dp(18), dp(7))
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
            setOnLongClickListener { resetOne(def); true }
        }
        val valueLabel = settingLabel(format(def, value), com.google.android.material.R.attr.textAppearanceLabelLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnPrimaryContainer, R.color.ios_blue))
            gravity = Gravity.END
        }
        header.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(valueLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val slider = Slider(activity).apply {
            valueFrom = def.min
            valueTo = def.max
            stepSize = def.step
            this.value = value
            addOnChangeListener { _, next, fromUser ->
                valueLabel.text = format(def, next)
                if (fromUser) {
                    Tweaks.put(def.key, next)
                    refreshLivePreviews()
                }
            }
        }
        column.addView(header)
        column.addView(slider, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(3) })
        column.setOnLongClickListener { resetOne(def); true }
        return column
    }

    private fun createColorRow(def: Tweaks.Def): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = selectableBackground()
            setPadding(dp(18), dp(15), dp(18), dp(15))
        }
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
        }
        val swatch = View(activity).apply { background = swatchDrawable(Tweaks.i(def.key)) }
        val value = settingLabel(hex(Tweaks.i(def.key)), com.google.android.material.R.attr.textAppearanceBodySmall).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
        }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(swatch, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(9) })
        row.addView(value)
        row.setOnClickListener { pickColor(def) }
        row.setOnLongClickListener { resetOne(def); true }
        return row
    }

    private fun createChoiceRow(def: Tweaks.Def): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = selectableBackground()
            setPadding(dp(18), dp(16), dp(16), dp(16))
        }
        val selected = def.options.getOrElse(Tweaks.i(def.key)) { def.options.firstOrNull().orEmpty() }
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
        }
        val value = settingLabel(selected, com.google.android.material.R.attr.textAppearanceBodySmall).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            gravity = Gravity.END
        }
        val arrow = settingLabel("›", com.google.android.material.R.attr.textAppearanceTitleLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            setPadding(dp(9), 0, 0, 0)
        }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(arrow)
        row.setOnClickListener { chooseOption(def) }
        row.setOnLongClickListener { resetOne(def); true }
        return row
    }

    private fun createTextRow(def: Tweaks.Def): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = selectableBackground()
            setPadding(dp(18), dp(16), dp(16), dp(16))
        }
        val label = settingLabel(def.title, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, R.color.ios_label))
        }
        val value = settingLabel(Tweaks.s(def.key), com.google.android.material.R.attr.textAppearanceBodySmall).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            gravity = Gravity.END
            maxLines = 1
        }
        val arrow = settingLabel("›", com.google.android.material.R.attr.textAppearanceTitleLarge).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.ios_secondary_label))
            setPadding(dp(9), 0, 0, 0)
        }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(arrow)
        row.setOnClickListener { editTextSetting(def) }
        row.setOnLongClickListener { resetOne(def); true }
        return row
    }

    private fun chooseOption(def: Tweaks.Def) {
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

    private fun editTextSetting(def: Tweaks.Def) {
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

    private fun resetCategory(name: String, definitions: List<Tweaks.Def>) {
        definitions.filter { it.inReset }.forEach { Tweaks.reset(it.key) }
        render()
        Toast.makeText(activity, activity.getString(R.string.home_category_reset, name), Toast.LENGTH_SHORT).show()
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

    private fun settingLabel(text: String, appearanceAttr: Int): TextView {
        val label = TextView(activity).apply { this.text = text }
        val appearance = activity.obtainStyledAttributes(intArrayOf(appearanceAttr))
        val appearanceRes = appearance.getResourceId(0, 0)
        appearance.recycle()
        if (appearanceRes != 0) label.setTextAppearance(appearanceRes)
        return label
    }

    private fun divider(startInset: Int): View = View(activity).apply {
        setBackgroundColor(themeColor(com.google.android.material.R.attr.colorOutlineVariant, R.color.ios_secondary_label))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(1),
        ).apply { marginStart = startInset }
    }

    private fun roundedFill(colour: Int, cornerDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(colour)
        cornerRadius = dp(cornerDp).toFloat()
    }

    private fun swatchDrawable(colour: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(colour)
        setStroke(
            dp(1),
            themeColor(com.google.android.material.R.attr.colorOutlineVariant, R.color.ios_secondary_label),
        )
    }

    private fun selectableBackground(): android.graphics.drawable.Drawable? {
        val value = TypedValue()
        return if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)) {
            if (value.resourceId != 0) activity.getDrawable(value.resourceId) else null
        } else null
    }

    private fun themeColor(attribute: Int, fallback: Int): Int {
        val value = TypedValue()
        if (activity.theme.resolveAttribute(attribute, value, true)) {
            return if (value.resourceId != 0) activity.getColor(value.resourceId) else value.data
        }
        return activity.getColor(fallback)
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
        if (def.key == "peek_code_clear_s" && value <= 0f) return "Never"
        return number + def.unit
    }

    private fun hex(colour: Int) = "#%08X".format(colour)
}
