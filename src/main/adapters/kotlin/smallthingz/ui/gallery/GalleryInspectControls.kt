package smallthingz.ui.gallery

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeMaterialButtonView
import kotlin.math.roundToInt
import smallthingz.ui.components.NativeSurfaceStyle

/** The same controls stay mounted while their measured labels choose a compact row arrangement. */
class GalleryInspectControls(
    context: Context, colors: NativeColorScheme, fit: NativeMaterialButtonView,
    actual: NativeMaterialButtonView, private val percentage: TextView,
) : NativeSurface(context, GalleryViewportChromeStyle.surface(colors)) {
    private val actions = listOf<View>(fit, actual)
    private val rowGap = (4 * resources.displayMetrics.density).roundToInt()
    private var rows: List<List<View>> = emptyList()

    init {
        setPadding(0, 0, 0, 0)
        addView(fit); addView(actual); addView(percentage)
    }

    override fun generateDefaultLayoutParams() = android.widget.FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val visibleActions = actions.filter { it.visibility != GONE }
        val readout = listOf(percentage).filter { it.visibility != GONE }
        val visible = visibleActions + readout
        val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        // Measure full labels first. Constraining an early child must not consume the next
        // control's space or make a wrapped percentage appear to fit the single-row layout.
        visible.forEach { it.measure(unbounded, unbounded) }
        val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
            else (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
        rows = when {
            rowWidth(visible) <= available -> listOf(visible)
            rowWidth(visibleActions) <= available -> listOf(visibleActions, readout)
            else -> visibleActions.map { listOf(it) } + listOf(readout)
        }.filter { it.isNotEmpty() }
        visible.filter { it.measuredWidth > available }.forEach {
            it.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST), unbounded)
        }
        val contentWidth = rows.maxOfOrNull(::rowWidth) ?: 0
        val contentHeight = rows.sumOf(::rowHeight) + rowGap * (rows.size - 1).coerceAtLeast(0)
        val childState = visible.fold(0) { state, child -> combineMeasuredStates(state, child.measuredState) }
        setMeasuredDimension(
            resolveSizeAndState(contentWidth + paddingLeft + paddingRight, widthMeasureSpec, childState),
            resolveSizeAndState(contentHeight + paddingTop + paddingBottom, heightMeasureSpec,
                childState shl MEASURED_HEIGHT_STATE_SHIFT),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val contentWidth = width - paddingLeft - paddingRight
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        var y = paddingTop
        for (row in rows) {
            val rowHeight = rowHeight(row)
            val offset = (contentWidth - rowWidth(row)) / 2
            var x = if (rtl) width - paddingRight - offset else paddingLeft + offset
            for (child in row) {
                val childLeft = if (rtl) x - child.measuredWidth else x
                val childTop = y + (rowHeight - child.measuredHeight) / 2
                child.layout(childLeft, childTop, childLeft + child.measuredWidth, childTop + child.measuredHeight)
                x += child.measuredWidth * if (rtl) -1 else 1
            }
            y += rowHeight + rowGap
        }
    }

    private fun rowWidth(row: List<View>) = row.sumOf { it.measuredWidth }
    private fun rowHeight(row: List<View>) = row.maxOfOrNull { it.measuredHeight } ?: 0
}

/** The existing editor overlay dimensions and translucent Material medium surface. */
object GalleryViewportChromeStyle {
    val action = GalleryDesign.appearance.buttons.text.surface.copy(minimumHeightDp = 48)

    fun surface(colors: NativeColorScheme) = NativeSurfaceStyle(
        fillColor = ColorUtils.setAlphaComponent(colors.surface, 235), // .92 alpha
        cornerRadiusDp = 12f,
    )
}
