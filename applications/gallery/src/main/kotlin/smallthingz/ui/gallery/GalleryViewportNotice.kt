package smallthingz.ui.gallery

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeMaterialButtonView
import kotlin.math.roundToInt
import kotlin.math.ceil

/** Status can scroll without moving the recovery action out of the visible panel. */
class GalleryViewportNotice(
    context: Context, colors: NativeColorScheme, private val status: TextView,
    private val retry: NativeMaterialButtonView,
) : NativeSurface(context, GalleryViewportChromeStyle.surface(colors)) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private val statusFocusOutline = GradientDrawable().apply {
        setColor(Color.TRANSPARENT)
        setStroke(dp(2).coerceAtLeast(1), colors.primary)
    }
    internal val statusScroll: ScrollView = object : ScrollView(context) {
        override fun executeKeyEvent(event: KeyEvent): Boolean {
            if (isFocused && event.action == KeyEvent.ACTION_DOWN && event.keyCode in verticalScrollKeys) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_PAGE_UP -> pageScroll(FOCUS_UP)
                    KeyEvent.KEYCODE_PAGE_DOWN -> pageScroll(FOCUS_DOWN)
                    KeyEvent.KEYCODE_MOVE_HOME -> fullScroll(FOCUS_UP)
                    KeyEvent.KEYCODE_MOVE_END -> fullScroll(FOCUS_DOWN)
                    else -> super.executeKeyEvent(event)
                }
                // At a text boundary the same key must not bubble into photo navigation.
                return true
            }
            return super.executeKeyEvent(event)
        }
    }.apply {
        isFillViewport = false
        isFocusable = true
        defaultFocusHighlightEnabled = false
        setOnFocusChangeListener { _, _ -> this@GalleryViewportNotice.invalidate() }
        addView(status, android.widget.FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    var minimumRecoveryHeight = 0
        private set
    private var stacked = false
    private var stackGap = 0

    init {
        status.setPaddingRelative(dp(12), dp(8), dp(12), dp(8))
        retry.minimumHeight = maxOf(retry.minimumHeight, dp(48))
        addView(statusScroll)
        addView(retry)
    }

    fun setMessage(message: String?) {
        if (status.text.toString() == message.orEmpty()) return
        status.text = message
        statusScroll.scrollTo(0, 0)
    }

    override fun generateDefaultLayoutParams() = android.widget.FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availableWidth = when (MeasureSpec.getMode(widthMeasureSpec)) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(widthMeasureSpec)
            MeasureSpec.AT_MOST -> MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(dp(240))
            else -> dp(240)
        }
        val heightBounded = MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED
        val availableHeight = if (heightBounded) MeasureSpec.getSize(heightMeasureSpec) else Int.MAX_VALUE
        val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val retryVisible = retry.visibility != GONE
        if (retryVisible) retry.measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), unbounded)
        val retryWidth = if (retryVisible) retry.measuredWidth else 0
        val retryHeight = if (retryVisible) retry.measuredHeight else 0
        val naturalStatusWidth = Layout.getDesiredWidth(status.text, status.paint) +
            status.compoundPaddingLeft + status.compoundPaddingRight
        // Short windows must not force words back into a narrow column beside Retry.
        // This decision depends only on the current text, font and available width.
        stacked = retryVisible && naturalStatusWidth + retryWidth > availableWidth
        val gap = if (stacked) dp(4) else 0
        val contentWidth = if (stacked || MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) availableWidth else
            ceil(naturalStatusWidth + retryWidth).toInt().coerceAtMost(availableWidth)
        val metrics = status.paint.fontMetricsInt
        val fontHeight = if (status.includeFontPadding) metrics.bottom - metrics.top else metrics.descent - metrics.ascent
        val lineHeight = maxOf(status.lineHeight, fontHeight) + status.compoundPaddingTop + status.compoundPaddingBottom
        // Keep this intrinsic minimum through the parent's second, bounded measure.
        minimumRecoveryHeight = if (stacked) lineHeight + gap + retryHeight else maxOf(lineHeight, retryHeight)
        if (retryVisible && retryHeight > availableHeight) {
            // A viewport shorter than the action itself cannot expose the full target. Bound
            // the panel honestly instead of letting an off-screen child claim a usable size.
            retry.measure(MeasureSpec.makeMeasureSpec(retryWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(availableHeight, MeasureSpec.AT_MOST))
        }
        val boundedRetryHeight = if (retryVisible) retry.measuredHeight else 0
        stackGap = if (!stacked) 0 else if (!heightBounded) gap else
            minOf(gap, (availableHeight - boundedRetryHeight - lineHeight).coerceAtLeast(0))
        val scrollWidth = if (stacked) contentWidth else (contentWidth - retryWidth).coerceAtLeast(0)
        val scrollHeight = if (stacked) (availableHeight - boundedRetryHeight - stackGap).coerceAtLeast(0) else availableHeight
        val scrollHeightSpec = if (heightBounded) MeasureSpec.makeMeasureSpec(scrollHeight, MeasureSpec.AT_MOST) else unbounded
        statusScroll.measure(MeasureSpec.makeMeasureSpec(scrollWidth, MeasureSpec.EXACTLY), scrollHeightSpec)
        val height = if (stacked) statusScroll.measuredHeight + stackGap + boundedRetryHeight else
            maxOf(statusScroll.measuredHeight, boundedRetryHeight)
        val childState = combineMeasuredStates(statusScroll.measuredState, if (retryVisible) retry.measuredState else 0)
        setMeasuredDimension(
            resolveSizeAndState(contentWidth, widthMeasureSpec, childState),
            resolveSizeAndState(height, heightMeasureSpec, childState shl MEASURED_HEIGHT_STATE_SHIFT),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val scrollLeft = if (rtl) width - statusScroll.measuredWidth else 0
        val scrollTop = if (stacked) 0 else (height - statusScroll.measuredHeight) / 2
        statusScroll.layout(scrollLeft, scrollTop, scrollLeft + statusScroll.measuredWidth, scrollTop + statusScroll.measuredHeight)
        if (retry.visibility != GONE) {
            val retryLeft = if (rtl) 0 else width - retry.measuredWidth
            val retryTop = if (stacked) statusScroll.measuredHeight + stackGap else (height - retry.measuredHeight) / 2
            retry.layout(retryLeft, retryTop, retryLeft + retry.measuredWidth, retryTop + retry.measuredHeight)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (statusScroll.isFocused) {
            // Draw in the panel's coordinates: a ScrollView foreground moves with its
            // scrolled content and would lose the keyboard indicator at the text boundary.
            statusFocusOutline.setBounds(statusScroll.left, statusScroll.top, statusScroll.right, statusScroll.bottom)
            statusFocusOutline.draw(canvas)
        }
    }

    // Empty panel space belongs to the notice too, never to the photo beneath it.
    override fun onTouchEvent(event: MotionEvent) = true

    private companion object {
        val verticalScrollKeys = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_SPACE)
    }
}
