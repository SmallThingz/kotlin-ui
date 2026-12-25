package app.smallthingz.bettermail

import android.text.format.Formatter
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeSettingsRow
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.email.EmailStorageChart
import smallthingz.ui.email.ManagedMailStorage
import smallthingz.ui.icons.MaterialRoundedIcon as Glyph
import java.util.Date

/** Explicit storage route; each row is a single app-owned receipt, never a raw pathname. */
internal fun MainActivity.storageSettings() {
    val storage = ManagedMailStorage(filesDir, cacheDir)
    val body = column()
    val recipe = NativeUiAppearance.Default.groupSurfaces.settingsGroup
    val colors = palette
    val categoryColors = listOf(colors.primary, colors.tertiary, colors.secondary, colors.outline, colors.onSurface, colors.onSurfaceVariant)
    val spacing = NativeUiAppearance.Default.settingsSelectors.retentionSection
    var current: ManagedMailStorage.Snapshot? = null
    var category: ManagedMailStorage.Category? = null
    var page = 0
    var working = true
    var closed = false
    var job: Job? = null
    var confirmation: MailSheet? = null
    val pageSize = 40
    fun size(bytes: Long) = Formatter.formatFileSize(this, bytes)
    fun NativeGroupLayout.row(title: String, detail: String? = null, value: String? = null, action: (() -> Unit)? = null, color: Int? = null) {
        val cell = NativeSettingsRow(body.context, colors.settingsControls).apply {
            filterTouchesWhenObscured = true
            bind(title, detail, icon = color?.let { glyph(Glyph.Folder, it) }, value = value, onClick = action)
        }
        addRow(cell, NativeGroupLayout.LayoutParams(-1, -2).apply { dividerTop = pointerContent.childCount > 0 })
    }
    fun group() = recipe.create(body.context).also {
        recipe.bind(it, colors)
        body.addView(it, LinearLayout.LayoutParams(-1, -2).apply {
            if (body.childCount > 1) topMargin = dp(spacing.stackedGapDp)
        })
    }
    lateinit var render: () -> Unit
    fun refresh() {
        if (closed) return
        working = true
        render()
        job = lifecycleScope.launch {
            val measured = withContext(MailEngine.worker) { storage.scan() }
            // A restored route may receive its result before initial window attachment.
            // Only the route cleanup retires ownership; attachment is an admission gate.
            if (closed) return@launch
            current = measured
            working = false
            render()
        }
    }
    fun confirm(item: ManagedMailStorage.Item, snapshot: ManagedMailStorage.Snapshot) {
        if (closed || working || !body.isAttachedToWindow || current !== snapshot || !item.removable) return
        confirmation?.dismiss()
        val note = when (item.category) {
            ManagedMailStorage.Category.MESSAGES -> "Only the downloaded offline copy is removed. The original message on your mail server is not deleted. Reconnecting may download it again."
            ManagedMailStorage.Category.IMAGES -> "Only the cached image is removed. It may be loaded again if you allow remote images."
            ManagedMailStorage.Category.ATTACHMENTS -> "Only this temporary local copy is removed. Saved files and original message attachments are unchanged. An external viewer may need to reopen the attachment."
            else -> return
        }
        confirmation = MailSheet(this).setTitle("Remove cached item?")
            .setMessage("${item.label}\n${size(item.bytes)}\n\n$note")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ ->
                if (!closed && body.isAttachedToWindow && !working && current === snapshot) {
                    working = true
                    render()
                    job = lifecycleScope.launch {
                        val (result, measured) = withContext(MailEngine.worker) {
                            storage.delete(snapshot, item.id) to storage.scan()
                        }
                        if (closed) return@launch
                        current = measured
                        working = false
                        render()
                        notice(when (result) {
                            ManagedMailStorage.DeleteResult.DELETED -> "Cached item removed"
                            ManagedMailStorage.DeleteResult.CHANGED -> "Item changed or was already removed. Storage refreshed; choose it again."
                            ManagedMailStorage.DeleteResult.PROTECTED -> "This item is protected and was not removed"
                            ManagedMailStorage.DeleteResult.FAILED -> "Could not remove cached item"
                        })
                    }
                }
            }.setOnDismissListener { sheet -> if (confirmation === sheet) confirmation = null }.show()
    }
    render = {
        body.removeAllViews()
        val snapshot = current
        val overview = group()
        overview.row("Storage used", if (working) "Measuring local storage…" else if (snapshot?.partial == true)
            "Partial inventory • at least ${size(snapshot.bytes)}" else "Logical file sizes in managed storage",
            if (!working && snapshot != null && !snapshot.partial) size(snapshot.bytes) else null)
        if (snapshot != null) {
            val chart = EmailStorageChart(body.context).apply {
                bind(ManagedMailStorage.Category.entries.map { snapshot.totals.getValue(it) }, colors, categoryColors)
            }
            body.addView(chart, LinearLayout.LayoutParams(-1, dp(144)))
            val categories = group()
            for (entry in ManagedMailStorage.Category.entries) {
                val count = snapshot.items.count { it.category == entry }
                categories.row(entry.label, "$count item(s)", size(snapshot.totals.getValue(entry)),
                    if (!working) ({ category = entry; page = 0; render() }) else null, color = categoryColors[entry.ordinal])
            }
            val selected = category
            if (selected != null) {
                val entries = snapshot.items.filter { it.category == selected }.sortedByDescending { it.modifiedMillis }
                val last = ((entries.size - 1).coerceAtLeast(0)) / pageSize
                page = page.coerceIn(0, last)
                val items = group()
                items.row(selected.label, if (entries.isEmpty()) "No items" else "Showing ${page * pageSize + 1}–${minOf(entries.size, (page + 1) * pageSize)} of ${entries.size}",
                    action = { category = null; page = 0; render() })
                entries.drop(page * pageSize).take(pageSize).forEach { item ->
                    val date = android.text.format.DateFormat.getDateFormat(this).format(Date(item.modifiedMillis))
                    val detail = if (item.removable) "$date • Tap to remove cached copy" else "$date • Protected"
                    items.row(item.label, detail, size(item.bytes), if (!working && item.removable) ({ confirm(item, snapshot) }) else null)
                }
                if (page > 0) items.row("Previous items", action = { --page; render() })
                if (page < last) items.row("Next items", action = { ++page; render() })
            }
        }
        val info = group()
        info.row("What is protected?", "Local drafts, account/navigation data, credentials and mailbox metadata are not removable here. Other app data and downloaded files outside these managed directories are not included. Recent temporary attachments are protected.")
        info.row("Refresh storage", action = if (!working) ({ refresh() }) else null)
    }
    showPage("Storage", body, "storage", onBack = { settings() }) {
        closed = true
        confirmation?.dismiss()
        confirmation = null
        job?.cancel()
        job = null
    }
    refresh()
}
