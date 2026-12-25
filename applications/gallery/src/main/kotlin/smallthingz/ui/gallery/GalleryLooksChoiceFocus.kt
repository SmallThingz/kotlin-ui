package smallthingz.ui.gallery

import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import smallthingz.ui.common.nativeBestDirectionalFocusCandidate
import smallthingz.ui.focus.FocusDirection
import smallthingz.ui.geometry.Rect as FocusRect

/** Gallery Looks opt-in: one sequential choice entry; individual native AX nodes stay intact.
 * The host delegates its focus-list, child-focus and key dispatch hooks. Activation belongs to
 * the existing choice, never to this policy. No posted focus request or selection callback.
 */
class GalleryLooksChoiceFocus(
    private val host: ViewGroup,
    private val choices: () -> List<Choice>,
    private val admitsInput: () -> Boolean,
) {
    data class Choice(val id: String, val view: View, val actions: View? = null)
    private data class Held(val key: Int, val device: Int, val downTime: Long)
    private var cursor: String? = null
    private var held: Held? = null

    /** Retire the cursor on source/input-epoch replacement, without moving current focus. */
    fun reset() { cursor = null; cancelKey() }
    fun cancelKey() { held = null }

    private fun eligible() = choices().filter {
        it.view.isEnabled && it.view.isFocusable && it.view.isShown && it.view.isAttachedToWindow
    }
    private fun contains(parent: View, child: View?): Boolean {
        var current = child
        while (current != null) {
            if (current === parent) return true
            current = current.parent as? View
        }
        return false
    }
    private fun entry(eligible: List<Choice>): Choice? =
        eligible.firstOrNull { it.id == cursor } ?: eligible.firstOrNull { it.view.isSelected } ?: eligible.firstOrNull()

    fun entryView(): View? = entry(eligible())?.view

    /** Filter only this host's contribution, only for sequential keyboard traversal. */
    fun filterFocusables(views: ArrayList<View>, start: Int, direction: Int) {
        if (direction != View.FOCUS_FORWARD && direction != View.FOCUS_BACKWARD) return
        val all = choices()
        val current = if (admitsInput()) entry(eligible()) else null
        for (index in views.lastIndex downTo start) {
            val view = views[index]
            val choice = all.firstOrNull { contains(it.view, view) } ?: continue
            if (choice.id != current?.id || view !== choice.view && view !== choice.actions) views.removeAt(index)
        }
    }

    fun childFocused(focused: View) {
        eligible().firstOrNull { contains(it.view, focused) }?.let { cursor = it.id }
    }

    private fun bounds(view: View): FocusRect {
        val rect = Rect(0, 0, view.width, view.height)
        host.offsetDescendantRectToMyCoords(view, rect)
        return FocusRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
    }

    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val navigation = event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END)
        if (!navigation) return false // Enter/Space/Menu/Shift-F10 keep the original native handlers.
        if (event.action == KeyEvent.ACTION_UP) {
            val own = held == Held(event.keyCode, event.deviceId, event.downTime)
            if (own) cancelKey()
            return own
        }
        if (event.action != KeyEvent.ACTION_DOWN || !event.hasNoModifiers() || event.isCanceled ||
            !admitsInput() || !host.isAttachedToWindow || !host.isShown || !host.hasWindowFocus()) {
            cancelKey(); return false
        }
        cancelKey()
        val eligible = eligible()
        val current = eligible.firstOrNull { contains(it.view, host.findFocus()) } ?: return false
        val index = eligible.indexOf(current)
        val target = when (event.keyCode) {
            KeyEvent.KEYCODE_MOVE_HOME -> eligible.first()
            KeyEvent.KEYCODE_MOVE_END -> eligible.last()
            else -> {
                val direction = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                    KeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                    KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                    else -> FocusDirection.Down
                }
                // Use common native geometry for wrapped rows. Vertical boundaries fall
                // through to native focus outside the catalog; only horizontal navigation wraps.
                nativeBestDirectionalFocusCandidate(eligible.filter { it !== current }, bounds(current.view), direction) {
                    bounds(it.view)
                } ?: run {
                    if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return false
                    val rtl = host.layoutDirection == View.LAYOUT_DIRECTION_RTL
                    val delta = if ((event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl) 1 else -1
                    eligible[(index + delta + eligible.size) % eligible.size]
                }
            }
        }
        if (!target.view.requestFocus()) return false
        cursor = target.id
        target.view.requestRectangleOnScreen(Rect(0, 0, target.view.width, target.view.height), true)
        held = Held(event.keyCode, event.deviceId, event.downTime)
        return true
    }
}
