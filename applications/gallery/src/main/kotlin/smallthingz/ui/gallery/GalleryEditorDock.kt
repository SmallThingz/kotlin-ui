package smallthingz.ui.gallery

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.ScrollView
import smallthingz.ui.components.NativeSurface
import smallthingz.ui.components.NativeSurfaceStyle
import kotlin.math.roundToInt

/** One bottom surface. Only the tool body and transient notices scroll vertically. */
internal class GalleryEditorDock(
    context: Context,
    private val commands: View,
    private val tools: View,
    private val noticeContent: View,
    surfaceColor: Int,
    private val minimumToolsHeight: () -> Int,
    private val retainToolBudget: () -> Boolean,
    private val selectionReady: () -> Boolean,
    private val alignBodyToTop: () -> Boolean,
) : NativeSurface(context, NativeSurfaceStyle(fillColor = surfaceColor, cornerRadiusDp = 0f)) {
    private val notices = ScrollView(context).apply {
        isFillViewport = false
        isFocusable = false
        addView(noticeContent)
    }
    private val configuration = Configuration()
    private var previousWidthSpec = 0
    private var previousHeightSpec = 0
    private var previousDirection = -1
    private var selectionBudget = 0

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(notices)
        addView(tools)
        addView(commands)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val density = resources.displayMetrics.density
        val bounded = MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED
        val limit = MeasureSpec.getSize(heightMeasureSpec)
        val natural = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        fun atMost(height: Int) = MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST)
        fun exact(height: Int) = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        val retain = retainToolBudget()
        if (!retain || previousWidthSpec != widthMeasureSpec || previousHeightSpec != heightMeasureSpec ||
            previousDirection != layoutDirection || configuration != resources.configuration) {
            selectionBudget = 0
        }
        previousWidthSpec = widthMeasureSpec
        previousHeightSpec = heightMeasureSpec
        previousDirection = layoutDirection
        configuration.setTo(resources.configuration)

        // The rail shares the native bottom sheet's maximum width. Fixed edge commands
        // remain at the edges of that centered lane, including in RTL.
        val railWidth = minOf(width, (GalleryDesign.appearance.modals.sheet.maxWidthDp * density).roundToInt())
        val railSpec = exact(railWidth)
        commands.measure(railSpec, if (bounded) atMost(limit) else natural)
        val commandHeight = if (commands.visibility == GONE) 0 else
            maxOf(GalleryEditorLayout.actionRowHeight(context), commands.measuredHeight)
                .let { if (bounded) minOf(it, limit) else it }
        commands.measure(railSpec, exact(commandHeight))
        val room = if (bounded) limit - commandHeight else 0
        // Preserve the editor's existing 240–320dp tool width wherever the previous
        // layout would have admitted a sidebar. Compact windows keep the rail lane.
        val panelWidth = if (bounded) galleryEditorPanelWidth(width, room, density) else 0
        val toolSpec = exact(if (panelWidth > 0) minOf(panelWidth, railWidth) else railWidth)
        tools.measure(toolSpec, if (bounded) atMost(room) else natural)
        notices.measure(toolSpec, if (bounded) atMost(room) else natural)
        val desiredTools = if (tools.visibility == GONE) 0 else tools.measuredHeight
        val toolMinimum = if (desiredTools == 0) 0 else minimumToolsHeight()
        val target = (GalleryDesign.appearance.toolbars.action.minimumTargetDp * density).roundToInt()
        val noticeHeight = notices.measuredHeight
        // Measure the actual native recovery controls at the final content width.
        // Scaled or wrapped actions can be taller than the nominal touch target.
        val recoveryTarget = if (noticeHeight == 0) 0 else minOf(noticeHeight,
            maxOf(target, noticeContent.touchables.maxOfOrNull { it.measuredHeight } ?: 0))
        val desiredBody = if (desiredTools == 0) noticeHeight else desiredTools
        // A new geometry can arrive in Working or Ready. Sample that actual layout once,
        // then hold it until fresh selection input can establish a larger tool budget.
        val canGrow = selectionReady()
        val retainedBody = (selectionBudget - commandHeight).coerceAtLeast(0)
        val desired = when {
            !retain || selectionBudget == 0 -> desiredBody
            canGrow -> maxOf(retainedBody, desiredTools)
            else -> retainedBody
        }
        // At admission/recovery the notice may be the sole control below the commands.
        // Give its scroll viewport a full action target before reserving a photo strip.
        val minimum = if (desiredTools == 0) recoveryTarget else toolMinimum
        val body = if (bounded)
            galleryEditorPlan(width, room, maxOf(desired, minimum), minimum, density,
                allowSideBySide = false).controls.height
        else desiredBody
        val dockHeight = commandHeight + body
        if (bounded && retain && desiredTools > 0 && (selectionBudget == 0 || canGrow)) {
            selectionBudget = dockHeight
        }

        // Both scroll owners share the already allocated body. When two full targets
        // cannot fit, give recovery one complete target first. Dismissal returns that
        // space to the tool viewport on the next layout.
        val noticeRoom = maxOf(body - toolMinimum, minOf(body, recoveryTarget))
        notices.measure(toolSpec, atMost(noticeRoom))
        // The minimum-height probe can touch descendants with different intrinsic specs.
        // Keep the normal tool scroll owner and let short decision content wrap naturally.
        tools.forceLayout()
        tools.measure(toolSpec, atMost(body - notices.measuredHeight))
        setMeasuredDimension(width, dockHeight)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // The command rail stays at the bottom. Move notice and tools as one measured
        // group when the current panel wants the start of its retained decision space.
        fun placeAbove(view: View, bottom: Int): Int {
            val left = (width - view.measuredWidth) / 2
            val top = bottom - if (view.visibility == GONE) 0 else view.measuredHeight
            view.layout(left, top, left + view.measuredWidth, bottom)
            return top
        }
        val commandsTop = placeAbove(commands, height)
        val bodyBottom = if (retainToolBudget() && alignBodyToTop() && tools.visibility != GONE)
            minOf(commandsTop, notices.measuredHeight + tools.measuredHeight)
        else commandsTop
        val toolsTop = placeAbove(tools, bodyBottom)
        placeAbove(notices, toolsTop)
    }

    override fun onDetachedFromWindow() {
        selectionBudget = 0
        super.onDetachedFromWindow()
    }

}
