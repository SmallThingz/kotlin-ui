package smallthingz.ui.zfm

import android.content.Context
import android.view.View
import kotlinx.coroutines.CoroutineScope
import smallthingz.ui.components.NativeExpandableSettingsSectionLayout
import smallthingz.ui.components.NativeExpansionContent
import smallthingz.ui.components.NativeExpansionView

/** Keeps the Tools row and actions attached as the reveal follows the browsing direction. */
class ZfmHomeToolsLayout(
    context: Context,
    private val toggle: View,
    content: View,
    initiallyExpanded: Boolean,
    parentScope: CoroutineScope,
) : NativeExpandableSettingsSectionLayout(context), AutoCloseable {
    private var bottomFirst = true
    private var expanded = initiallyExpanded
    private val expansion = NativeExpansionView(context, initiallyExpanded, parentScope, alignBottom = true) {
        object : NativeExpansionContent {
            override val view = content
            override fun close() = Unit
        }
    }.apply { retainContentOnCollapse() }

    init {
        installExpansion(toggle, expansion)
    }

    fun bindDirection(bottomUp: Boolean) {
        if (bottomFirst == bottomUp) return
        bottomFirst = bottomUp
        requestLayout()
    }

    fun setExpanded(value: Boolean) {
        if (expanded == value) return
        expanded = value
        expansion.visible(value)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (!bottomFirst) {
            super.onLayout(changed, left, top, right, bottom)
            return
        }
        val revealWidth = expansion.measuredWidth
        val revealHeight = expansion.measuredHeight
        val revealLeft = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - revealWidth else 0
        expansion.layout(revealLeft, 0, revealLeft + revealWidth, revealHeight)
        toggle.layout(0, revealHeight, width, revealHeight + toggle.measuredHeight)
    }

    override fun close() = expansion.close()
}
