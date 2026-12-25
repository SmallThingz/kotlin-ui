package smallthingz.ui.zfm

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ZfmHomeTraversalHostTest {
    private class Node(context: Context) : View(context) {
        var writes = 0
        override fun setNextFocusForwardId(id: Int) { writes++; super.setNextFocusForwardId(id) }
        override fun setAccessibilityTraversalBefore(id: Int) { writes++; super.setAccessibilityTraversalBefore(id) }
        override fun setAccessibilityTraversalAfter(id: Int) { writes++; super.setAccessibilityTraversalAfter(id) }
        fun expect(f: Int, b: Int, a: Int) {
            check(nextFocusForwardId == f && accessibilityTraversalBefore == b && accessibilityTraversalAfter == a)
        }
    }

    @Test fun writesOnlyFinalDifferencesAndKeepsOriginalOwnership() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val ctx = controller.get()
            val root = FrameLayout(ctx)
            ctx.setContentView(root)
            val group = FrameLayout(ctx).also(root::addView)
            val a = Node(ctx).apply { id = 101; isFocusable = true }
            val b = Node(ctx).apply { isFocusable = true }
            val c = Node(ctx).apply { id = 103; isFocusable = true }
            root.addView(a); group.addView(b); root.addView(c)
            val no = View.NO_ID
            a.nextFocusForwardId = c.id
            a.accessibilityTraversalAfter = 201
            b.accessibilityTraversalBefore = a.id
            c.nextFocusForwardId = 202
            c.accessibilityTraversalBefore = 203
            val order = listOf(a, b, c)
            val traversal = ZfmHomeTraversal(root)
            fun bind(nodes: List<View>, changes: Int) {
                val old = order.sumOf { it.writes }
                traversal.bind(nodes)
                check(order.sumOf { it.writes } - old == changes)
            }
            bind(order, 6)
            check(a.id == 101 && b.id != no && c.id == 103)
            a.expect(b.id, b.id, 201); b.expect(c.id, c.id, a.id); c.expect(202, 203, b.id)
            bind(order, 0)
            a.accessibilityTraversalBefore = 204
            bind(order, 1)
            b.isEnabled = false
            bind(order, 2)
            a.expect(c.id, b.id, 201); b.expect(no, c.id, a.id)
            group.visibility = View.GONE
            bind(order, 4)
            a.expect(c.id, c.id, 201); b.expect(no, a.id, no); c.expect(202, 203, a.id)
            root.removeView(a)
            bind(order.reversed(), 3)
            a.expect(no, no, 201); c.expect(202, 203, no)
            group.visibility = View.VISIBLE
            b.isEnabled = true
            bind(order.reversed(), 3)
            c.expect(b.id, b.id, no); b.expect(no, a.id, c.id)
            check(runCatching { traversal.bind(listOf(a, a)) }.exceptionOrNull() is IllegalArgumentException)
            traversal.clear()
            b.expect(no, a.id, no); c.expect(202, 203, no); a.expect(no, no, 201)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
