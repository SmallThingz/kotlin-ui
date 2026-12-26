package smallthingz.ui.reverb

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import smallthingz.ui.components.NativeButtonTouchTarget
import smallthingz.ui.components.NativeForeground
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeSwipeDismissLayout
import kotlin.math.roundToInt

/** Main controls become a bounded browser disclosure without changing their retained content. */
class ReverbBrowserChromeControlsScroll(context: Context, private var theme: ReverbTheme) : ScrollView(context) {
    private var disclosure = false
    private var disclosureBackground: android.graphics.drawable.Drawable? = null
    private fun disclosureBackground() = disclosureBackground ?: NativeForeground.foregroundBackground(
        theme.palette.pageControls).also { disclosureBackground = it }

    /** Keep disclosure, layout parameters, children and scroll position; replace only cached paint. */
    fun bindTheme(theme: ReverbTheme) {
        if (this.theme === theme) return
        cancelBrowserPanelInput()
        this.theme = theme
        disclosureBackground = null
        if (disclosure) background = disclosureBackground()
        ReverbTextSurface.invalidate(this)
    }
    private var anchorBottom = false
    private var previousEnd = 0

    // Keep the original JVM overload for existing Kotlin consumers.
    fun showBrowserDisclosure(show: Boolean) = showBrowserDisclosure(show, false)

    fun showBrowserDisclosure(show: Boolean, atBottom: Boolean) {
        val bottom = show && atBottom
        if (disclosure == show && anchorBottom == bottom) return
        anchorBottom = bottom
        disclosure = show
        layoutParams = FrameLayout.LayoutParams(-1, if (show) -2 else -1, if (bottom) Gravity.BOTTOM else Gravity.TOP)
        background = if (show) disclosureBackground() else null
        isClickable = show
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // Keep the nearest match visible as the keyboard resizes the viewport.
        val followEnd = disclosure && anchorBottom && scrollY >= previousEnd
        super.onLayout(changed, l, t, r, b)
        previousEnd = if (childCount == 0) 0 else {
            val child = getChildAt(0)
            val margins = child.layoutParams as? ViewGroup.MarginLayoutParams
            (child.height + (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0) -
                (height - paddingTop - paddingBottom)).coerceAtLeast(0)
        }
        if (followEnd) scrollTo(0, previousEnd)
    }

    override fun onMeasure(w: Int, h: Int) {
        val height = if (disclosure && MeasureSpec.getMode(h) == MeasureSpec.AT_MOST)
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(h) * 2 / 3, MeasureSpec.AT_MOST) else h
        super.onMeasure(w, height)
    }
}

/** Transient tab-close feedback; expiry and whether Undo is still valid are host state. */
class ReverbBrowserChromeUndoNotice(context: Context, theme: ReverbTheme, message: String,
    undoLabel: String, onUndo: () -> Unit, onDismiss: (() -> Unit)?,
) : ReverbBrowserPanelLayout(context) {
    constructor(context: Context, theme: ReverbTheme, message: String, undoLabel: String, onUndo: () -> Unit) :
        this(context, theme, message, undoLabel, onUndo, null)

    private val swipe = NativeSwipeDismissLayout(context)
    private var callback: (() -> Unit)? = onUndo
    private val button = NativeMaterialButtonView(context, ReverbDesign.appearance.buttons.text,
        theme.density, theme.fontResolver, onClick = ::undo).apply {
        bind(undoLabel, true, theme.palette.buttonPalette, onClick = ::undo)
        filterTouchesWhenObscured = true
    }
    private val density = theme.density.density
    init {
        val recipe = ReverbDesign.appearance.groupSurfaces.settingsGroup
        swipe.bindDismissal(this, onDismiss)
        swipe.addView(recipe.create(context, ReverbTextSurface::invalidate).apply {
            recipe.bind(this, theme.palette)
            val row = ReverbBrowserPanelSettingRow(context, theme, ReverbBrowserPanelSetting(message)).apply {
                titleView.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
                setAccessory(NativeButtonTouchTarget(button))
            }
            addRow(row, NativeGroupLayout.LayoutParams(-1, -2))
        }, FrameLayout.LayoutParams(-1, -2))
        addView(swipe, LayoutParams(-1, -2))
        // A moved notice must not commit a drag started at its previous position.
        addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (l != oldL || t != oldT || r != oldR || b != oldB) swipe.cancelPendingInputEvents()
        }
    }
    private fun undo() {
        if (!panelClosed && button.browserPanelAdmitsInput() && !panelClosed)
            callback?.let { swipe.runNoticeAction(it) }
    }
    fun attachToContentHost(host: FrameLayout, bottomObstructionPx: Int) {
        check(!panelClosed)
        host.addView(this, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(12) + bottomObstructionPx.coerceAtLeast(0))
        })
    }
    fun updateBottomObstruction(bottomObstructionPx: Int) {
        val placement = layoutParams as? FrameLayout.LayoutParams ?: return
        val bottom = dp(12) + bottomObstructionPx.coerceAtLeast(0)
        if (placement.bottomMargin != bottom) {
            // Fence old input immediately, even before the requested layout
            // is delivered by Android. A repeated unchanged inset is inert.
            swipe.cancelPendingInputEvents()
            placement.bottomMargin = bottom
            layoutParams = placement
        }
    }
    override fun close() {
        if (panelClosed) return
        super.close(); swipe.bindDismissal(this, null); callback = null; button.close()
        (parent as? FrameLayout)?.removeView(this)
    }
    private fun dp(value: Int) = (value * density).roundToInt()
}

data class ReverbAddressMatch(val title: String, val detail: String?, val history: Boolean, val editLabel: String?)

/** The ranked index stays stable across toolbar placement and accessibility actions. */
fun addressMatchIndices(count: Int, atBottom: Boolean): IntProgression =
    if (atBottom) count - 1 downTo 0 else 0 until count

class ReverbAddressSuggestions(
    chrome: ReverbBrowserChrome, theme: ReverbTheme, matches: List<ReverbAddressMatch>,
    searchIcon: Int, historyIcon: Int, animateEntrance: Boolean,
    select: (Int) -> Unit, edit: (Int) -> Unit,
) : AutoCloseable {
    private val context = chrome.context
    private val panel = ReverbBrowserChromeControlsScroll(context, theme)
    private val rows = ReverbBrowserPanelLayout(context)
    private val owned = mutableListOf<ReverbBrowserPanelSettingRow>()
    private var closed = false

    init {
        val environment = ReverbEnvironment(theme.density, theme.fontResolver, theme.palette)
        panel.showBrowserDisclosure(true, chrome.toolbarAtBottom)
        panel.isVerticalScrollBarEnabled = false
        panel.addView(rows)
        for (index in addressMatchIndices(matches.size, chrome.toolbarAtBottom)) {
            val match = matches[index]
            val icon = context.getDrawable(if (match.history) historyIcon else searchIcon)
            val row = ReverbBrowserPanelSettingRow(context, theme,
                ReverbBrowserPanelSetting(match.title, match.detail, icon = icon, actionId = index.toString())) {
                if (!closed) select(index)
            }
            for (label in listOf(row.titleView, row.detailView)) {
                label.maxLines = 1
                label.ellipsize = android.text.TextUtils.TruncateAt.END
            }
            if (match.history) row.detailView.textDirection = android.view.View.TEXT_DIRECTION_LTR
            match.editLabel?.let { label ->
                val button = ReverbStandardIconButtonView(context, environment, { panel })
                button.bind(environment, ReverbIcon.Edit, label, true, theme.palette.ink, theme.palette.ink) {
                    if (!closed && panel.browserPanelAdmitsInput() && !closed) edit(index)
                }
                row.setAccessory(button)
            }
            owned.add(row)
            rows.addView(row)
        }
        chrome.pageHost.addView(panel)
        if (animateEntrance) {
            panel.alpha = 0f
            panel.animate().alpha(1f).setDuration(100).start()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        panel.animate().cancel()
        panel.cancelBrowserPanelInput()
        (panel.parent as? FrameLayout)?.removeView(panel)
        owned.forEach { row ->
            row.close()
            row.setAccessory(null)
        }
        owned.clear()
        rows.close()
        rows.removeAllViews()
    }
}
