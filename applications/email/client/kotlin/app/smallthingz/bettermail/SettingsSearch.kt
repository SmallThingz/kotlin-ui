package app.smallthingz.bettermail

import android.content.Context
import android.graphics.Rect
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.children
import androidx.core.view.isVisible
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.email.NativeSearchView

internal fun View.revealSetting() {
    post {
        if (isShown) {
            requestFocus()
            requestRectangleOnScreen(Rect(0, 0, width, height))
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                alpha = 0.55f
                animate().alpha(1f).setDuration(360).start()
            }
        }
    }
}

internal class SettingsSearch(private val ui: MainActivity, private val body: LinearLayout) :
    NativeSearchView.OnQueryTextListener, MenuItem.OnActionExpandListener, AutoCloseable {
    private data class Result(val title: String, val detail: String?, val open: () -> Unit)
    private val entries = mutableListOf<Result>()
    private val history = SettingsSearchHistory(ui)
    private val editor = NativeSearchView(ui).apply { queryHint = "Search settings" }
    private val recipe = NativeUiAppearance.Default.groupSurfaces.settingsGroup
    private val group = recipe.create(ui).also { recipe.bind(it, ui.palette) }
    private val empty = NativeText(ui, ui.palette.pageControls).apply {
        text = "No settings found"
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val rows = mutableListOf<NativeSettingsRow>()
    private var item: MenuItem? = null
    private var active = false

    fun add(title: String, detail: String? = null, action: () -> Unit) {
        entries += Result(title, detail, action)
    }

    fun attach() {
        group.isVisible = false
        empty.isVisible = false
        body.addView(group, -1, -2)
        body.addView(empty, -1, -2)
        editor.setOnQueryTextListener(this)
        item = ui.toolbar.menu.add("Search settings").apply {
            setIcon(R.drawable.ic_search)
            setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW)
            actionView = editor
            setOnActionExpandListener(this@SettingsSearch)
        }
    }

    fun collapse() = active && item?.collapseActionView() == true

    override fun onMenuItemActionExpand(item: MenuItem): Boolean {
        active = true
        body.children.forEach { it.isVisible = false }
        refresh()
        return true
    }

    override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
        active = false
        body.children.forEach { it.isVisible = it !== group && it !== empty }
        return true
    }

    override fun onQueryTextChange(query: String): Boolean {
        if (active) refresh()
        return true
    }

    override fun onQueryTextSubmit(query: String): Boolean {
        editor.clearFocus()
        return true
    }

    private fun matches(query: String): List<Result> {
        val words = query.split(Regex("""\s+"""))
        return entries.filter { entry ->
            val text = entry.title + " " + entry.detail.orEmpty()
            words.all { text.contains(it, ignoreCase = true) }
        }
    }

    private fun refresh() {
        val query = editor.query.toString().trim()
        val results = if (query.isEmpty()) {
            val recent = history.read().filter { matches(it).isNotEmpty() }
            recent.map { term -> Result(term, null) { editor.setQuery(term, false) } } +
                if (recent.isEmpty()) emptyList() else listOf(Result("Clear search history", null) {
                    history.clear()
                    refresh()
                })
        } else matches(query)
        while (rows.size > results.size) group.removeRow(rows.removeAt(rows.lastIndex))
        results.forEachIndexed { index, result ->
            val row = rows.getOrNull(index) ?: NativeSettingsRow(ui, ui.palette.settingsControls).also {
                rows.add(it)
                group.addRow(it, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = index > 0 })
            }
            row.bind(result.title, result.detail, onClick = {
                if (active && body.isAttachedToWindow && !ui.model.busy.value) {
                    if (query.isEmpty()) result.open()
                    else if (collapse()) {
                        history.remember(query)
                        result.open()
                    }
                }
            })
        }
        group.isVisible = results.isNotEmpty()
        empty.isVisible = query.isNotEmpty() && results.isEmpty()
    }

    override fun close() {
        active = false
        editor.setOnQueryTextListener(null)
        item?.setOnActionExpandListener(null)
        item = null
    }
}

private class SettingsSearchHistory(context: Context) {
    private val preferences = context.getSharedPreferences("preferenceSearch", Context.MODE_PRIVATE)

    fun read(): List<String> = (0 until preferences.getInt("history_size", 0).coerceIn(0, 5))
        .mapNotNull { preferences.getString("history_$it", null)?.takeIf(String::isNotEmpty) }

    fun remember(query: String) {
        if (query.isEmpty()) return
        val previous = read()
        if (query in previous) return
        save((listOf(query) + previous).take(5))
    }

    fun clear() = save(emptyList())

    private fun save(values: List<String>) {
        preferences.edit().apply {
            putInt("history_size", values.size)
            for (index in 0 until 5) {
                if (index < values.size) putString("history_$index", values[index]) else remove("history_$index")
            }
        }.apply()
    }
}
