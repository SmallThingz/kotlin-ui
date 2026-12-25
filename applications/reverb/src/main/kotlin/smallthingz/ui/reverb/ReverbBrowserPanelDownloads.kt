package smallthingz.ui.reverb

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import androidx.core.view.ViewCompat
import smallthingz.ui.components.NativeDeterminateLinearProgress
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.text.NativeTypographyRole
import kotlin.math.roundToInt

/** Presentation only. No source URL, destination URI, session data or file access enters the shared UI. */
enum class ReverbDownloadState {
    QUEUED, ACTIVE, WORKING, PAUSED, INTERRUPTED, RESTART_REQUIRED, WAITING_LINK,
    COMPLETE, CANCELLED, FAILED, STORAGE_UNCERTAIN,
}

enum class ReverbDownloadAction { CANCEL, PAUSE, RESUME, RETRY, RESTART, READMIT_LINK, DISCARD, OPEN, REMOVE, REVIEW }

/** Revision belongs to the host job's action epoch, not a progress update. */
data class ReverbDownloadRow(
    val id: String,
    val revision: Long,
    val name: String,
    val bytes: Long,
    val total: Long?,
    val state: ReverbDownloadState,
    val statusText: String,
    val progressText: String,
    val pauseEligible: Boolean = false,
    val resumeEligible: Boolean = false,
    val openEligible: Boolean = false,
) {
    init {
        require(id.isNotBlank() && id.length <= 64 && revision >= 0 && name.isNotBlank())
        require(bytes >= 0 && (total == null || total >= bytes))
        require(!pauseEligible || state == ReverbDownloadState.ACTIVE)
        require(!resumeEligible || (state == ReverbDownloadState.PAUSED || state == ReverbDownloadState.INTERRUPTED))
        require(!openEligible || state == ReverbDownloadState.COMPLETE)
    }

    val progress: Float? get() = total?.takeIf { it > 0 }?.let { (bytes.toDouble() / it).toFloat() }
    fun actions(): List<ReverbDownloadAction> = when (state) {
        ReverbDownloadState.WORKING -> emptyList()
        ReverbDownloadState.QUEUED -> listOf(ReverbDownloadAction.CANCEL)
        ReverbDownloadState.ACTIVE -> if (pauseEligible) listOf(ReverbDownloadAction.PAUSE, ReverbDownloadAction.CANCEL)
            else listOf(ReverbDownloadAction.CANCEL)
        ReverbDownloadState.PAUSED -> listOf(if (resumeEligible) ReverbDownloadAction.RESUME else ReverbDownloadAction.RESTART,
            ReverbDownloadAction.DISCARD)
        ReverbDownloadState.INTERRUPTED -> listOf(if (resumeEligible) ReverbDownloadAction.RETRY else ReverbDownloadAction.RESTART,
            ReverbDownloadAction.DISCARD)
        ReverbDownloadState.WAITING_LINK -> listOf(ReverbDownloadAction.READMIT_LINK, ReverbDownloadAction.DISCARD)
        ReverbDownloadState.RESTART_REQUIRED -> listOf(ReverbDownloadAction.RESTART, ReverbDownloadAction.DISCARD)
        ReverbDownloadState.COMPLETE -> if (openEligible) listOf(ReverbDownloadAction.OPEN, ReverbDownloadAction.REMOVE)
            else listOf(ReverbDownloadAction.REMOVE)
        ReverbDownloadState.CANCELLED, ReverbDownloadState.FAILED -> listOf(ReverbDownloadAction.REMOVE)
        ReverbDownloadState.STORAGE_UNCERTAIN -> listOf(ReverbDownloadAction.REVIEW)
    }
}

data class ReverbDownloadLabels(val title: String, val back: String, val empty: String,
    val actions: Map<ReverbDownloadAction, String>) {
    init { require(ReverbDownloadAction.entries.all { !actions[it].isNullOrBlank() }) }
}

/** Retained native browser utility panel. Host owns all action admission and side effects. */
class ReverbBrowserPanelDownloads(context: Context, private var theme: ReverbTheme,
    private val labels: ReverbDownloadLabels) : ReverbBrowserPanelLayout(context) {
    var onBack: (() -> Unit)? = null
    var onDownloadAction: ((String, Long, ReverbDownloadAction) -> Unit)? = null
    private val back = browserPanelToolbarAction(context, theme, labels.back, ReverbIcon.Back) {
        if (!panelClosed) onBack?.invoke()
    }
    private val heading = theme.paragraph(context, labels.title, theme.appearance.toolbars.centeredTitleRole)
    private val toolbar = browserPanelToolbar(context, theme, back, heading, Space(context))
    private val empty = theme.paragraph(context, labels.empty, NativeTypographyRole.BODY_MEDIUM)
    private val content = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = ScrollView(context).apply { isFillViewport = true; addView(content, FrameLayout.LayoutParams(-1, -2)) }
    private val rows = linkedMapOf<String, Row>()
    private val actionLabels = labels.actions.toMap()

    init {
        background = theme.appearance.backdrops.pageBackground(theme.palette)
        ViewCompat.setAccessibilityPaneTitle(this, labels.title)
        ViewCompat.setAccessibilityHeading(heading, true)
        content.setPaddingRelative(dp(16), dp(12), dp(16), dp(16))
        content.addView(empty, LinearLayout.LayoutParams(-1, -2))
        addView(toolbar, LayoutParams(-1, -2))
        addView(scroll, LayoutParams(-1, 0, 1f))
    }

    private fun dp(value: Int) = (value * theme.density.density).roundToInt()

    /** Progress-only updates retain the same row, controls, focus and scroll. */
    fun bindRows(next: List<ReverbDownloadRow>) {
        if (panelClosed) return
        require(next.size <= 64 && next.map { it.id }.distinct().size == next.size)
        val keep = next.mapTo(hashSetOf()) { it.id }
        rows.keys.filter { it !in keep }.forEach { id ->
            rows.remove(id)?.let { row -> row.close(); content.removeView(row) }
        }
        empty.visibility = if (next.isEmpty()) VISIBLE else GONE
        next.forEachIndexed { index, item ->
            val row = rows.getOrPut(item.id) {
                Row(item.id).also { content.addView(it, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(12)
                }) }
            }
            val oldIndex = content.indexOfChild(row)
            val wanted = index + 1
            if (oldIndex != wanted) {
                val focused = row.findFocus()
                val params = row.layoutParams
                content.removeView(row)
                content.addView(row, wanted, params)
                if (focused != null && focused.isFocusable) focused.requestFocus()
            }
            row.bind(item)
        }
    }

    fun bindTheme(next: ReverbTheme) {
        if (panelClosed || theme === next) return
        cancelBrowserPanelInput()
        theme = next
        background = theme.appearance.backdrops.pageBackground(theme.palette)
        toolbar.bindTitledToolbar(theme.density.density, theme.palette)
        back.bindTheme(theme)
        theme.bindParagraph(heading, theme.appearance.toolbars.centeredTitleRole)
        theme.bindParagraph(empty, NativeTypographyRole.BODY_MEDIUM)
        content.setPaddingRelative(dp(16), dp(12), dp(16), dp(16))
        rows.values.forEach { it.bindAppearance() }
        ReverbTextSurface.invalidate(this)
    }

    fun focusBackAction() { if (!back.accessibilityAction.requestFocus()) requestFocus() }

    override fun close() {
        if (panelClosed) return
        super.close()
        rows.values.forEach { it.close() }
        rows.clear()
        content.removeAllViews()
        onBack = null
        onDownloadAction = null
    }

    private inner class Row(private val jobId: String) : LinearLayout(this@ReverbBrowserPanelDownloads.context), AutoCloseable {
        private val name = theme.paragraph(context, "", NativeTypographyRole.BODY_MEDIUM)
        private val status = createReverbSupportingParagraph(context, "", NativeTypographyRole.BODY_SMALL, theme)
        private val bytes = createReverbSupportingParagraph(context, "", NativeTypographyRole.BODY_SMALL, theme)
        private val progress = NativeDeterminateLinearProgress(context, theme.palette.primary,
            theme.palette.pageControls.outline, theme.density.density)
        private val actions = LinearLayout(context)
        private val buttons = linkedMapOf<ReverbDownloadAction, NativeMaterialButtonView>()
        private var current: ReverbDownloadRow? = null
        init {
            orientation = VERTICAL
            addView(name, LayoutParams(-1, -2))
            addView(status, LayoutParams(-1, -2))
            addView(bytes, LayoutParams(-1, -2))
            addView(progress, LayoutParams(-1, -2))
            addView(actions, LayoutParams(-1, -2))
        }

        fun bind(item: ReverbDownloadRow) {
            require(item.id == jobId)
            val old = current
            if (old == item) return
            if (old != null && old.revision != item.revision) cancelBrowserPanelInput()
            current = item
            if (old?.name != item.name) name.setText(item.name)
            if (old?.statusText != item.statusText) status.setText(item.statusText)
            if (old?.progressText != item.progressText) bytes.setText(item.progressText)
            bytes.visibility = if (item.progressText.isBlank()) GONE else VISIBLE
            bindProgress(item)
            if (old == null || old.revision != item.revision || old.state != item.state ||
                old.pauseEligible != item.pauseEligible || old.resumeEligible != item.resumeEligible ||
                old.openEligible != item.openEligible) bindActions(item)
        }

        private fun bindProgress(item: ReverbDownloadRow) {
            val value = item.progress
            progress.visibility = if (value == null) GONE else VISIBLE
            if (value != null) progress.bind(value, theme.palette.primary, theme.palette.pageControls.outline,
                theme.density.density, item.revision, item.state != ReverbDownloadState.ACTIVE)
        }

        private fun bindActions(item: ReverbDownloadRow) {
            val wanted = item.actions()
            buttons.keys.filter { it !in wanted }.forEach { action ->
                buttons.remove(action)?.let { button -> button.close(); actions.removeView(button) }
            }
            wanted.forEachIndexed { index, action ->
                val selectedRevision = item.revision
                val button = buttons.getOrPut(action) {
                    NativeMaterialButtonView(context, ReverbBottomActionDock.buttonStyle(theme),
                        theme.density, theme.fontResolver, onClick = {}).apply {
                        filterTouchesWhenObscured = true
                    }.also { actions.addView(it, LayoutParams(0, -2, 1f)) }
                }
                if (actions.indexOfChild(button) != index) {
                    val params = button.layoutParams
                    actions.removeView(button)
                    actions.addView(button, index, params)
                }
                button.bind(actionLabels.getValue(action), true, theme.palette.buttonPalette, onClick = {
                    val latest = current
                    if (!panelClosed && button.browserPanelAdmitsInput() &&
                        latest != null && latest.revision == selectedRevision && latest.actions().contains(action)) {
                        onDownloadAction?.invoke(jobId, selectedRevision, action)
                    }
                })
            }
        }

        fun bindAppearance() {
            theme.bindParagraph(name, NativeTypographyRole.BODY_MEDIUM)
            theme.bindSupportingParagraph(status, NativeTypographyRole.BODY_SMALL)
            theme.bindSupportingParagraph(bytes, NativeTypographyRole.BODY_SMALL)
            progress.bindSurfacePreset(theme.palette.surfacePreset)
            current?.let { bindProgress(it); bindActions(it) }
        }

        override fun close() {
            cancelBrowserPanelInput()
            current = null
            buttons.values.forEach { it.close() }
            buttons.clear()
            actions.removeAllViews()
        }
    }
}
