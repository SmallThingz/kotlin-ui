package smallthingz.ui.gallery

import android.content.Context
import android.content.res.Configuration
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import smallthingz.ui.components.NativeToolbarStyle
import kotlin.math.roundToInt

/** One painted playback viewport. Horizontal dock padding reserves the viewer's safe edges. */
class GalleryVideoPlaybackDock(
    context: Context,
    private val onTouchActiveChanged: (Boolean) -> Unit,
) : ScrollView(context) {
    /** Keep the full Back target at the scroll origin in a one-target viewport. */
    val commandToolbarStyle: NativeToolbarStyle = GalleryDesign.appearance.toolbars.run {
        copy(compactHeightDp = maxOf(action.sizeDp, action.minimumTargetDp))
    }

    val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val utility = GalleryActionRow(context, gapDp = 4f, verticalGapDp = 0f)
    val notices = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val lane = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var viewerCommands: View? = null
    val hasViewerChrome: Boolean get() = viewerCommands != null

    init {
        applyDockAppearance()
        isFillViewport = false
        isVerticalScrollBarEnabled = true
        isScrollbarFadingEnabled = true
        // A 48dp viewport can reveal a complete 48dp target without a fading-edge allowance.
        isVerticalFadingEdgeEnabled = false
        body.addView(utility, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        lane.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        lane.addView(notices, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(lane, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }

    /** Insert the viewer's retained command header immediately above playback. */
    fun appendViewerChrome(commands: View) {
        if (viewerCommands === commands) return
        check(viewerCommands == null && commands.parent == null) { "Release the current command owner before attaching" }
        lane.addView(commands, 0, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        viewerCommands = commands
    }

    fun removeViewerChrome(commands: View) {
        if (viewerCommands !== commands) return
        lane.removeView(commands)
        viewerCommands = null
    }

    fun setViewportMargins(top: Int, bottom: Int): Boolean {
        val params = layoutParams as FrameLayout.LayoutParams
        if (params.topMargin == top && params.bottomMargin == bottom) return false
        params.topMargin = top
        params.bottomMargin = bottom
        layoutParams = params
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val outerWidth = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST)
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY)
        else widthMeasureSpec
        val available = getChildMeasureSpec(outerWidth, paddingLeft + paddingRight, MATCH_PARENT)
        val maximum = (GalleryDesign.appearance.modals.sheet.maxWidthDp * resources.displayMetrics.density).roundToInt()
        lane.layoutParams.width = MeasureSpec.getSize(GalleryDialogWidthPolicy.FillAvailable.measureSpec(available, maximum))
        super.onMeasure(outerWidth, viewportHeightSpec(heightMeasureSpec))
    }

    private fun viewportHeightSpec(parentSpec: Int): Int {
        if (!hasViewerChrome || MeasureSpec.getMode(parentSpec) != MeasureSpec.AT_MOST) return parentSpec
        val safeHeight = MeasureSpec.getSize(parentSpec)
        val density = resources.displayMetrics.density
        val toolbar = NativeToolbarStyle.Default
        val target = (toolbar.action.minimumTargetDp * density).roundToInt()
        val mediaStrip = ((toolbar.action.minimumTargetDp + 2 * toolbar.centeredPaddingDp) * density).roundToInt()
        val margins = layoutParams as? FrameLayout.LayoutParams
        val safeTop = margins?.topMargin ?: 0
        val viewerHeight = safeTop + safeHeight + (margins?.bottomMargin ?: 0)
        // The fitted picture and progress indicator are centered in the full media view.
        // Convert the indicator's lower edge to safe-area coordinates before capping the dock.
        val progressBottom = (viewerHeight + target + 1) / 2 - safeTop
        val desiredMedia = maxOf(mediaStrip, progressBottom)
        val reserved = (safeHeight - target).coerceIn(0, desiredMedia)
        return MeasureSpec.makeMeasureSpec(safeHeight - reserved, MeasureSpec.AT_MOST)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyDockAppearance()
        requestLayout()
    }

    private fun applyDockAppearance() {
        setBackgroundColor(GalleryDesign.palette(context, dark = true).surface)
        // Match the viewer header and the standalone playback controls' existing side gutters.
        val side = (8f * resources.displayMetrics.density).roundToInt()
        body.setPadding(side, 0, side, 0)
        notices.setPadding(side, 0, side, 0)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val handled = try {
            // A child can handle DOWN before this viewport intercepts MOVE.
            if (action == MotionEvent.ACTION_DOWN) onTouchActiveChanged(true)
            super.dispatchTouchEvent(event)
        } catch (failure: Throwable) {
            try { onTouchActiveChanged(false) } catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            throw failure
        }
        if (!handled || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) onTouchActiveChanged(false)
        return handled
    }

    override fun onDetachedFromWindow() {
        try { onTouchActiveChanged(false) } finally { super.onDetachedFromWindow() }
    }
}
