package smallthingz.ui.inject

import android.content.Context
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import smallthingz.ui.components.NativeChoice
import smallthingz.ui.components.NativeChoiceSemantics
import smallthingz.ui.components.NativeJoinedApplicationRecyclerView
import smallthingz.ui.components.applicationGrid
import smallthingz.ui.icons.MaterialRoundedIcon
import smallthingz.ui.reverb.ReverbLibraryLayout
import smallthingz.ui.text.NativeTypographyRole
import kotlin.math.roundToInt

/** One native application viewport with a full-width retained header and shared responsive tiles.
 * The host owns adapters, identity/filtering, focus restoration, icon IO and input admission. */
class InjectApplicationPageLayout(
    private val context: Context,
    private val ui: InjectAppearance,
    headerAdapter: RecyclerView.Adapter<*>,
    rowsAdapter: RecyclerView.Adapter<*>,
    onAttached: (ViewTreeObserver) -> Unit,
    onDetached: () -> Unit,
    onDrag: () -> Unit,
    onLayout: () -> Unit,
) {
    private val density = context.resources.displayMetrics.density
    private val recipe = ui.defaults.applicationGrid
    private fun dp(value: Int) = (value * density).roundToInt()
    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ui.spacing.HORIZONTAL_DP), dp(ui.spacing.SECTION_VERTICAL_DP),
            dp(ui.spacing.HORIZONTAL_DP), 0)
    }
    val manager = GridLayoutManager(context, 4).apply {
        spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (position == 0) spanCount else 1
        }
    }
    val grid: RecyclerView = object : NativeJoinedApplicationRecyclerView(context, ui.scheme, recipe) {
        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            onAttached(rootView.viewTreeObserver)
        }

        override fun onDetachedFromWindow() {
            onDetached()
            super.onDetachedFromWindow()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val count = recipe.columns(context, w)
            if (manager.spanCount != count) manager.spanCount = count
        }
    }.apply {
        headerItemCount = 1
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        edgeEffectFactory = object : RecyclerView.EdgeEffectFactory() {
            override fun createEdgeEffect(view: RecyclerView, direction: Int) =
                super.createEdgeEffect(view, direction).apply {
                    color = ReverbLibraryLayout.overscrollGlowColor(ui.scheme)
                }
        }
        layoutManager = manager
        adapter = ConcatAdapter(headerAdapter, rowsAdapter)
        itemAnimator = null
        clipToPadding = false
        setPadding(0, dp(ui.spacing.CONTROL_GAP_DP / 2), 0, dp(ui.spacing.BOTTOM_DP))
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) onDrag()
            }
        })
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> onLayout() }
    }

    init { view.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f)) }

    fun tileParams(tileContext: Context) = RecyclerView.LayoutParams(-1, recipe.heightPx(tileContext)).apply {
        val gap = (recipe.cellMarginDp * density).roundToInt()
        setMargins(gap, gap, gap, gap)
    }
}

/** Actual retained header content shared by the application page. The host binds its query,
 * selection/focus and admitted recovery/clear actions; no application catalog is read here. */
class InjectApplicationPageHeader(
    context: Context,
    private val ui: InjectAppearance,
    title: String,
    searchLabel: String,
    retryLabel: String,
    onRetry: () -> Unit,
) : AutoCloseable {
    private val density = context.resources.displayMetrics.density
    private fun row(bottom: Int) = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = (bottom * density).roundToInt()
    }
    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = RecyclerView.LayoutParams(-1, -2)
    }
    val search = ui.defaults.joinedFields.createField(context, ui.scheme, searchLabel)
    val tabs = ui.defaults.settingsSelectors.createSegmentedControl(context, ui.scheme.settingsControls)
    private val status = ui.paragraph("", NativeTypographyRole.BODY_SMALL, ui.scheme.muted).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val notice = ui.paragraph("", NativeTypographyRole.LABEL_SMALL, ui.scheme.muted)
    private val retry = ui.textButton(retryLabel, MaterialRoundedIcon.RestartAlt, onRetry)
    private val clearUnavailable = ui.settingsRow()
    private var recoveryAttached = false

    init {
        view.addView(ui.paragraph(title, NativeTypographyRole.TITLE_LARGE).apply {
            isAccessibilityHeading = true
        }, row(ui.spacing.SECTION_VERTICAL_DP))
        view.addView(search, row(ui.spacing.CONTROL_GAP_DP))
        view.addView(tabs, row(ui.spacing.CONTROL_GAP_DP))
        view.addView(status, row(ui.spacing.CONTROL_GAP_DP))
        view.addView(retry.view, row(ui.spacing.CONTROL_GAP_DP))
        view.addView(notice, row(ui.spacing.CONTROL_GAP_DP))
        view.addView(clearUnavailable, row(ui.spacing.CONTROL_GAP_DP))
        search.editor.setSingleLine(true)
    }

    /** A retained, host-supplied recovery view belongs in the same header/viewport. */
    fun attachRecovery(recovery: View) {
        check(!recoveryAttached)
        view.addView(recovery, 4, row(ui.spacing.CONTROL_GAP_DP))
        recoveryAttached = true
    }

    fun bindSections(selected: String, installedLabel: String, systemLabel: String) {
        tabs.bind(listOf(
            NativeChoice("installed", installedLabel, semantics = NativeChoiceSemantics.TAB),
            NativeChoice("system", systemLabel, semantics = NativeChoiceSemantics.TAB)),
            selected, ui.scheme.settingsControls)
    }

    fun bindFeedback(message: String?, failure: Boolean, retryCatalog: Boolean, noticeText: String?,
        clearLabel: String, unavailable: List<String>, onClear: (() -> Unit)?) {
        status.setText(message.orEmpty())
        status.setTextColor(if (failure) ui.scheme.error else ui.scheme.muted)
        status.visibility = if (message == null) View.GONE else View.VISIBLE
        retry.view.visibility = if (retryCatalog) View.VISIBLE else View.GONE
        notice.setText(noticeText.orEmpty())
        notice.visibility = if (noticeText.isNullOrBlank()) View.GONE else View.VISIBLE
        clearUnavailable.visibility = if (unavailable.isEmpty()) View.GONE else View.VISIBLE
        clearUnavailable.bind(clearLabel, unavailable.joinToString("\n"), onClick = onClear)
    }

    override fun close() { tabs.close(); retry.close() }
}
