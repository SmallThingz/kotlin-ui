package smallthingz.ui.email

import smallthingz.ui.R

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.os.Parcelable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.view.menu.MenuBuilder
import androidx.appcompat.view.menu.MenuItemImpl
import androidx.appcompat.view.menu.MenuPresenter
import androidx.appcompat.view.menu.MenuView
import androidx.appcompat.view.menu.SubMenuBuilder
import androidx.appcompat.widget.Toolbar
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.view.MenuItemCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import smallthingz.ui.components.NativeDecorativeIconView
import smallthingz.ui.components.NativeButtonTouchTarget
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeTopBarAction
import smallthingz.ui.controls.textSurfaceForeground
import smallthingz.ui.graphics.NoiseDrawable
import smallthingz.ui.components.NativeToolbarBackground
import smallthingz.ui.text.NativeTypographyRole
import smallthingz.ui.text.style.TextOverflow
import smallthingz.ui.text.view.ParagraphView
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Native toolbar presentation over AppCompat's retained navigation/menu model.
 * Existing MenuProviders still decide visibility, enabled state and command handling.
 */
/** A caller heading whose ink follows the toolbar's actual painted surface. */
interface ToolbarHeadingInk {
    fun setToolbarHeadingInk(color: Int)
}

/** A heading that can reclaim one inline action slot from its menu on narrow layouts. */
interface ToolbarHeadingSpace {
    val preferredHeadingWidthDp: Int
    val collapsibleActionId: Int
}

@Suppress("RestrictedApi")
class NativeMailToolbar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.toolbarStyle,
) : Toolbar(context, attrs, defStyleAttr), AutoCloseable {
    private var content: LinearLayout? = null
    private var navigationListener: OnClickListener? = null
    private var menuModel: Menu? = null
    private var popup: NativeMailMenu? = null
    private var lifecycle: Lifecycle? = null
    private var closed = false
    private var queued = false
    private var ui = context.reverbUiEnvironment()
    private var customTitle: CharSequence? = null
    private var customSubtitle: CharSequence? = null
    private var hasCustomHeading = false
    private var callerHeading: View? = null
    private var activeSearch: NativeSearchView? = null
    private var expandedSearchSurface: View? = null
    private var measuredExpandedOwner: View? = null
    private val buttons = linkedMapOf<Int, MenuAction>()
    private val textButtons = linkedMapOf<Int, NativeMaterialButtonView>()
    private val textTargets = linkedMapOf<Int, NativeButtonTouchTarget>()
    private val actionViews = linkedMapOf<Int, View>()
    private var collapsedHeadingAction = View.NO_ID
    private var mailboxActions = emptyList<Int>()
    private var mailboxInlineCapacity = -1

    /** Mailbox-only native allocation. AppCompat's screen-width heuristics do not
     * know our retained native heading or its actual measured toolbar width. */
    fun setMailboxActions(searchId: Int? = null, sortId: Int? = null) {
        val next = listOfNotNull(searchId, sortId).distinct()
        if (mailboxActions == next) return
        mailboxActions = next
        mailboxInlineCapacity = -1
        hideOverflowMenu()
        scheduleRefresh()
    }
    private var presentedIds = emptySet<Int>()
    private var presentedActionOrder = emptyList<Int>()
    private val titleLabel = label(NativeTypographyRole.TITLE_LARGE)
    private val subtitleLabel = label(NativeTypographyRole.TITLE_MEDIUM)
    private val folderChevron = NativeDecorativeIconView(context,
        requireNotNull(ContextCompat.getDrawable(context, R.drawable.ic_expand_more)), ui.colors.ink).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.GONE
    }
    private val titleRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        addView(titleLabel, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f))
        val size = (24f * ui.textDensity.density).roundToInt()
        addView(folderChevron, LinearLayout.LayoutParams(size, size))
    }
    private val heading = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(titleRow, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(subtitleLabel)
    }
    private val headingHost = FrameLayout(context).apply {
        addView(heading, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
            android.view.Gravity.CENTER_VERTICAL))
    }
    private val headingFeedback by lazy {
        val value = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true) && value.resourceId != 0)
            ContextCompat.getDrawable(context, value.resourceId) else null
    }
    internal val navigationAnchor: View get() = navigation
    internal val accountAccessibilityAnchor: View get() = navigation.accessibilityAction
    internal val folderAnchor: View get() = headingHost
    private var folderClick: (() -> Unit)? = null

    fun setFolderClickListener(listener: (() -> Unit)?) {
        folderClick = listener
        bindHeading()
        bindNavigation()
    }

    private val navigation = action()
    private val navigationHost = FrameLayout(context).apply { addView(navigation) }
    private var navigationAvatar: View? = null

    internal fun setNavigationAvatar(avatar: View?) {
        if (avatar === navigationAvatar) return
        navigationAvatar?.let(navigationHost::removeView)
        navigationAvatar = avatar
        avatar?.let {
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            it.scaleX = 0.67f
            it.scaleY = 0.67f
            navigationHost.addView(it, FrameLayout.LayoutParams(it.layoutParams.width, it.layoutParams.height,
                android.view.Gravity.CENTER))
        }
        bindNavigation()
    }

    private val overflow = action()
    private val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val actionsHost = FrameLayout(context).apply { addView(actions) }
    private val expandedBack = action()
    private val backdrop = NativeToolbarBackground(this, ui.appearance.toolbars,
        ui.colors) {
        publishHeadingInk()
        titleLabel.invalidate()
        subtitleLabel.invalidate()
    }
    private val refresh = Runnable {
        queued = false
        if (!closed) refreshMenu()
    }
    private val lifecycleObserver = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_STOP) cancelPendingNativeInput()
        if (event == Lifecycle.Event.ON_DESTROY) close()
    }
    private val menuObserver = object : MenuPresenter {
        override fun initForMenu(context: Context, menu: MenuBuilder) = Unit
        override fun getMenuView(root: ViewGroup): MenuView? = null
        override fun updateMenuView(cleared: Boolean) = scheduleRefresh()
        override fun setCallback(callback: MenuPresenter.Callback?) = Unit
        override fun onSubMenuSelected(subMenu: SubMenuBuilder): Boolean = false
        override fun onCloseMenu(menu: MenuBuilder, allMenusAreClosing: Boolean) { hideOverflowMenu() }
        override fun flagActionItems(): Boolean = false
        override fun expandItemActionView(menu: MenuBuilder, item: MenuItemImpl): Boolean {
            scheduleRefresh()
            return false
        }
        override fun collapseItemActionView(menu: MenuBuilder, item: MenuItemImpl): Boolean {
            scheduleRefresh()
            return false
        }
        override fun getId(): Int = 0
        override fun onSaveInstanceState(): Parcelable? = null
        override fun onRestoreInstanceState(state: Parcelable) = Unit
    }

    init {
        setContentInsetsAbsolute(0, 0)
        setContentInsetsRelative(0, 0)
        setTitleMargin(0, 0, 0, 0)
        content = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(navigationHost)
            addView(headingHost, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(actionsHost)
        }.also {
            super.addView(it, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        bindMenu(super.getMenu())
        rebindEnvironment()
    }

    private fun toolbarStyle() = ui.appearance.toolbars.copy(centeredHeightDp = run {
        val value = TypedValue()
        if (context.theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, value, true))
            TypedValue.complexToDimension(value.data, resources.displayMetrics) / ui.textDensity.density
        else 64f
    })

    private fun label(role: NativeTypographyRole) = ParagraphView(context, ui.appearance.typography[role],
        ui.textDensity, ui.fontResolver, ui.colors.ink).apply {
        setTextLayout(softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    private fun action() = NativeTopBarAction(context, ui.textDensity.density, { this }, "",
        selectionWrapper = true, sharedSurface = true, rolePresent = true, initialTint = ui.colors.ink,
        actionStyle = ui.appearance.toolbars.action)

    private fun publishHeadingInk() {
        val target = callerHeading as? ToolbarHeadingInk ?: return
        val surface = (background as? NoiseDrawable)?.paintedTextSurface ?: 0L
        target.setToolbarHeadingInk(textSurfaceForeground(surface, ui.appearance.toolbars.contentColor(ui.colors)))
    }

    /** A retained caller-owned selector may replace the textual heading. This toolbar never closes it. */
    fun setHeadingView(view: View?) {
        if (callerHeading === view) return
        callerHeading?.let { if (it.parent === headingHost) headingHost.removeView(it) }
        callerHeading = view
        view?.let { (it.parent as? ViewGroup)?.removeView(it); headingHost.addView(it) }
        publishHeadingInk()
        bindHeading()
        requestLayout()
    }

    fun clearHeadingView(owner: View) {
        if (callerHeading === owner) setHeadingView(null)
    }

    internal fun allowTitleWrapping() {
        titleLabel.setTextLayout(softWrap = true)
    }

    fun setHeading(title: CharSequence?, subtitle: CharSequence? = null) {
        hasCustomHeading = true
        customTitle = title
        customSubtitle = subtitle
        bindHeading()
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        val headings = (0 until childCount).map(::getChildAt)
            .filter { it !== content && it.tag == "native-toolbar-heading" }
        check(headings.size <= 1) { "A native toolbar can have only one custom heading" }
        headings.firstOrNull()?.let(::setHeadingView)
        hideModelRenderers()
    }

    fun bindMenu(menu: Menu) {
        if (closed) return
        if (menuModel !== menu) {
            (menuModel as? MenuBuilder)?.removeMenuPresenter(menuObserver)
            hideOverflowMenu()
            menuModel = menu
            (menu as? MenuBuilder)?.addMenuPresenter(menuObserver, context)
        }
        scheduleRefresh()
    }

    private fun scheduleRefresh() {
        if (closed || content == null || queued) return
        queued = true
        post(refresh)
    }

    private fun admitted() = !closed && isAttachedToWindow && isShown && hasWindowFocus() &&
        windowVisibility == View.VISIBLE && lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) != false

    private fun visibleItems(menu: Menu): List<MenuItem> =
        (0 until menu.size()).map(menu::getItem).filter { it.isVisible }

    private fun allocatedItems(model: Menu, visible: List<MenuItem>): List<MenuItem> {
        val allocated = if (mailboxActions.isNotEmpty()) {
            // Search precedes Sort, Settings remains in the distinct overflow.
            // At genuinely narrow widths spill the later action first; do not
            // duplicate inline items in the overflow's retained exclusion set.
            mailboxActions.mapNotNull { id -> visible.firstOrNull { it.itemId == id } }
        } else (model as? MenuBuilder)?.actionItems?.filter { it.isVisible } ?: visible.filter { it.icon != null }
        val eligible = allocated.filter { it.itemId != collapsedHeadingAction && (it.actionView == null || it.actionView is NativeSearchView) }
        // A hidden or unsupported Search must not consume Sort's only slot.
        return if (mailboxActions.isEmpty()) eligible else eligible.take(mailboxInlineCapacity.coerceAtLeast(0))
    }

    /** AppCompat may also mutate an existing item before its posted presentation catches up. */
    private class RenderedCommand(item: MenuItem, private val actionOrder: List<Int>) {
        private val id = item.itemId
        private val group = item.groupId
        private val order = item.order
        private val title = item.title?.toString()
        private val description = MenuItemCompat.getContentDescription(item)?.toString()
        private val enabled = item.isEnabled
        private val checkable = item.isCheckable
        private val checked = item.isChecked
        private val submenu = item.hasSubMenu()
        private val icon = item.icon
        private val iconState = icon?.constantState

        fun matches(item: MenuItem, allocated: List<Int>): Boolean {
            val liveIcon = item.icon ?: return false
            return item.isVisible && item.actionView == null && !item.isActionViewExpanded &&
                item.itemId == id && item.groupId == group && item.order == order &&
                item.title?.toString() == title && MenuItemCompat.getContentDescription(item)?.toString() == description &&
                item.isEnabled == enabled && item.isCheckable == checkable && item.isChecked == checked &&
                item.hasSubMenu() == submenu && (liveIcon === icon || (iconState != null && liveIcon.constantState === iconState)) &&
                allocated == actionOrder
        }
    }

    private inner class MenuAction : NativeTopBarAction(
        this@NativeMailToolbar.context, ui.textDensity.density, { this@NativeMailToolbar }, "",
        selectionWrapper = true, sharedSurface = true, rolePresent = true, initialTint = ui.colors.ink,
        actionStyle = ui.appearance.toolbars.action,
    ) {
        private var owner: MenuItem? = null
        private var ownerMenu: Menu? = null
        private var rendered: RenderedCommand? = null
        private var rejectGesture = false

        fun bindOwner(item: MenuItem) {
            if (owner !== item || ownerMenu !== menuModel || rendered?.matches(item, presentedActionOrder) != true) {
                cancelInput()
            }
            owner = item
            ownerMenu = menuModel
            rendered = RenderedCommand(item, presentedActionOrder)
            bindAction(ui.textDensity.density, item.isEnabled, ui.colors.ink, ui.colors.ink) {
                val model = menuModel
                if (admitted() && model != null && model === ownerMenu && model.findItem(item.itemId) === item &&
                    matchesPresentation(model, item)
                ) {
                    if (item.hasSubMenu()) showSubMenu(this, item)
                    else model.performIdentifierAction(item.itemId, 0)
                }
            }
        }

        private fun matchesPresentation(model: Menu, item: MenuItem): Boolean =
            item.isEnabled && rendered?.matches(item, allocatedItems(model, visibleItems(model)).map { it.itemId }) == true

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) rejectGesture = !admitFreshDown()
            return rejectGesture || super.dispatchTouchEvent(event)
        }

        private fun admitFreshDown(): Boolean {
            val model = menuModel ?: return false
            if (model !== ownerMenu) return false
            val live = model.findItem(id) ?: return false
            if (!matchesPresentation(model, live)) return false
            // Only a fresh press can adopt an equivalent replacement in this same menu.
            if (owner !== live) bindOwner(live)
            return true
        }
    }

    private fun glyph(button: NativeTopBarAction, drawable: Drawable?, activeAccountIcon: Boolean = false) {
        val glyph = drawable?.let { it.constantState?.newDrawable()?.mutate() ?: it.mutate() }
        var appliedTint = ui.colors.ink
        glyph?.setTint(appliedTint)
        button.iconPainter = if (glyph == null) null else { canvas, bounds, sampledTint ->
            // Home selects an account immediately. Its icon should paint at full toolbar contrast
            // even when navigation was initially bound before AppCompat supplied its listener.
            val tint = if (activeAccountIcon) {
                val surface = (background as? NoiseDrawable)?.paintedTextSurface ?: 0L
                textSurfaceForeground(surface, ui.appearance.toolbars.contentColor(ui.colors))
            } else sampledTint
            // DrawerArrowDrawable expects a local origin; the native action supplies an inset glyph rectangle.
            glyph.layoutDirection = button.visual.layoutDirection
            glyph.setBounds(0, 0, bounds.width(), bounds.height())
            if (appliedTint != tint) { appliedTint = tint; glyph.setTint(tint) }
            val save = canvas.save()
            try {
                canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
                glyph.draw(canvas)
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }

    private fun describe(button: NativeTopBarAction, description: CharSequence?) {
        val text = description?.toString().orEmpty()
        button.setDescription(text)
        TooltipCompat.setTooltipText(button.accessibilityAction, text)
    }

    private fun refreshMenu() {
        if (closed || content == null) return
        val model = menuModel ?: return
        val expandedModel = expandedItem()
        val expandedSearch = expandedModel?.actionView as? NativeSearchView
        if (expandedSearch?.isIconified == true) {
            if (expandedModel.collapseActionView()) {
                scheduleRefresh()
                return
            }
            expandedSearch.isIconified = false
        }
        val visible = visibleItems(model)
        val allocated = allocatedItems(model, visible)
        presentedActionOrder = allocated.map { it.itemId }
        val nativeSearch = allocated.filterNot { it.isActionViewExpanded }.mapNotNull { it.actionView as? NativeSearchView }
            .firstOrNull { !it.isIconified }
        activeSearch = nativeSearch
        val ids = presentedActionOrder.toSet() + listOfNotNull(expandedModel?.itemId)
        // The open popup retains the exclusions it received at creation.
        if (mailboxActions.isNotEmpty() && presentedIds != ids) hideOverflowMenu()
        presentedIds = ids
        buttons.keys.filter { it !in ids }.toList().forEach {
            buttons.remove(it)?.cancelInput()
        }
        textButtons.keys.filter { it !in ids }.toList().forEach {
            textButtons.remove(it)?.close()
            textTargets.remove(it)
        }
        actionViews.keys.filter { it !in ids }.toList().forEach {
            (actionViews.remove(it) as? NativeSearchView)?.let { search ->
                search.onStateChanged = null
                search.onExpandRequested = null
                search.cancelNativeInput()
                (search.presentation.parent as? ViewGroup)?.removeView(search.presentation)
            }
        }
        val desired = mutableListOf<View>()
        for (item in allocated) {
            val actionView = item.actionView
            if (actionView is NativeSearchView && !item.isActionViewExpanded) {
                retainSearch(item, actionView)
                actionView.bindEnabled(item.isEnabled)
                actionView.bindIcon(item.icon)
                val surface = actionView.presentation
                if (actionView === nativeSearch) {
                    if (surface.parent !== headingHost) {
                        (surface.parent as? ViewGroup)?.removeView(surface)
                        headingHost.addView(surface, FrameLayout.LayoutParams(
                            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                        actionView.postPendingEditorFocus()
                    }
                } else desired += surface
            } else if (!item.isActionViewExpanded && actionView == null && item.icon == null) {
                val button = textButtons.getOrPut(item.itemId) {
                    NativeMaterialButtonView(context, ui.appearance.buttons.neutralText,
                        ui.textDensity, ui.fontResolver, onClick = {})
                }
                button.id = item.itemId
                button.bindTypography(ui.textDensity, ui.fontResolver)
                button.bind(item.title?.toString().orEmpty(), item.isEnabled, ui.colors.buttonPalette) {
                    if (admitted() && menuModel?.findItem(item.itemId) === item && item.isVisible && item.isEnabled) {
                        if (item.hasSubMenu()) showSubMenu(button, item)
                        else menuModel?.performIdentifierAction(item.itemId, 0)
                    }
                }
                desired += textTargets.getOrPut(item.itemId) { NativeButtonTouchTarget(button) }
            } else if (!item.isActionViewExpanded && actionView == null) {
                val button = buttons.getOrPut(item.itemId) { MenuAction() }
                button.id = item.itemId
                button.bindStyle(ui.appearance.toolbars.action)
                glyph(button, item.icon)
                describe(button, MenuItemCompat.getContentDescription(item) ?: item.title)
                button.accessibilityAction.isSelected = item.isChecked
                button.bindOwner(item)
                desired += button
            }
        }
        if (expandedModel != null && expandedSearch != null) {
            retainSearch(expandedModel, expandedSearch)
            expandedSearch.bindEnabled(expandedModel.isEnabled)
        }
        bindOverflow(model, visible.any { it.itemId !in ids }, desired)
        reconcileActions(desired)
        actions.visibility = if (nativeSearch == null) View.VISIBLE else View.GONE
        bindHeading()
        popup?.rebind()
        hideModelRenderers()
        requestLayout()
    }

    private fun bindOverflow(model: Menu, visible: Boolean, desired: MutableList<View>) {
        val trailingCommand = when {
            model.findItem(R.id.home_settings) != null -> R.id.home_settings
            model.findItem(R.id.select_all) != null -> R.id.select_all
            else -> View.NO_ID
        }
        val description = when (trailingCommand) {
            R.id.home_settings -> R.string.mailbox_actions_title
            R.id.select_all -> R.string.selected_message_actions_title
            else -> androidx.appcompat.R.string.abc_action_menu_overflow_description
        }
        // The actual sort action owns the filter-list glyph. Overflow is
        // a distinct three-dot menu in both mailbox and selection modes.
        val icon = overflowIcon ?: ContextCompat.getDrawable(context, androidx.appcompat.R.drawable.abc_ic_menu_overflow_material)
        overflow.bindStyle(ui.appearance.toolbars.action)
        glyph(overflow, icon)
        describe(overflow, context.getString(description))
        overflow.visibility = if (visible) View.VISIBLE else View.GONE
        overflow.bindAction(ui.textDensity.density, visible, ui.colors.ink, ui.colors.ink) { showOverflowMenu() }
        if (visible) {
            // Settings and Select All share the list's trailing command position.
            val index = desired.indexOfFirst { trailingCommand != View.NO_ID && it.id == trailingCommand }
            desired.add(if (index < 0) desired.size else index, overflow)
        }
    }

    private fun retainSearch(item: MenuItem, search: NativeSearchView) {
        val former = actionViews.put(item.itemId, search) as? NativeSearchView
        if (former != null && former !== search) {
            former.onStateChanged = null
            former.onExpandRequested = null
            former.cancelNativeInput()
            (former.presentation.parent as? ViewGroup)?.removeView(former.presentation)
        }
        val collapsible = item is MenuItemImpl && item.hasCollapsibleActionView()
        search.bindBackAction(collapsible)
        search.onExpandRequested = {
            if (admitted() && menuModel?.findItem(item.itemId) === item && item.isVisible && item.isEnabled) {
                if (collapsible) item.expandActionView() else search.isIconified = false
            }
        }
        search.onStateChanged = ::scheduleRefresh
    }

    private fun reconcileActions(desired: List<View>) {
        // Do not detach unchanged native surfaces: detachment cancels active input and IME focus.
        for (index in actions.childCount - 1 downTo 0) {
            if (actions.getChildAt(index) !in desired) actions.removeViewAt(index)
        }
        desired.forEachIndexed { index, view ->
            if (view.parent !== actions) {
                (view.parent as? ViewGroup)?.removeView(view)
                actions.addView(view, index, LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            } else if (actions.indexOfChild(view) != index) {
                actions.removeView(view)
                actions.addView(view, index)
            }
        }
    }

    private fun showSubMenu(anchor: View, item: MenuItem) {
        // Open the root menu with the existing parent item so all later leaf clicks can be
        // revalidated against the live root model, even if a menu is replaced while open.
        val model = menuModel ?: return
        hideOverflowMenu()
        popup = NativeMailMenu(anchor, model, initialSubmenu = item).also { it.show() }
    }

    private fun bindHeading() {
        if (content == null) return
        val titleText = if (hasCustomHeading) customTitle else title
        val subtitleText = if (hasCustomHeading) customSubtitle else subtitle
        val folderSelector = folderClick != null && callerHeading == null && activeSearch == null
        val titleString = titleText?.toString().orEmpty()
        titleLabel.setText(titleString)
        folderChevron.visibility = if (folderSelector && titleString.isNotEmpty()) View.VISIBLE else View.GONE
        headingHost.setOnClickListener(if (folderSelector) OnClickListener { if (admitted()) folderClick?.invoke() } else null)
        headingHost.isClickable = folderSelector
        headingHost.isFocusable = folderSelector
        headingHost.foreground = if (folderSelector) headingFeedback else null
        headingHost.minimumHeight = if (folderSelector) (48f * ui.textDensity.density).roundToInt() else 0
        headingHost.importantForAccessibility = if (folderSelector) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        heading.importantForAccessibility = if (folderSelector) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        headingHost.contentDescription = if (folderSelector) {
            listOfNotNull(titleText, subtitleText, context.getString(R.string.choose_folder_title))
                .filter { it.isNotBlank() }.joinToString(", ")
        } else null
        subtitleLabel.setText(subtitleText?.toString().orEmpty())
        subtitleLabel.visibility = if (subtitleText.isNullOrEmpty()) View.GONE else View.VISIBLE
        heading.visibility = if (callerHeading == null && activeSearch == null) View.VISIBLE else View.GONE
        callerHeading?.visibility = if (activeSearch == null) View.VISIBLE else View.GONE
        activeSearch?.presentation?.visibility = View.VISIBLE
    }

    private fun bindNavigation() {
        if (content == null) return
        val activeAccountIcon = folderClick != null && navigationAvatar == null &&
            navigationIcon != null && navigationListener != null
        val actionStyle = ui.appearance.toolbars.action
        navigation.bindStyle(if (activeAccountIcon) actionStyle.copy(glyphDp = 32f) else actionStyle)
        navigation.visibility = if (navigationIcon == null) View.GONE else View.VISIBLE
        glyph(navigation, navigationIcon.takeIf { navigationAvatar == null }, activeAccountIcon)
        describe(navigation, navigationContentDescription)
        navigation.bindAction(ui.textDensity.density, navigationIcon != null && navigationListener != null,
            ui.colors.ink, ui.colors.ink) {
            if (admitted()) navigationListener?.onClick(navigation)
        }
    }

    fun rebindEnvironment() {
        if (closed || content == null) return
        ui = context.reverbUiEnvironment()
        content?.minimumHeight = (toolbarStyle().centeredHeightDp * ui.textDensity.density).roundToInt()
        content?.setPaddingRelative((4 * ui.textDensity.density).roundToInt(), 0,
            (4 * ui.textDensity.density).roundToInt(), 0)
        heading.setPaddingRelative((8 * ui.textDensity.density).roundToInt(),
            (8 * ui.textDensity.density).roundToInt(), 0, (8 * ui.textDensity.density).roundToInt())
        backdrop.bind(ui.appearance.toolbars, ui.colors)
        publishHeadingInk()
        titleLabel.setTypography(ui.appearance.typography[NativeTypographyRole.TITLE_LARGE], ui.textDensity, ui.fontResolver)
        subtitleLabel.setTypography(ui.appearance.typography[NativeTypographyRole.TITLE_MEDIUM], ui.textDensity, ui.fontResolver)
        folderChevron.setColor(ui.colors.ink)
        titleLabel.animateTextColor(ui.colors.ink)
        subtitleLabel.animateTextColor(ui.colors.muted)
        actionViews.values.filterIsInstance<NativeSearchView>().forEach(NativeSearchView::rebindEnvironment)
        bindHeading()
        bindNavigation()
        scheduleRefresh()
    }

    override fun setTitle(title: CharSequence?) { super.setTitle(title); bindHeading() }
    override fun setSubtitle(subtitle: CharSequence?) { super.setSubtitle(subtitle); bindHeading() }
    override fun setNavigationIcon(icon: Drawable?) { super.setNavigationIcon(icon); bindNavigation() }
    override fun setNavigationContentDescription(description: CharSequence?) {
        super.setNavigationContentDescription(description); bindNavigation()
    }
    override fun setNavigationOnClickListener(listener: OnClickListener?) {
        navigationListener = listener
        super.setNavigationOnClickListener(listener)
        bindNavigation()
    }

    override fun canShowOverflowMenu(): Boolean = !closed && visibility == View.VISIBLE &&
        menuModel?.let { visibleItems(it).any { item -> item.itemId !in presentedIds } } == true
    override fun showOverflowMenu(): Boolean {
        if (!admitted() || !canShowOverflowMenu()) return false
        hideOverflowMenu()
        popup = NativeMailMenu(overflow, checkNotNull(menuModel), presentedIds).also { it.show() }
        return popup?.isShowing == true
    }
    override fun isOverflowMenuShowing(): Boolean = popup?.isShowing == true
    // AppCompat's pending query includes an already showing popup. Native opening is
    // synchronous, so there is no separate queued request to report.
    override fun isOverflowMenuShowPending(): Boolean = isOverflowMenuShowing()
    override fun hideOverflowMenu(): Boolean {
        val showing = isOverflowMenuShowing()
        popup?.close()
        popup = null
        return showing
    }
    override fun dismissPopupMenus() { hideOverflowMenu(); super.dismissPopupMenus() }

    private fun expandedItem(): MenuItem? {
        val model = menuModel ?: return null
        // In the toolbar's own AppCompat menu a presenter installs its expanded view before
        // MenuBuilder publishes the owner. Check both so synchronous expansion callbacks still work.
        if (model is MenuBuilder && model === super.getMenu() && !hasExpandedActionView() && model.expandedItem == null) {
            return null
        }
        // External menus and in-progress changes retain the top-level item semantics, including
        // a prepared menu hiding its active search while the owner keeps it expanded.
        for (index in 0 until model.size()) {
            val item = model.getItem(index)
            if (item.isActionViewExpanded) return item
        }
        return null
    }

    private fun hideModelRenderers() {
        val actionView = expandedItem()?.actionView
        val expanded = (actionView as? NativeSearchView)?.presentation ?: actionView
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            child.visibility = if ((child === content && expanded == null) || child === expanded ||
                (child === expandedBack && expanded != null)) View.VISIBLE else View.GONE
        }
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        if (content != null) scheduleRefresh()
    }

    override fun onViewRemoved(child: View) {
        super.onViewRemoved(child)
        if (child !== measuredExpandedOwner) return
        measuredExpandedOwner = null
        // AppCompat removes the expanded model synchronously and can expand again before layout.
        // Retire our direct children before its next expansion records hidden toolbar children.
        val surface = expandedSearchSurface
        expandedSearchSurface = null
        if (surface?.parent === this) super.removeView(surface)
        surface?.visibility = View.VISIBLE
        if (expandedBack.parent === this) super.removeView(expandedBack)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val native = content
        if (native == null) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
        hideModelRenderers()
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val innerWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val actionStyle = ui.appearance.toolbars.action
        val density = ui.textDensity.density
        val slot = (maxOf(actionStyle.sizeDp, actionStyle.minimumTargetDp) * density).roundToInt().coerceAtLeast(1)
        if (mailboxActions.isNotEmpty() && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            // Keep the 8dp inset and 24dp chevron fixed. Grow the remaining
            // title budget with large text before spending space on actions.
            val heading = mailboxHeadingWidth(density, resources.configuration.fontScale)
            val available = innerWidth - native.paddingLeft - native.paddingRight - heading
            // Reserve one overflow slot and the actual navigation slot, and
            // protect the weighted folder heading even in split-screen.
            val capacity = mailboxSlots(available, slot, navigationIcon != null, mailboxActions.size)
            if (mailboxInlineCapacity != capacity) {
                mailboxInlineCapacity = capacity
                hideOverflowMenu()
                refreshMenu()
            }
        }
        val priority = callerHeading as? ToolbarHeadingSpace
        val compactId = if (priority != null && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            // Reserve the existing navigation, optional inline action, and overflow slots.
            val slots = if (navigationIcon != null) 3 else 2
            val headingWidth = (priority.preferredHeadingWidthDp * ui.textDensity.density).roundToInt()
            if (innerWidth - native.paddingLeft - native.paddingRight < headingWidth + slots * slot)
                priority.collapsibleActionId else View.NO_ID
        } else View.NO_ID
        if (collapsedHeadingAction != compactId) {
            collapsedHeadingAction = compactId
            // A showing popup owns the exclusions from its opening presentation.
            hideOverflowMenu()
            refreshMenu()
        }
        val item = expandedItem()
        val actionView = item?.actionView
        measuredExpandedOwner = actionView?.takeIf { it.parent === this }
        val expanded = (actionView as? NativeSearchView)?.presentation ?: actionView
        expandedSearchSurface?.takeIf { it !== expanded }?.let {
            if (it.parent === this) super.removeView(it)
            expandedSearchSurface = null
        }
        if (actionView is NativeSearchView && actionView.parent === this && expanded != null) {
            if (expanded.parent !== this) {
                (expanded.parent as? ViewGroup)?.removeView(expanded)
                super.addView(expanded)
                actionView.postPendingEditorFocus()
            }
            expandedSearchSurface = expanded
            actionView.visibility = View.GONE
        }
        if (expanded != null && expanded.parent === this && item != null) {
            if (expandedBack.parent == null) super.addView(expandedBack)
            expandedBack.bindStyle(ui.appearance.toolbars.action)
            glyph(expandedBack, collapseIcon ?: ContextCompat.getDrawable(context, androidx.appcompat.R.drawable.abc_ic_ab_back_material))
            describe(expandedBack, collapseContentDescription ?: context.getString(androidx.appcompat.R.string.abc_action_bar_up_description))
            expandedBack.bindAction(ui.textDensity.density, true, ui.colors.ink, ui.colors.ink) {
                if (admitted() && expandedItem() === item) item.collapseActionView()
            }
            expandedBack.measure(MeasureSpec.makeMeasureSpec(innerWidth, MeasureSpec.AT_MOST), heightMeasureSpec)
            expanded.measure(MeasureSpec.makeMeasureSpec((innerWidth - expandedBack.measuredWidth).coerceAtLeast(0), MeasureSpec.EXACTLY),
                getChildMeasureSpec(heightMeasureSpec, paddingTop + paddingBottom, LayoutParams.WRAP_CONTENT))
            setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(max(native.minimumHeight, max(expanded.measuredHeight,
                expandedBack.measuredHeight)) + paddingTop + paddingBottom, heightMeasureSpec))
        } else {
            if (expandedBack.parent === this) super.removeView(expandedBack)
            native.measure(MeasureSpec.makeMeasureSpec((width - paddingLeft - paddingRight).coerceAtLeast(0), MeasureSpec.EXACTLY),
                getChildMeasureSpec(heightMeasureSpec, paddingTop + paddingBottom, LayoutParams.WRAP_CONTENT))
            setMeasuredDimension(resolveSize(width, widthMeasureSpec),
                resolveSize(native.measuredHeight + paddingTop + paddingBottom, heightMeasureSpec))
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val native = content
        if (native == null) { super.onLayout(changed, left, top, right, bottom); return }
        val actionView = expandedItem()?.actionView
        val expanded = (actionView as? NativeSearchView)?.presentation ?: actionView
        if (expanded != null && expanded.parent === this) {
            val backWidth = expandedBack.measuredWidth
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            val start = paddingLeft
            val end = width - paddingRight
            val innerHeight = height - paddingTop - paddingBottom
            val backTop = paddingTop + (innerHeight - expandedBack.measuredHeight) / 2
            val fieldTop = paddingTop + (innerHeight - expanded.measuredHeight) / 2
            expandedBack.layout(if (rtl) end - backWidth else start, backTop,
                if (rtl) end else start + backWidth, backTop + expandedBack.measuredHeight)
            expanded.layout(if (rtl) start else start + backWidth, fieldTop,
                if (rtl) end - backWidth else end, fieldTop + expanded.measuredHeight)
        } else native.layout(paddingLeft, paddingTop, width - paddingRight, paddingTop + native.measuredHeight)
    }

    fun cancelPendingNativeInput() {
        if (content == null) return
        navigation.cancelInput()
        overflow.cancelInput()
        expandedBack.cancelInput()
        buttons.values.forEach { it.cancelInput() }
        textButtons.values.forEach { it.cancelInput() }
        actionViews.values.filterIsInstance<NativeSearchView>().forEach { it.cancelNativeInput() }
        hideOverflowMenu()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (closed) return
        val owner = findViewTreeLifecycleOwner()?.lifecycle
        if (lifecycle !== owner) {
            lifecycle?.removeObserver(lifecycleObserver)
            lifecycle = owner
            owner?.addObserver(lifecycleObserver)
        }
        rebindEnvironment()
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        cancelPendingNativeInput()
        rebindEnvironment()
    }
    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (!focused && content != null) {
            navigation.cancelInput(); overflow.cancelInput(); expandedBack.cancelInput()
            buttons.values.forEach { it.cancelInput() }
            textButtons.values.forEach { it.cancelInput() }
            actionViews.values.filterIsInstance<NativeSearchView>().forEach { it.cancelNativeInput() }
        }
    }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (content != null && !isShown) cancelPendingNativeInput()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (content != null && visibility != View.VISIBLE) cancelPendingNativeInput()
    }
    override fun onDetachedFromWindow() {
        cancelPendingNativeInput()
        removeCallbacks(refresh)
        queued = false
        lifecycle?.removeObserver(lifecycleObserver)
        lifecycle = null
        super.onDetachedFromWindow()
    }
    override fun close() {
        if (closed) return
        cancelPendingNativeInput()
        closed = true
        removeCallbacks(refresh)
        (menuModel as? MenuBuilder)?.removeMenuPresenter(menuObserver)
        lifecycle?.removeObserver(lifecycleObserver)
        lifecycle = null
        actionViews.values.filterIsInstance<NativeSearchView>().forEach {
            it.onStateChanged = null
            it.onExpandRequested = null
        }
        textButtons.values.forEach { it.close() }
        textButtons.clear()
        navigationListener = null
        menuModel = null
    }
}
