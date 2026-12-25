package smallthingz.ui.email

import android.view.View
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import smallthingz.ui.common.ControlTheme
import smallthingz.ui.common.DropdownContent
import smallthingz.ui.components.NativeAnchoredDropdown
import smallthingz.ui.components.NativeDropdownChoicePresentation

/** Presents existing Mail anchors through the shared explicit choice dropdown. */
internal class MailChoiceDropdown(
    private val anchor: View,
    private val onVisibilityChanged: (Boolean) -> Unit = {},
) : AutoCloseable {
    private var dropdown: NativeAnchoredDropdown? = null
    val isShowing: Boolean get() = dropdown?.isShowing == true

    fun <T> show(
        content: DropdownContent<T>,
        presentation: NativeDropdownChoicePresentation<T>,
        showSelectionMark: Boolean = true,
        onTerminal: () -> Unit = {},
        onSelected: (T) -> Unit,
    ) {
        close()
        val host = anchor.rootView.findViewById<FrameLayout>(android.R.id.content)
        if (host == null || !admitsInput()) {
            onTerminal()
            return
        }
        val context = anchor.context
        val control = NativeAnchoredDropdown.forChoiceAnchor(context, host,
            ControlTheme.resolve(context, context.reverbUiEnvironment().darkTheme).withColorScheme(context.nativeColorScheme()))
        dropdown = control
        fun retire() {
            if (dropdown === control) {
                dropdown = null
                onTerminal()
                onVisibilityChanged(false)
            }
        }
        val start = content.options.indexOf(content.selected)
        val choices = if (start > 0) content.copy(options = content.options.drop(start) + content.options.take(start)) else content
        val opened = control.openChoices(anchor, choices, presentation, showSelectionMark, onTerminal = ::retire) {
            if (dropdown === control && admitsInput()) onSelected(it)
        }
        if (!opened) retire() else if (dropdown === control) onVisibilityChanged(true)
    }

    fun admitsInput(): Boolean = anchor.isAttachedToWindow && anchor.isShown && anchor.hasWindowFocus() &&
        anchor.findViewTreeLifecycleOwner()?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != false

    fun refresh() = dropdown?.refreshOptionContent()

    override fun close() {
        val current = dropdown ?: return
        dropdown = null
        try { current.close() } finally { onVisibilityChanged(false) }
    }
}
