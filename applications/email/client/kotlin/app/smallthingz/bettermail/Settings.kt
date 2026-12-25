package app.smallthingz.bettermail

import android.content.Context
import smallthingz.ui.icons.MaterialRoundedIcon as Glyph
import smallthingz.ui.R as MailUi
import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import android.widget.FrameLayout
import smallthingz.ui.common.DropdownContent
import smallthingz.ui.common.DropdownField
import smallthingz.ui.common.DropdownGroup
import smallthingz.ui.common.DropdownSelectionPolicy
import smallthingz.ui.common.DropdownDismissPolicy
import smallthingz.ui.common.ToggleRow
import smallthingz.ui.common.ToggleState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import smallthingz.ui.components.*

internal class MailSettings(context: Context) {
    private val store = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    val previewLines get() = store.getInt("lines", 2).coerceIn(0, 5)
    val senderAboveSubject get() = store.getBoolean("sender", false)
    val contactPicture get() = store.getBoolean("picture", true)
    val left get() = store.getInt("left", if (store.getBoolean("swipe", true)) 1 else 0).coerceIn(0, 3)
    val right get() = store.getInt("right", if (store.getBoolean("swipe", true)) 2 else 0).coerceIn(0, 3)
    val swipe get() = left != 0 || right != 0
    val fontPercent get() = store.getInt("font", 100).coerceIn(80, 160)
    val nightMode get() = store.getInt("theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
    fun set(key: String, value: Int) = store.edit().putInt(key, value).apply()
    fun set(key: String, value: Boolean) = store.edit().putBoolean(key, value).apply()
}

internal val Context.mailSettings get() = MailSettings(this)

internal fun MainActivity.settings() = settingsPage()

internal fun MainActivity.settingsPage(section: String = "settings", connectionRows: List<ConnectionRow>? = null, reveal: String? = null) {
    val prefs = mailSettings
    val appearance = NativeUiAppearance.Default
    val colors = palette
    val spacing = appearance.settingsSelectors.retentionSection
    val home = section == "settings" && connectionRows == null
    val sections = mapOf("display" to ("Display" to Glyph.Visibility), "interactions" to ("Interactions" to Glyph.SelectAll))
    val title = when {
        section in sections -> sections.getValue(section).first
        connectionRows != null -> "Connections"
        else -> "Settings"
    }
    val body = column()
    val search = if (connectionRows == null) SettingsSearch(this, body) else null
    val cleanup = mutableListOf<AutoCloseable>()
    var changed = false
    val recipe = appearance.groupSurfaces.settingsGroup
    fun group() = recipe.create(body.context).also {
        recipe.bind(it, colors)
        body.addView(it, -1, -2)
    }
    fun NativeGroupLayout.row(view: View) {
        view.filterTouchesWhenObscured = true
        val divider = pointerContent.childCount > 0
        addRow(view, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = divider })
    }
    fun NativeGroupLayout.setting() = NativeSettingsRow(body.context, colors.settingsControls).also { row(it) }
    var category = "display"
    fun NativeGroupLayout?.index(title: String, key: String): Boolean {
        if (this == null) {
            val target = category
            if (home) search?.add(title, sections.getValue(target).first) { settingsPage(target, reveal = key) }
            return false
        }
        return true
    }
    fun indexControl(view: View, title: String, key: String) {
        search?.add(title) { view.revealSetting() }
        if (reveal == key) view.revealSetting()
    }
    fun NativeGroupLayout?.toggle(title: String, key: String, initial: Boolean) {
        if (!index(title, key)) return
        val state = ToggleState(title, initial, true)
        lateinit var control: ToggleRow
        control = ToggleRow(body.context, state, controls) { value ->
            if (body.isAttachedToWindow) {
                prefs.set(key, value)
                changed = true
                control.bind(state.copy(checked = value), controls)
            }
        }
        cleanup += control
        this?.row(control.view)
        indexControl(control.view, title, key)
    }
    val dropdowns by lazy {
        DropdownGroup(controls, { window.findViewById<FrameLayout>(android.R.id.content) },
            { body.isAttachedToWindow }, DropdownSelectionPolicy.EXPLICIT, DropdownDismissPolicy.CANCEL)
            .also { cleanup += it }
    }
    fun NativeGroupLayout?.choice(title: String, key: String, initial: Int, options: List<Int>, suffix: String = "", labels: List<String>? = null) {
        if (!index(title, key)) return
        val content = DropdownContent(title, initial, options) { labels?.get(it) ?: "$it$suffix" }
        lateinit var field: DropdownField<Int>
        field = dropdowns.field(body.context, content) { selected ->
            prefs.set(key, selected)
            changed = true
            field.bind(content.copy(selected = selected))
        }
        cleanup += field
        this?.row(field.view)
        indexControl(field.view, title, key)
    }
    fun open(action: () -> Unit) {
        if (body.isAttachedToWindow && !model.busy.value) action()
    }
    if (home) {
        val theme = themeView(dropdowns)
        body.addView(theme, -1, -2)
        cleanup += theme
        search?.add(getString(MailUi.string.native_theme_title),
            NativeThemeMode.entries.joinToString(" · ") { getString(it.labelRes) }) { theme.revealSetting() }
    }
    if (connectionRows != null) {
        val group = group()
        connectionRows.forEach { item ->
            group.setting().bind(item.title, item.detail, glyph(Glyph.Devices), onClick = item.action)
        }
    } else {
        with(if (section == category) group() else null) {
            choice("Preview lines", "lines", prefs.previewLines, (0..5).toList())
            choice("Message text size", "font", prefs.fontPercent, listOf(80, 90, 100, 110, 125, 140, 160), "%")
            toggle("Sender above subject", "sender", prefs.senderAboveSubject)
            toggle("Show contact pictures", "picture", prefs.contactPicture)
        }
        category = "interactions"
        with(if (section == category) group() else null) {
            val actions = listOf("None", "Mark read or unread", "Select", "Add or remove star")
            choice("Swipe left", "left", prefs.left, actions.indices.toList(), labels = actions)
            choice("Swipe right", "right", prefs.right, actions.indices.toList(), labels = actions)
        }
    }
    if (home) {
        val general = group()
        fun destination(title: String, icon: Glyph, action: () -> Unit) {
            general.setting().bind(title, icon = glyph(icon)) { open(action) }
            search?.add(title) { open(action) }
        }
        sections.forEach { (key, entry) -> destination(entry.first, entry.second) { settingsPage(key) } }
        destination("Connections", Glyph.Devices) { connections() }
        if(android.os.Build.VERSION.SDK_INT>=37)
            destination("Local network mail access",Glyph.Devices){requestLocalMailPermission()}
        val storage = group()
        (storage.layoutParams as LinearLayout.LayoutParams).topMargin = dp(spacing.stackedGapDp)
        val usageTitle = "Storage used"
        val usage = storage.setting().apply { bind(usageTitle, icon = glyph(Glyph.Folder)) }
        search?.add(usageTitle) { usage.revealSetting() }
        val measure = lifecycleScope.launch {
            val total = withContext(Dispatchers.IO) {
                listOf(filesDir.resolve("bettermail-v1"), cacheDir.resolve("images")).sumOf { dir ->
                    dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                }
            }
            usage.bind(usageTitle, icon = glyph(Glyph.Folder), value = Formatter.formatFileSize(this@settingsPage, total))
        }
        cleanup += AutoCloseable { measure.cancel() }
        val labels = model.accounts.value
        if (labels.isNotEmpty()) {
            val accounts = group()
            (accounts.layoutParams as LinearLayout.LayoutParams).topMargin = dp(spacing.stackedGapDp)
            labels.forEachIndexed { index, label ->
                val user = label.substringBeforeLast(" · ")
                val host = label.substringAfterLast(" · ")
                accounts.setting().bind(user, host, getDrawable(MailUi.drawable.ic_group)) {
                    open {
                        if (model.accounts.value == labels) {
                            model.settingsIndex = index
                            serverSettings()
                        }
                    }
                }
            }
        }
    }
    val route = if (connectionRows == null) section else "connections"
    showPage(title, body, route, onBack = {
        if (search?.collapse() != true) {
            if (route == "settings") mailbox() else settings()
        }
    }) {
        search?.close()
        cleanup.asReversed().forEach { it.close() }
        if (changed && !isDestroyed && !isFinishing) resetAppearance()
    }
    search?.attach()
}
