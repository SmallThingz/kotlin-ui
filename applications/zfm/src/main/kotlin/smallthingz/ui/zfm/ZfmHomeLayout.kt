package smallthingz.ui.zfm

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import androidx.core.view.OneShotPreDrawListener
import android.widget.GridLayout
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import smallthingz.ui.components.NativeApplicationGridSizing
import smallthingz.ui.components.NativeScreenSpacing
import smallthingz.ui.components.NativeToolbarActionTone
import smallthingz.ui.reverb.ReverbTitledTopBarLayout
import smallthingz.ui.reverb.ReverbScaffold
import smallthingz.ui.reverb.ReverbToolbarActionView
import kotlin.math.roundToInt

/** Retained launcher: shared product chrome, one scrolling body, no navigation dock. */
class ZfmHomeLayout(
    context: Context,
    theme: ZfmTheme,
    identity: View,
    settingsIcon: Drawable?,
    settingsLabel: String,
    onSettings: () -> Unit,
    private val settingsHost: FrameLayout = FrameLayout(context),
    val header: ReverbTitledTopBarLayout = ReverbTitledTopBarLayout(context,
        theme.density.density, theme.colors, Space(context), identity, settingsHost).apply {
        contentClipView.measureCompactActionsNaturally = true
    },
) : ReverbScaffold(context, header, theme.colors) {
    private val density = theme.density.density
    private fun dp(value: Int) = (value * density).roundToInt()
    val contextualActions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val homeBody = ZfmHomePanes(context, density).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(dp(16), dp(12), dp(16), dp(16))
    }
    val content: LinearLayout = homeBody
    private val traversal = ZfmHomeTraversal(content)
    private var traversalOrder: (() -> List<View>)? = null

    /** Keep Search and Categories together in wide Home without replacing their views. */
    fun bindWideDiscovery(search: View, section: ZfmHomeSection, categories: ZfmHomeCategoryGrid) {
        homeBody.bindDiscovery(search, section, categories)
    }

    /** The Home owner supplies semantic nodes from its chosen starting edge, not paint order. */
    fun bindTraversal(order: () -> List<View>) {
        traversalOrder = order
        refreshTraversal()
    }

    private fun refreshTraversal() {
        traversalOrder?.let { traversal.bind(it()) }
    }

    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        refreshTraversal()
        super.addFocusables(views, direction, focusableMode)
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        refreshTraversal()
        return super.focusSearch(focused, direction)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        refreshTraversal()
    }

    override fun onDetachedFromWindow() {
        traversal.clear()
        super.onDetachedFromWindow()
    }
    private var bottomFirst: Boolean? = null
    val scroll = object : ScrollView(context) {
        private var laidOutRange = 0
        private var laidOutWide: Boolean? = null
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val viewportHeight = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY)
                MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom else 0
            homeBody.bindViewportHeight(viewportHeight)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            // Our frame already has its new size here; use the last complete
            // layout's range rather than mixing old child and new viewport sizes.
            val wasAtBottom = bottomFirst == true && scrollY >= laidOutRange
            val focused = if (laidOutWide != null && laidOutWide != homeBody.isWide)
                content.findFocus() else null
            super.onLayout(changed, l, t, r, b)
            laidOutRange = bottomScrollY(this)
            laidOutWide = homeBody.isWide
            // Storage metadata and warnings arrive after the first layout. Keep
            // the user's chosen end anchored; never pull a scrolled-up user back.
            if (wasAtBottom) scrollTo(scrollX, laidOutRange)
            revealRetainedFocus(focused)
        }
    }.apply {
        isFillViewport = true
        clipToPadding = false
        addView(content, android.widget.FrameLayout.LayoutParams(-1, -2))
    }

    private fun bottomScrollY(viewport: ScrollView): Int {
        val viewportHeight = viewport.height - viewport.paddingTop - viewport.paddingBottom
        return (content.height - viewportHeight).coerceAtLeast(0)
    }

    private fun revealRetainedFocus(focused: View?) {
        if (focused != null && content.findFocus() === focused && focused.isShown &&
            focused.isAttachedToWindow && focused.hasWindowFocus()) {
            focused.requestRectangleOnScreen(android.graphics.Rect(0, 0,
                focused.width, focused.height), true)
        }
    }

    init {
        val settings = ReverbToolbarActionView(context, density, theme.colors,
            { this@ZfmHomeLayout }, settingsLabel, rolePresent = true).apply {
            bindToolbarAction(density, theme.colors, true, NativeToolbarActionTone.MUTED) {
                if (isAttachedToWindow && isShown) onSettings()
            }
            settingsIcon?.mutate()?.let { glyph ->
                glyph.setTint(sampledIconTint)
                setGlyph(glyph, sampledIconTint)
            }
        }
        settingsHost.addView(settings, FrameLayout.LayoutParams(dp(48), dp(48)))
        setBody(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(contextualActions, LinearLayout.LayoutParams(-1, -2))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }

    /** Direction changes choose an edge; subsequent layouts preserve the user's end/offset. */
    fun bindDirection(bottomUp: Boolean) {
        if (bottomFirst == bottomUp) return
        bottomFirst = bottomUp
        content.gravity = if (bottomUp) Gravity.BOTTOM else Gravity.TOP
        val focused = content.findFocus()
        OneShotPreDrawListener.add(scroll) {
            if (bottomFirst == bottomUp) {
                scroll.scrollTo(0, if (bottomUp) bottomScrollY(scroll) else 0)
                // A retained keyboard owner keeps normal focus/reveal precedence over an
                // otherwise unowned starting-edge placement. Never request or steal focus.
                revealRetainedFocus(focused)
            }
        }
    }
}

/** Two panes share Home's existing scroll and keep every section under the same parent. */
private class ZfmHomePanes(context: Context, private val density: Float) : LinearLayout(context) {
    private val gap = (NativeScreenSpacing.CONTROL_GAP_DP * density).roundToInt()
    private var discovery = emptySet<View>()
    private var categories: ZfmHomeCategoryGrid? = null
    private var viewportHeight = 0
    private var panes: ZfmHomePaneWidths? = null
    val isWide: Boolean get() = panes != null
    private val paneHeights = IntArray(2)

    fun bindDiscovery(search: View, section: ZfmHomeSection, grid: ZfmHomeCategoryGrid) {
        require(section.body === grid)
        discovery = setOf(search, section)
        categories = grid
        requestLayout()
    }

    fun bindViewportHeight(height: Int) {
        if (viewportHeight == height) return
        viewportHeight = height
        forceLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val fontScale = resources.configuration.fontScale.coerceAtLeast(1f)
        val grid = categories
        val wideWidths = if (grid != null && discovery.all { it.parent === this } &&
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) zfmHomePaneWidths(
                landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
                contentWidth = width - paddingLeft - paddingRight,
                viewportHeight = viewportHeight,
                minimumViewportHeight = (240f * density * fontScale).roundToInt(),
                leadingWidth = (280f * density * fontScale).roundToInt(),
                minimumCategoryWidth = grid.minimumCellWidth(),
                gap = gap,
            ) else null
        panes = wideWidths
        grid?.bindWideColumns(wideWidths != null)
        if (wideWidths == null) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }

        val hasSection = BooleanArray(2)
        paneHeights.fill(0)
        val naturalHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (index in 0 until childCount) {
            val section = getChildAt(index)
            if (section.visibility == View.GONE) continue
            val pane = if (section in discovery) 1 else 0
            val sectionWidth = if (pane == 0) wideWidths.leading else wideWidths.trailing
            section.measure(MeasureSpec.makeMeasureSpec(sectionWidth, MeasureSpec.EXACTLY), naturalHeight)
            paneHeights[pane] += section.measuredHeight + if (hasSection[pane]) gap else 0
            hasSection[pane] = true
        }
        val desiredHeight = paddingTop + maxOf(paneHeights[0], paneHeights[1]) + paddingBottom
        setMeasuredDimension(width, resolveSize(desiredHeight, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val wideWidths = panes
        if (wideWidths == null) {
            super.onLayout(changed, l, t, r, b)
            return
        }
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val left = intArrayOf(
            if (rtl) width - paddingRight - wideWidths.leading else paddingLeft,
            if (rtl) paddingLeft else width - paddingRight - wideWidths.trailing,
        )
        val bottomUp = (gravity and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM
        val top = IntArray(2) { pane ->
            if (bottomUp) (height - paddingBottom - paneHeights[pane]).coerceAtLeast(paddingTop)
            else paddingTop
        }
        for (index in 0 until childCount) {
            val section = getChildAt(index)
            if (section.visibility == View.GONE) continue
            val pane = if (section in discovery) 1 else 0
            section.layout(left[pane], top[pane],
                left[pane] + section.measuredWidth, top[pane] + section.measuredHeight)
            top[pane] += section.measuredHeight + gap
        }
    }
}

/** Category columns fit the measured width and scale down in number when larger type needs room. */
class ZfmHomeCategoryGrid @JvmOverloads constructor(
    context: Context,
    private val compactTiles: Boolean = false,
) : GridLayout(context) {
    private var columns = 0
    private var children = -1
    private var bottomFirst = true
    private var columnLimit = if (compactTiles) NativeApplicationGridSizing.maxColumns else 2

    internal fun minimumCellWidth() = ((if (compactTiles) NativeApplicationGridSizing.cellMinWidthDp else 168f) *
        resources.displayMetrics.density * resources.configuration.fontScale.coerceAtLeast(1f))
        .roundToInt().coerceAtLeast(1)

    internal fun bindWideColumns(wide: Boolean) {
        val limit = if (compactTiles) NativeApplicationGridSizing.maxColumns else if (wide) 4 else 2
        if (columnLimit == limit) return
        columnLimit = limit
        forceLayout()
    }

    fun bindDirection(bottomUp: Boolean) {
        if (bottomFirst == bottomUp) return
        bottomFirst = bottomUp
        columns = 0
        requestLayout()
    }
    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        children = -1
    }
    override fun onViewRemoved(child: View) {
        super.onViewRemoved(child)
        children = -1
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = View.MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val next = if (compactTiles) NativeApplicationGridSizing.columns(
            available / resources.displayMetrics.density, resources.configuration.fontScale,
        ) else (available / minimumCellWidth()).coerceIn(1, columnLimit)
        if (columns != next || children != childCount) {
            columnCount = UNDEFINED
            val rows = (childCount + next - 1) / next
            for (i in 0 until childCount) getChildAt(i).layoutParams = LayoutParams(
                spec(if (bottomFirst) rows - 1 - i / next else i / next),
                spec(i % next, 1f)).apply { width = 0; height = -2 }
            columnCount = next
            columns = next
            children = childCount
        }
        if (compactTiles) updateRowSpacing(next)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun updateRowSpacing(columns: Int) {
        val indices = 0 until childCount
        val visualOrder = if (bottomFirst) indices.reversed() else indices
        val firstChild = visualOrder.firstOrNull { getChildAt(it).visibility != View.GONE } ?: return
        val firstRow = firstChild / columns
        val gap = (NativeScreenSpacing.CONTROL_GAP_DP * resources.displayMetrics.density).roundToInt()
        for (index in indices) {
            val child = getChildAt(index)
            val params = child.layoutParams as LayoutParams
            // GridLayout measures the shared row bounds, including this gap above the whole row.
            val margin = if (index / columns == firstRow || child.visibility == View.GONE) 0 else gap
            if (params.topMargin != margin) {
                params.topMargin = margin
                child.layoutParams = params
            }
        }
    }
}
