package smallthingz.ui.inject

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.injector.InjectPathChartPainter

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InjectCpuGraphHostTest {
    @Test fun sharedGraphPaintsFrozenSpanGeometryAndReadsOnlyDirtyVisibleFrames() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val ink = 0xff336699.toInt()
        val window = 1000L
        val origin = SystemClock.elapsedRealtime() - 100L
        val frame = InjectCpuChartFrame(origin, listOf(
            InjectCpuChartSeries("cpu", listOf(InjectCpuChartSpan(origin - 1000, origin - 500,
                origin + 100, .25f, .5f, .75f))),
            InjectCpuChartSeries("cpu1", listOf(InjectCpuChartSpan(origin - 500, origin,
                origin + 100, .75f, .75f, .25f))),
        ))
        var reads = 0
        val graph = InjectCpuGraph(activity, ink, window, false) { reads++; frame }
        fun layout(width: Int) {
            graph.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY))
            graph.layout(0, 0, width, 80)
        }
        fun render(): Bitmap = Bitmap.createBitmap(graph.width, graph.height, Bitmap.Config.ARGB_8888).also {
            graph.draw(Canvas(it))
        }
        try {
            activity.setContentView(graph)
            graph.begin(false)
            assertEquals(View.GONE, graph.visibility)
            graph.publish(linkedMapOf("cpu" to .75f, "cpu1" to .25f), true)
            layout(200)
            assertTrue(graph.isShown)
            assertEquals("Total CPU usage 75%, CPU 1 25%", graph.contentDescription)
            assertEquals(0, reads)
            val actual = render()
            val expected = Bitmap.createBitmap(200, 80, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(expected)
                val paths = linkedMapOf(
                    "cpu1" to Path().apply {
                        moveTo(-100f, 20f); cubicTo(-100f + 100f / 3f, 20f, -100f / 3f, 20f, 0f, 60f)
                        lineTo(20f, 60f)
                    },
                    "cpu" to Path().apply {
                        moveTo(-200f, 60f); cubicTo(-200f + 100f / 3f, 60f, -100f - 100f / 3f, 40f, -100f, 20f)
                        lineTo(20f, 20f)
                    },
                )
                val painter = InjectPathChartPainter(ink, activity.resources.displayMetrics.density)
                painter.drawGrid(canvas, 200, 80)
                painter.drawPaths(canvas, 200, 80, paths,
                    200 * (1f - (SystemClock.elapsedRealtime() - origin).toFloat() / window)) { it == "cpu" }
                assertTrue("Exact original span geometry and aggregate-on-top order", expected.sameAs(actual))
            } finally { actual.recycle(); expected.recycle() }
            assertEquals(1, reads)
            render().recycle()
            assertEquals(1, reads)
            graph.visibility = View.GONE
            graph.publish(emptyMap(), false)
            assertEquals(1, reads)
            graph.publish(mapOf("cpu" to .5f), true)
            layout(180)
            render().recycle()
            assertEquals(2, reads)
            assertEquals("Total CPU usage 50%", graph.contentDescription)
            graph.interrupt()
            render().recycle()
            assertEquals(2, reads)
            assertNull(graph.contentDescription)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, graph.importantForAccessibility)
        } finally { controller.pause().stop().destroy() }
    }
}
