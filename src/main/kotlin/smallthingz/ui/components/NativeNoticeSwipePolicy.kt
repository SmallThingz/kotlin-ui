package smallthingz.ui.components

import kotlin.math.abs

/** The horizontal axis owns a gesture only after slop; vertical movement and
 * long presses are never reclassified into a dismissal later in that press. */
internal enum class NativeNoticeSwipePhase {
    Idle, Pending, Dragging, Rejected;
    fun move(dx: Float, dy: Float, slop: Float, beforeLongPress: Boolean): NativeNoticeSwipePhase {
        if (this != Pending) return this
        if (!beforeLongPress || (abs(dy) > slop && abs(dy) >= abs(dx))) return Rejected
        return if (abs(dx) > slop && abs(dx) > abs(dy) * 1.25f) Dragging else this
    }
    fun dismiss(dx: Float, dy: Float, vx: Float, vy: Float,
                distance: Float, slop: Float, fling: Float): Boolean =
        this == Dragging && abs(dx) > abs(dy) * 1.25f &&
            (abs(dx) >= distance ||
                (abs(dx) >= slop * 2f && abs(vx) >= fling && abs(vx) > abs(vy) &&
                    ((vx > 0f) == (dx > 0f))))
}
