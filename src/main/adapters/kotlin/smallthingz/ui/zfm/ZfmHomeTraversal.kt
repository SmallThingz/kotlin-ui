package smallthingz.ui.zfm

import android.view.View
import android.view.ViewGroup
import java.util.IdentityHashMap

/** Opt-in logical Home order. Framework focus search still owns movement and outward traversal. */
internal class ZfmHomeTraversal(private val boundary: ViewGroup) {
    private data class Links(val forward: Int, val before: Int, val after: Int)
    private val originals = IdentityHashMap<View, Links>()

    private fun descendant(view: View, requireVisible: Boolean): Boolean {
        var current: View? = view
        while (current != null && current !== boundary) {
            if (requireVisible && current.visibility != View.VISIBLE) return false
            current = current.parent as? View
        }
        return current === boundary && (!requireVisible || boundary.isShown)
    }

    fun bind(declared: List<View>) {
        require(declared.distinct().size == declared.size) { "Home logical nodes must be unique" }
        val attached = declared.filter { descendant(it, requireVisible = false) }
        val current = attached.filter { descendant(it, requireVisible = true) }
        // Restore before rebuilding, including sources that became hidden, disabled or retired.
        // Otherwise an old inverse nextFocusForward link can compete with the current predecessor.
        for ((view, links) in originals) {
            view.nextFocusForwardId = links.forward
            view.accessibilityTraversalBefore = links.before
            view.accessibilityTraversalAfter = links.after
        }
        val previous = originals.keys.toList()
        for (view in attached) {
            if (view.id == View.NO_ID) view.id = View.generateViewId()
            if (!originals.containsKey(view)) originals[view] = Links(view.nextFocusForwardId,
                view.accessibilityTraversalBefore, view.accessibilityTraversalAfter)
        }
        val ownedIds = (previous + attached).map { it.id }.toSet()
        fun outward(id: Int) = if (id in ownedIds) View.NO_ID else id
        val keyboard = current.filter { it.isEnabled && it.isFocusable }
        for (view in previous + attached) {
            if (view !in keyboard) view.nextFocusForwardId =
                if (view in attached) View.NO_ID else outward(originals.getValue(view).forward)
        }
        keyboard.forEachIndexed { index, view ->
            view.nextFocusForwardId = keyboard.getOrNull(index + 1)?.id
                ?: outward(originals.getValue(view).forward)
        }
        // Disabled actions remain semantic nodes. Only visibility/retirement removes them
        // from this order; keyboard eligibility must not hide their accessible explanation.
        current.forEachIndexed { index, view ->
            val links = originals.getValue(view)
            view.accessibilityTraversalBefore = current.getOrNull(index + 1)?.id ?: outward(links.before)
            view.accessibilityTraversalAfter = current.getOrNull(index - 1)?.id ?: outward(links.after)
        }
        for (view in previous) if (view !in attached) {
            val links = originals.getValue(view)
            view.accessibilityTraversalBefore = outward(links.before)
            view.accessibilityTraversalAfter = outward(links.after)
            originals.remove(view)
        }
    }

    fun clear() {
        originals.forEach { (view, links) ->
            view.nextFocusForwardId = links.forward
            view.accessibilityTraversalBefore = links.before
            view.accessibilityTraversalAfter = links.after
        }
        originals.clear()
    }
}
