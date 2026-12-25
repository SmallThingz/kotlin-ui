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

    private fun View.applyLinks(forward: Int, before: Int, after: Int) {
        if (nextFocusForwardId != forward) nextFocusForwardId = forward
        if (accessibilityTraversalBefore != before) accessibilityTraversalBefore = before
        if (accessibilityTraversalAfter != after) accessibilityTraversalAfter = after
    }

    fun bind(declared: List<View>) {
        val attached = IdentityHashMap<View, Boolean>(declared.size)
        for (view in declared) require(attached.put(view, false) == null) { "Home logical nodes must be unique" }

        val visible = ArrayList<View>(declared.size)
        for (view in declared) {
            if (!descendant(view, requireVisible = false)) {
                attached.remove(view)
                continue
            }
            if (view.id == View.NO_ID) view.id = View.generateViewId()
            originals.getOrPut(view) { Links(view.nextFocusForwardId,
                view.accessibilityTraversalBefore, view.accessibilityTraversalAfter) }
            if (descendant(view, requireVisible = true)) {
                attached[view] = true
                visible.add(view)
            }
        }
        // Include retiring IDs until every endpoint has been resolved.
        val ownedIds = originals.keys.mapTo(HashSet()) { it.id }
        fun outward(id: Int) = if (id in ownedIds) View.NO_ID else id

        var nextKeyboard: View? = null
        for (i in visible.indices.reversed()) {
            val view = visible[i]
            val links = originals.getValue(view)
            val eligible = view.isEnabled && view.isFocusable
            view.applyLinks(if (eligible) nextKeyboard?.id ?: outward(links.forward) else View.NO_ID,
                visible.getOrNull(i + 1)?.id ?: outward(links.before),
                visible.getOrNull(i - 1)?.id ?: outward(links.after))
            if (eligible) nextKeyboard = view
        }
        val entries = originals.entries.iterator()
        while (entries.hasNext()) {
            val (view, links) = entries.next()
            when (attached[view]) {
                true -> Unit
                false -> view.applyLinks(View.NO_ID, links.before, links.after)
                null -> {
                    view.applyLinks(outward(links.forward), outward(links.before), outward(links.after))
                    entries.remove()
                }
            }
        }
    }

    fun clear() {
        originals.forEach { (view, links) -> view.applyLinks(links.forward, links.before, links.after) }
        originals.clear()
    }
}
