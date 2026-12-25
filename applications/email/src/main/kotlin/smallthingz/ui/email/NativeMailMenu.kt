package smallthingz.ui.email

import smallthingz.ui.R

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Choreographer
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeMenuAction
import smallthingz.ui.components.NativeMenuActionRole
import smallthingz.ui.components.NativeMenuCheckState
import smallthingz.ui.components.NativeCheckableMenuIcons
import smallthingz.ui.components.NativePopupMenu
import smallthingz.ui.platform.AndroidUiFrameClock
import smallthingz.ui.scroll.NativeVerticalScrollState

/** Native presentation of the existing framework Menu; it never owns mail commands. */
class NativeMailMenu @JvmOverloads constructor(
    private val anchor: View,
    private val menu: Menu,
    private val excludedIds: Set<Int> = emptySet(),
    initialSubmenu: MenuItem? = null,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var popup: NativePopupMenu<MenuIcon?>? = null
    private var lifecycle: Lifecycle? = null
    private var focusObserver: ViewTreeObserver? = null
    private var anchorObserver: ViewTreeObserver? = null
    private var closed = false
    private var dismissing = false
    private val path = mutableListOf<MenuItem>().apply { initialSubmenu?.let(::add) }
    private val rootDepth = path.size
    private val ui by lazy(LazyThreadSafetyMode.NONE) { anchor.context.reverbUiEnvironment() }
    private var presentedColors: NativeColorScheme? = null
    private var presentedRows: List<MenuRow> = emptyList()
    private var presentedBack: String? = null

    // This popup is a direct WindowManager root. Its parent is assigned on registration,
    // before the first traversal attaches it, and cleared when the window is removed.
    val isShowing: Boolean get() = !closed && popup?.parent != null

    private val ownerEvents = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) {
            close()
        }
    }
    private val windowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (!focused) close()
    }
    private val anchorVisibility = ViewTreeObserver.OnGlobalLayoutListener {
        if (!anchor.isShown) close()
    }
    private val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = close()
    }

    private fun validPath(): Boolean = path.all {
        menu.findItem(it.itemId) === it && it.isVisible && it.isEnabled && it.hasSubMenu()
    }

    private fun visibleItems(): List<MenuItem> = buildList {
        val current = path.lastOrNull()?.subMenu ?: menu
        for (index in 0 until current.size()) {
            val item = current.getItem(index)
            if (item.isVisible && (path.isNotEmpty() || item.itemId !in excludedIds)) add(item)
        }
    }

    fun show() {
        if (closed || popup != null) return
        val owner = anchor.findViewTreeLifecycleOwner()?.lifecycle
        if (!anchor.isAttachedToWindow || !anchor.isShown || !validPath() || visibleItems().isEmpty() ||
            owner?.currentState?.isAtLeast(Lifecycle.State.STARTED) == false
        ) {
            close()
            return
        }
        val window = NativePopupMenu(
            anchor, ui.textDensity, ui.appearance.typography, ui.fontResolver,
            ui.colors, NativeVerticalScrollState(), AndroidUiFrameClock(Choreographer.getInstance()), scope,
            object : NativeCheckableMenuIcons<MenuIcon?> {
                override fun checkState(icon: MenuIcon?): NativeMenuCheckState? = icon?.checkState
                override val check = MenuIcon(
                    ContextCompat.getDrawable(anchor.context, R.drawable.native_menu_check),
                )
                override fun create(context: Context, icon: MenuIcon?, color: Int): View =
                    MenuIconView(context).also { it.bind(icon, color) }
                override fun bind(view: View, icon: MenuIcon?, color: Int) {
                    (view as MenuIconView).bind(icon, color)
                }
            },
            ui.appearance.modals.anchoredPanel,
            onDismissRequest = {
                if (!closed && !dismissing) {
                    dismissing = true
                    popup?.expanded(false)
                }
            },
            onTerminal = { close() },
        )
        popup = window
        presentedColors = ui.colors
        rebind()
        if (closed) return
        anchor.addOnAttachStateChangeListener(attachment)
        anchorObserver = anchor.viewTreeObserver.also { it.addOnGlobalLayoutListener(anchorVisibility) }
        lifecycle = owner
        lifecycle?.addObserver(ownerEvents)
        if (closed) return
        try {
            window.show()
            if (closed || popup !== window || window.parent == null) return
            focusObserver = window.viewTreeObserver.also { it.addOnWindowFocusChangeListener(windowFocus) }
        } catch (_: WindowManager.BadTokenException) {
            close()
        } catch (failure: Throwable) {
            try { close() } catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    /** Called after the Activity has prepared its authoritative visibility and enabled state. */
    fun rebind() {
        if (closed || dismissing) return
        val current = popup ?: return
        if (!validPath()) { close(); return }
        val rows = visibleItems().map { item ->
            MenuRow(item, item.title?.toString().orEmpty(), item.icon, item.isEnabled, item.isCheckable, item.isChecked)
        }
        if (rows.isEmpty()) {
            close()
            return
        }
        // A submenu opened directly from its toolbar action is the top of this popup.
        // Back is shown only when this popup itself navigated deeper.
        val back = if (path.size > rootDepth) path.last().title?.toString().orEmpty() else null
        val colors = anchor.context.nativeColorScheme()
        if (colors != presentedColors) {
            current.bindTheme(colors)
            presentedColors = colors
        }
        if (rows == presentedRows && back == presentedBack) return
        presentedRows = rows
        presentedBack = back
        current.bindActions(
            buildList {
                if (back != null) {
                    add(NativeMenuAction<MenuIcon?>(
                        label = back,
                        icon = MenuIcon(anchor.context.nativeBackIcon()),
                    ) {
                        if (!closed && !dismissing && popup?.hasWindowFocus() == true && validPath()) {
                            path.removeAt(path.lastIndex)
                            rebind()
                        }
                    })
                }
                rows.forEach { row ->
                    add(NativeMenuAction<MenuIcon?>(
                        label = row.label,
                        icon = MenuIcon(row.icon, if (row.checkable) NativeMenuCheckState(
                            checked = row.checked, exclusive = row.item.groupId == R.id.native_menu_single_choice,
                        ) else null),
                        role = if (row.item.groupId == R.id.native_menu_destructive)
                            NativeMenuActionRole.DESTRUCTIVE else NativeMenuActionRole.NORMAL,
                        enabled = row.enabled,
                    ) { admit(row.item) })
                }
            },
        )
    }

    private fun admit(boundItem: MenuItem) {
        if (closed || dismissing || !anchor.isAttachedToWindow || !anchor.isShown || popup?.hasWindowFocus() != true) return
        if (lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == false) return
        if (!validPath()) { close(); return }
        if (!boundItem.isEnabled || visibleItems().none { it === boundItem }) return
        if (boundItem.hasSubMenu()) {
            path.add(boundItem)
            rebind()
            return
        }
        close()
        // Dispatch only through the authoritative menu; screen owners retain admission and side effects.
        menu.performIdentifierAction(boundItem.itemId, 0)
    }

    private data class MenuRow(
        val item: MenuItem,
        val label: String,
        val icon: Drawable?,
        val enabled: Boolean,
        val checkable: Boolean,
        val checked: Boolean,
    )

    private data class MenuIcon(val drawable: Drawable?, val checkState: NativeMenuCheckState? = null)

    @SuppressLint("AppCompatCustomView")
    private class MenuIconView(context: Context) : ImageView(context) {
        init { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }

        fun bind(icon: MenuIcon?, color: Int) {
            setImageDrawable(icon?.drawable?.let { it.constantState?.newDrawable(resources)?.mutate() ?: it.mutate() })
            imageTintList = android.content.res.ColorStateList.valueOf(color)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        anchor.removeOnAttachStateChangeListener(attachment)
        anchorObserver?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(anchorVisibility)
        anchorObserver = null
        lifecycle?.removeObserver(ownerEvents)
        lifecycle = null
        focusObserver?.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(windowFocus)
        focusObserver = null
        val current = popup
        popup = null
        try { current?.close() } finally { scope.cancel() }
    }
}
