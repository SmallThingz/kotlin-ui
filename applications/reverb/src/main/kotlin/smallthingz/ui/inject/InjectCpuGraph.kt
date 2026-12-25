package smallthingz.ui.inject

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import smallthingz.ui.injector.InjectPathChartPainter
import kotlin.math.roundToInt

/** Value-only geometry for one continuous visual span; no telemetry owner is retained. */
data class InjectCpuChartSpan(
    val start: Long,
    val curveEnd: Long,
    val end: Long,
    val from: Float,
    val secondControl: Float,
    val endValue: Float,
)

data class InjectCpuChartSeries(val name: String, val spans: List<InjectCpuChartSpan>)
data class InjectCpuChartFrame(val origin: Long, val series: List<InjectCpuChartSeries>)

/**
 * Presentation only: the host supplies a snapshot after its admitted data changes.
 * This view never owns a worker, installation cache or telemetry sampling schedule.
 */
class InjectCpuGraph(
    context: Context,
    ink: Int,
    private val windowMillis: Long,
    hasInitialPoints: Boolean,
    private val snapshot: () -> InjectCpuChartFrame?,
) : View(context) {
    init { require(windowMillis > 0) }
    private val painter = InjectPathChartPainter(ink, resources.displayMetrics.density)

    init { visibility = if (hasInitialPoints) VISIBLE else GONE }

    private val paths = linkedMapOf<String, Path>()
    private var origin = 0L
    private var dirty = true
    private var sampling = false
    private var measured = emptyMap<String, Float>()

    fun begin(hasPoints: Boolean) {
        sampling = true
        dirty = true
        visibility = if (hasPoints) VISIBLE else GONE
        invalidate()
    }

    fun interrupt() {
        sampling = false
        measured = emptyMap()
        describe(measured)
        dirty = true
        invalidate()
    }

    fun publish(values: Map<String, Float>, hasPoints: Boolean) {
        sampling = true
        measured = values
        dirty = true
        visibility = if (hasPoints) VISIBLE else GONE
        if (!isShown) return
        describe(values)
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            describe(measured)
            invalidate()
        }
    }

    private fun describe(values: Map<String, Float>) {
        importantForAccessibility = if (values.isEmpty()) IMPORTANT_FOR_ACCESSIBILITY_NO else IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = values.entries.joinToString(", ") { (cpu, fraction) ->
            val label = if (cpu == "cpu") "Total CPU usage" else "CPU " + cpu.removePrefix("cpu")
            "$label ${(fraction * 100).roundToInt()}%"
        }.ifEmpty { null }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { dirty = true }

    private fun rebuildPaths() {
        dirty = false
        paths.clear()
        val frame = snapshot() ?: return
        origin = frame.origin
        fun x(time: Long) = width * ((time - origin).toFloat() / windowMillis)
        fun y(value: Float) = height * (1f - value)
        // Paint the aggregate last so it stays legible over the individual cores.
        for (series in frame.series.sortedBy { it.name == "cpu" }) {
            val path = Path()
            for (span in series.spans) {
                val left = x(span.start)
                val right = x(span.curveEnd)
                val third = (right - left) / 3f
                val endY = y(span.endValue)
                path.moveTo(left, y(span.from))
                path.cubicTo(left + third, y(span.from), right - third, y(span.secondControl), right, endY)
                if (span.end > span.curveEnd) path.lineTo(x(span.end), endY)
            }
            paths[series.name] = path
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!sampling || windowVisibility != VISIBLE || !isShown) return
        super.onDraw(canvas)
        painter.drawGrid(canvas, width, height)
        val now = SystemClock.elapsedRealtime()
        if (dirty) rebuildPaths()
        // The right edge is "now". Future portions of each curve enter as elapsed time advances.
        painter.drawPaths(canvas, width, height, paths, width * (1f - (now - origin).toFloat() / windowMillis)) { it == "cpu" }
        if (paths.isNotEmpty() && isShown && now - origin < windowMillis) postInvalidateOnAnimation()
    }
}
