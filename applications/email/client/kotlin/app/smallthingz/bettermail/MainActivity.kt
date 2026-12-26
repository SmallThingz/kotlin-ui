package app.smallthingz.bettermail

import smallthingz.ui.email.NativeMailToolbar
import smallthingz.ui.email.NativeSearchView
import smallthingz.ui.email.NativeMessageItemView
import smallthingz.ui.email.MailAccountCounts
import smallthingz.ui.email.MessageListProjection
import smallthingz.ui.email.PassiveNoticeOwnership
import smallthingz.ui.R as MailUi
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import smallthingz.ui.common.ControlTheme
import smallthingz.ui.common.CredentialFieldGroup
import smallthingz.ui.common.CredentialFieldSpec
import smallthingz.ui.common.CredentialFieldState
import smallthingz.ui.common.CredentialKeyboard
import smallthingz.ui.components.NativeUiAppearance
import smallthingz.ui.components.NativeFloatingActionRecipe
import smallthingz.ui.components.NativeIndeterminateLinearProgress
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeSwipeDismissLayout
import smallthingz.ui.components.NativeTextRole
import smallthingz.ui.components.NativeTextField
import smallthingz.ui.components.NativeTextFieldStyle
import smallthingz.ui.components.NativeTextStyle
import smallthingz.ui.interaction.view.readCachedAnimatorDurationScale
import smallthingz.ui.platform.AndroidUiFrameClock
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density
import smallthingz.ui.components.NativeForeground
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.icons.MaterialRoundedIcon as Glyph
import smallthingz.ui.icons.MaterialRoundedIconDrawable
import com.google.android.material.color.DynamicColors

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }
internal fun JSONObject.label(key: String) = if (isNull(key)) "" else optString(key)

class MainActivity : AppCompatActivity() {
    internal val model by viewModels<MailModel>()
    internal val dark get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    internal val controls by lazy { ControlTheme.resolve(this, dark).withColorScheme(palette) }
    internal val palette by lazy { NativeUiAppearance.Default.resolveColorScheme(this, dark) }
    internal fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    internal fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    internal fun field(label: String, multiline: Boolean = false) = NativeTextField(this, palette.settingsControls,
        NativeTextFieldStyle(horizontalPaddingDp = 12f, textStyle = NativeTextStyle(16f), outlined = false)).apply {
        hint = label
        setSingleLine(!multiline)
        inputType = InputType.TYPE_CLASS_TEXT or if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        isSaveEnabled = false
    }
    internal fun glyph(icon: Glyph, color: Int = palette.onSurfaceVariant) = MaterialRoundedIconDrawable(icon, resources.displayMetrics.density, color)
    private val root by lazy { column() }
    internal val toolbar by lazy { NativeMailToolbar(this) }
    private val drawer by lazy { smallthingz.ui.email.NativeMailDrawer(toolbar) }
    private val progressSlot by lazy { FrameLayout(this) }
    private val progress by lazy {
        NativeIndeterminateLinearProgress(this, palette.primary, palette.secondaryContainer,
            resources.displayMetrics.density, AndroidUiFrameClock(android.view.Choreographer.getInstance()),
            lifecycleScope) { readCachedAnimatorDurationScale(this) }.also { NativeForeground.bindProgress(it, palette.pageControls) }
    }
    private val search by lazy { NativeSearchView(this).apply {
        queryHint = "Search this page"
        setOnQueryTextListener(object : NativeSearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String) = true
            override fun onQueryTextChange(query: String): Boolean {
                model.filter = query
                val oldSelection = rows.selection.size
                refreshListProjection()
                // Keep the expanded search and its focus. Only a real
                // selection change needs rebuilding the selection toolbar.
                if (oldSelection != rows.selection.size) render()
                else updateSearchEmptyState()
                return true
            }
        })
    } }
    private val list by lazy { ListView(this).apply { divider = null; isVerticalScrollBarEnabled = false } }
    private val content by lazy { FrameLayout(this) }
    private val empty by lazy { column().apply { gravity = Gravity.CENTER } }
    private val mailboxGesture by lazy {
        MailboxPullRefresh(this, { model.page.value }, ::canRefreshMailbox, { !list.canScrollVertically(-1) }, ::refresh)
    }
    private val actionFonts by lazy { createFontFamilyResolver(this) }
    private val connect by lazy {
        NativeMaterialButtonView(this, NativeUiAppearance.Default.buttons.filled, Density(this), actionFonts) {
            if (authorizing) model.stopPolling() else accounts()
        }
    }
    private val compose by lazy {
        val buttons = NativeUiAppearance.Default.buttons
        val recipe = buttons.tonal.copy(surface = buttons.largeRaisedIcon.surface)
        NativeMaterialButtonView(this, recipe, Density(this), actionFonts) {
            if (model.page.value.optBoolean("unified")) {
                val labels = model.accounts.value
                val connected = labels.indices.filterNot { labels[it].endsWith(" · Sign in") }
                if (connected.isEmpty()) accounts()
                else if (connected.size == 1) model.composeFrom(connected.single())
                else choose("Send from", connected.map { labels[it] }) { index ->
                    if (model.accounts.value == labels) model.composeFrom(connected[index])
                }
            } else model.send("compose")
        }.apply {
            setLeadingIcon(glyph(Glyph.Edit, palette.onPrimaryContainer))
            contentDescription = "Compose"
        }
    }
    private val rows = Messages()
    private var web: MessageReader? = null
    private var authorizing = false
    internal var editor: Composer? = null
    private val back by lazy {
        onBackPressedDispatcher.addCallback(this, false) {
            pageBack?.let { it(); return@addCallback }
            if (model.reading && model.returnToUnified()) return@addCallback
            if (!model.reading && rows.selection.isEmpty()) {
                model.searching = false
                toolbar.collapseActionView()
                ViewCompat.getWindowInsetsController(search)?.hide(WindowInsetsCompat.Type.ime())
            }
            model.reading = false
            rows.selection.clear()
            render()
        }
    }
    private val documents = ReaderDocuments(this)
    private val attach = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) editor?.attach(uri)
    }
    internal fun pickFile() = attach.launch(arrayOf("*/*"))

    private val localMailPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notice(if(granted) "Local network mail access allowed" else
            "Local network mail servers remain blocked. You can manage this permission in Android settings.")
    }

    internal fun requestLocalMailPermission() {
        if(android.os.Build.VERSION.SDK_INT<37)return
        val permission=android.Manifest.permission.ACCESS_LOCAL_NETWORK
        if(androidx.core.content.ContextCompat.checkSelfPermission(this,permission)==android.content.pm.PackageManager.PERMISSION_GRANTED){
            MailSheet(this).setTitle("Local network access")
                .setMessage("Local network mail access is allowed. Public mail servers do not need this permission. You can change it in Android settings.")
                .setNegativeButton("Close",null).setPositiveButton("Android settings"){_,_->
                    runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package",packageName,null))) }
                }.show()
            return
        }
        MailSheet(this).setTitle("Allow local mail servers?")
            .setMessage("Only needed for mail servers on your home or office local network. Public mail services do not need it. Android will ask for local network access.")
            .setNegativeButton("Cancel",null).setPositiveButton("Continue"){_,_->
                localMailPermission.launch(permission)
            }.show()
    }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val link = intent.data?.takeIf { it.scheme.equals("mailto", true) } ?: return
        if (inPage || editor != null || model.busy.value) {
            notice("Finish the current action before opening another message")
        } else model.send("mailto", path = link.toString())
    }

    override fun onCreate(state: Bundle?) {
        delegate.localNightMode = mailSettings.nightMode
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(state)
        // A configuration recreation retains the model/foreground lease.
        // The authorization event is consumed once; do not relaunch browser.
        authorizing = model.signInInProgress
        window.setBackgroundDrawable(NativeUiAppearance.Default.backdrops.windowBackground(palette))
        root.background = NativeUiAppearance.Default.backdrops.pageBackground(palette)
        root.addView(toolbar)
        root.addView(progressSlot, -1, dp(4))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        mailboxGesture.addView(list, FrameLayout.LayoutParams(-1, -1))
        mailboxGesture.addView(empty, FrameLayout.LayoutParams(-1, -1))
        mailboxGesture.attachIndicator()
        content.addView(mailboxGesture, FrameLayout.LayoutParams(-1, -1))
        // A gesture-only refresh remains available to TalkBack without
        // adding a visible refresh button or an extra toolbar action.
        ViewCompat.addAccessibilityAction(list, "Refresh messages") { _, _ ->
            if (canRefreshMailbox()) { refresh(); true } else false
        }
        content.addView(compose, NativeFloatingActionRecipe.Default.layoutParams(this))
        list.setPadding(0, 0, 0, dp(96))
        list.clipToPadding = false
        list.adapter = rows
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        model.start(intent.data?.takeIf { it.scheme.equals("mailto", true) }?.toString())
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.page.collect {
                    // The model's current explicit refresh receipt allows
                    // the projection to rebind exact keys, never old IDs.
                    if (it === model.page.value) {
                        if (!it.optBoolean("warmed") && model.refreshSelectionOrigin(it) == null) rows.selection.clear()
                        render()
                    }
                } }
                launch { model.accounts.collect { render() } }
                launch { model.accountCounts.collect { drawer.refreshAccountCounts() } }
                launch { model.localDraftBusy.collect { busy -> editor?.enable(!busy) } }
                launch { model.busy.collect { busy ->
                    if (busy && progressSlot.childCount == 0) progressSlot.addView(progress, -1, -1)
                    else if (!busy) progressSlot.removeAllViews()
                    // Mailbox scrolling, local selection and settings do not
                    // need to become inert during a backend operation.
                    if (busy) mailboxGesture.cancelPull()
                    compose.bind("Compose", true, palette.buttonPalette)
                    if (!busy) { authorizing = false; editor?.enable() }
                    if (!busy || !model.page.value.has("folders")) render()
                } }
                launch { for (event in model.events) handle(event) }
            }
        }
        if (model.draft != null) editor = Composer(this, model.draft!!)
        else when (model.route) {
            "settings" -> settings()
            "display", "interactions" -> settings() // migrate old in-memory routes
            "connections" -> connections()
            "storage" -> storageSettings()
            "servers" -> serverSettings()
        }
    }

    private val feedback = PassiveNoticeOwnership()
    internal fun notice(text: String) {
        val key = Any()
        // Register ownership before a coroutine can create its overlay. A
        // stale swipe/timeout cannot cancel or remove the replacement.
        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            val label = NativeText(this@MainActivity, palette.pageControls, role = NativeTextRole.ON_ACCENT).apply {
                background = NativeForeground.foregroundDrawable(palette.primary, palette.pageControls)
                setPadding(dp(18), dp(12), dp(18), dp(12))
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                alpha = 0f
            }
            val host = NativeSwipeDismissLayout(this@MainActivity).apply {
                addView(label, FrameLayout.LayoutParams(-1, -2))
                // Passive notification: no Undo action or explicit close button.
                bindDismissal(key) { feedback.dismiss(key) }
            }
            try {
                content.addView(host, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                    bottomMargin = if (compose.isVisible) dp(88) else 0
                })
                label.text = text
                label.animate().alpha(1f).setDuration(150).start()
                val timeout = if (android.os.Build.VERSION.SDK_INT >= 29)
                    getSystemService(android.view.accessibility.AccessibilityManager::class.java)
                        ?.getRecommendedTimeoutMillis(4500, android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT) ?: 4500
                else 4500
                kotlinx.coroutines.delay(timeout.toLong())
                label.animate().alpha(0f).setDuration(150).start()
                kotlinx.coroutines.delay(150)
            } finally {
                host.bindDismissal(null, null)
                label.animate().cancel()
                content.removeView(host)
                feedback.finish(key)
            }
        }
        feedback.replace(key) { job.cancel() }
        job.start()
    }

    private suspend fun handle(event: JSONObject) {
        when {
            event.has("localDraftClosed") -> {
                if (model.draft == null) editor?.close()
                notice(event.getString("localDraftClosed"))
            }
            event.has("error") -> editor?.failure(event.getString("error")) ?: notice(event.getString("error"))
            event.has("authorize") -> {
                val lease = event.optString("oauthLease")
                if (OAuthForeground.leases.find(lease) == null) return
                authorizing = true
                render()
                val url = Uri.parse(event.getString("authorize"))
                lifecycleScope.launch {
                    var launched = false
                    fun visible() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                        !isFinishing && !isDestroyed
                    try {
                        if (url.scheme != "https" || !visible() ||
                            !OAuthForeground.promoteAndClaimBrowser(this@MainActivity, lease) || !visible()) {
                            notice("Could not keep sign-in active. Try again.")
                            return@launch
                        }
                        launched = runCatching { startActivity(Intent(Intent.ACTION_VIEW, url)) }.isSuccess
                        if (!launched) notice("Cannot open sign-in")
                    } finally {
                        if (!launched) model.stopPolling(lease)
                    }
                }
            }
            event.has("editor") -> editor = Composer(this, event.getJSONObject("editor"))
            event.optBoolean("sent") -> editor?.completeSend() ?: notice("Accepted by SMTP server")
        }
    }

    private fun accountLabel(row: JSONObject) = model.accounts.value
        .getOrNull(row.optInt("accountIndex", -1))?.substringBefore(" · ").orEmpty()

    private fun refreshListProjection() {
        val labels = model.accounts.value.map { it.substringBefore(" · ") }
        val page = model.page.value
        if (rows.projection.update(page, model.filter, labels, rows.selection,
                orderKey = mailSettings.pageOrder, refreshOrigin = model.refreshSelectionOrigin(page),
                order = { orderMailPage(it, mailSettings.pageOrder) }))
            rows.notifyDataSetChanged()
    }

    private fun updateSearchEmptyState() {
        if (inPage) return
        val page = model.page.value
        val mailbox = page.optBoolean("unified") ||
            page.optJSONArray("folders")?.optJSONObject(page.optInt("folder", -1)) != null
        val reading = model.reading && page.optJSONArray("rows")?.optJSONObject(page.optInt("selected", -1)) != null
        if (mailbox) updateMailboxEmptyState(reading)
    }

    private fun updateMailboxEmptyState(reading: Boolean) {
        val message = rows.projection.emptyMessage(model.filter)
        if (reading || message == null) {
            empty.isVisible = false
            return
        }
        empty.isVisible = true
        val existing = empty.getChildAt(0) as? NativeText
        if (empty.childCount == 1 && existing != null) {
            if (existing.text.toString() != message) existing.text = message
            return
        }
        empty.removeAllViews()
        empty.addView(NativeText(this, palette.pageControls).apply {
            text = message
            gravity = Gravity.CENTER
            // The empty-state label can own TalkBack focus instead of the list.
            ViewCompat.addAccessibilityAction(this, "Refresh messages") { _, _ ->
                if (canRefreshMailbox()) { refresh(); true } else false
            }
        })
    }

    private var pageBack: (() -> Unit)? = null
    private var releasePage: (() -> Unit)? = null
    private var pageScroll: ScrollView? = null
    internal val inPage get() = pageBack != null

    internal fun showPage(
        title: String, body: View, route: String = "", onBack: () -> Unit = ::mailbox,
        action: String? = null, submit: (() -> Unit)? = null, cleanup: () -> Unit = {},
    ) {
        clearPage()
        model.route = route
        pageBack = onBack
        releasePage = cleanup
        drawer.close()
        drawer.bind(null, null)
        toolbar.collapseActionView()
        toolbar.setMailboxActions()
        toolbar.menu.clear()
        toolbar.setHeadingView(null)
        toolbar.setHeading(title)
        toolbar.setNavigationIcon(glyph(Glyph.ArrowBack))
        toolbar.navigationContentDescription = "Back"
        toolbar.setNavigationOnClickListener { onBack() }
        if (action != null && submit != null) toolbar.menu.add(action).apply {
            if (action == "Send") setIcon(MailUi.drawable.ic_send) else setIcon(glyph(Glyph.Check))
            setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
            setOnMenuItemClickListener {
                if (!model.busy.value && !model.localDraftBusy.value) submit()
                else notice("Another mail operation is in progress. This action was not sent.")
                true
            }
        }
        back.isEnabled = true
        mailboxGesture.cancelPull()
        list.isVisible = false
        empty.isVisible = false
        compose.isVisible = false
        web?.isVisible = false
        val spacing = NativeUiAppearance.Default.settingsSelectors.retentionSection
        val inset = dp(spacing.sideInsetDp)
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(inset, dp(spacing.stackedGapDp), inset, dp(24))
            addView(body, -1, -2)
            accessibilityPaneTitle = title
        }
        pageScroll = scroll
        content.addView(scroll, -1, -1)
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            scroll.alpha = 0f
            scroll.animate().alpha(1f).setDuration(140).start()
        }
    }

    private fun clearPage() {
        pageBack = null
        pageScroll?.let { content.removeView(it) }
        pageScroll = null
        releasePage?.invoke()
        releasePage = null
    }

    internal fun mailbox() {
        clearPage()
        model.route = ""
        ViewCompat.getWindowInsetsController(root)?.hide(WindowInsetsCompat.Type.ime())
        render()
    }

    internal fun resetAppearance() {
        list.adapter = rows
        web?.let { content.removeView(it); it.destroy() }
        web = null
    }

    private fun admitReaderAction(page: JSONObject, row: JSONObject): Boolean {
        if (!inPage && editor == null && model.reading &&
            MessageListProjection.admitsReaderAction(page, model.page.value, row)) return true
        notice("Message changed. Choose the message again.")
        return false
    }

    private fun render() {
        if (inPage) return
        val page = model.page.value
        val folders = page.optJSONArray("folders")?.objects().orEmpty()
        val folder = folders.getOrNull(page.optInt("folder", -1))
        val unified = page.optBoolean("unified")
        val mailbox = unified || folder != null
        val row = page.optJSONArray("rows")?.optJSONObject(page.optInt("selected",-1))
        val reading = model.reading && row != null
        // Don't bind an entirely hidden mailbox during reader-only updates;
        // the current page is projected before selection/list rendering.
        if (!reading || rows.selection.isNotEmpty()) refreshListProjection()
        val selecting = !unified && rows.selection.isNotEmpty()
        back.isEnabled = reading || selecting || model.searching
        if (reading || selecting || !mailbox) toolbar.setMailboxActions()
        toolbar.menu.clear()
        if (reading || selecting || !mailbox) drawer.bind(null, null)
        toolbar.setHeadingView(if (reading) reader().senderHeading else null)
        if (unified) toolbar.setHeading("Unified Inbox")
        else toolbar.setHeading(folder?.label("name") ?: "BetterMail", model.activeUser.takeIf { folder != null })
        var actionId = 100
        toolbar.navigationIcon = null
        fun action(title: String, symbol: Glyph? = null, handler: () -> Unit) {
            toolbar.menu.add(0, when (title) { "Settings" -> MailUi.id.home_settings; "Select all" -> MailUi.id.select_all; else -> actionId++ }, 0, title).apply {
                if (symbol != null) { setIcon(glyph(symbol)); setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM) }
                // The model owns request admission, deferred navigation and
                // explicit conflicts. Do not globally block independent UI.
                setOnMenuItemClickListener { handler(); true }
            }
        }
        val actions by lazy { MailActions(this, page, folders) }
        fun destinations(entries: List<JSONObject>) {
            if (folders.size > 1) action("Move to", if (selecting) Glyph.Folder else null) { actions.move(entries) }
            if (folders.size > 1) action("Copy to") { actions.move(entries, copy = true) }
            if (actions.canArchive) action("Archive") { actions.archive(entries) }
            if (actions.canSpam) action("Move to spam") { actions.spam(entries) }
        }
        if (selecting) {
            val entries = page.getJSONArray("rows").objects().filter { it.getInt("id") in rows.selection }
            toolbar.setHeading(entries.size.toString())
            toolbar.setNavigationIcon(glyph(Glyph.Close))
            toolbar.navigationContentDescription = "Clear selection"
            toolbar.setNavigationOnClickListener { rows.clearSelection() }
            val allRead = entries.all { it.optBoolean("read") }
            val allStarred = entries.all { it.optBoolean("star") }
            action(if (allRead) "Mark unread" else "Mark read", if (allRead) Glyph.VisibilityOff else Glyph.Visibility) {
                actions.batch(entries, if (allRead) "unread" else "read")
            }
            destinations(entries)
            if (page.optBoolean("trash")) action("Trash", Glyph.Delete) { actions.trash(entries) }
            action(if (allStarred) "Remove stars" else "Star") { actions.batch(entries, if (allStarred) "unstar" else "star") }
            action("Select all") { rows.items.forEach { rows.selection.add(it.getInt("id")) }; render() }
        } else if (reading) {
            toolbar.setNavigationIcon(glyph(Glyph.ArrowBack))
            toolbar.navigationContentDescription = "Back"
            toolbar.setNavigationOnClickListener { back.handleOnBackPressed() }
            destinations(listOf(row))
            val starred = row.optBoolean("star")
            action(if (starred) "★  Remove star" else "☆  Star") {
                if (admitReaderAction(page, row)) model.send("star", row.getInt("id"))
            }
            if (page.optBoolean("trash")) action("Trash", Glyph.Delete) {
                actions.trash(listOf(row), row.getInt("id"))
            }
            if (page.optJSONArray("files")?.length() ?: 0 > 0) {
                toolbar.menu.add(0, actionId++, 0, "Attachments").apply {
                    setIcon(R.drawable.ic_attachment)
                    setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM)
                    setOnMenuItemClickListener { attachments(page); true }
                }
            }
            action(if (row.optBoolean("read")) "Mark unread" else "Mark read") {
                if (admitReaderAction(page, row)) model.send("seen", row.getInt("id"))
            }
            val images = toolbar.menu.add(0, actionId++, 0, "Load images").apply {
                isVisible = false
                setOnMenuItemClickListener { reader().images(); true }
            }
            page.optJSONObject("original")?.let { original ->
                action("Save as .eml") { documents.save(original) }
            }
            val format = if (page.originalSourceId() != null && (page.label("rich").isNotEmpty() || page.optBoolean("responsive"))) {
                toolbar.menu.add(0, actionId++, 0, "Show plain text").apply {
                    setOnMenuItemClickListener { reader().toggleFormat(); true }
                }
            } else null
            if (page.originalSourceId() != null) action("Show headers") { showMessageHeaders(page) }
            action("Print") { reader().printAdmission(page)?.let { printMessage(page, it) } }
            reader().display(page, images, format)
        } else {
            if (mailbox) {
                toolbar.setNavigationIcon(R.drawable.ic_menu)
                toolbar.navigationContentDescription = "Accounts"
                toolbar.setNavigationOnClickListener { accounts() }
                toolbar.menu.add(0, 99, 0, "Search").apply {
                    setIcon(R.drawable.ic_search)
                    setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM or android.view.MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW)
                    actionView = search
                    setOnActionExpandListener(object : android.view.MenuItem.OnActionExpandListener {
                        override fun onMenuItemActionExpand(item: android.view.MenuItem): Boolean {
                            back.isEnabled = true
                            model.searching = true
                            return true
                        }
                        override fun onMenuItemActionCollapse(item: android.view.MenuItem): Boolean {
                            model.searching = false
                            back.isEnabled = model.reading || rows.selection.isNotEmpty()
                            return true
                        }
                    })
                }
                val pageSortId = actionId++
                toolbar.menu.add(0, pageSortId, 0, "Sort this page").apply {
                    setIcon(MailUi.drawable.ic_filter_list)
                    setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM)
                    setOnMenuItemClickListener {
                        val orders = MailPageOrder.entries
                        val selected = mailSettings.pageOrder
                        choose("Sort this page", orders.map { if (it == selected) "✓  ${it.title}" else it.title }) { index ->
                            // Sorting is only a local display order. Use the
                            // newest visible page if a refresh finished.
                            if (!inPage && !model.reading && rows.selection.isEmpty()) {
                                mailSettings.set("pageOrder", orders[index].ordinal)
                                refreshListProjection()
                                updateSearchEmptyState()
                                list.setSelection(0)
                            }
                        }
                        true
                    }
                }
                toolbar.setMailboxActions(searchId = 99, sortId = pageSortId)
                val chooseFolder: () -> Unit = {
                    if (!drawer.admitsFolderPage(page, model.page.value) || inPage || model.reading || rows.selection.isNotEmpty()) {
                        notice("Mailbox changed. Open the folder list again.")
                    } else drawer.folders(page, folders.map { it.label("name") },
                        page.getInt("folder"), { folders[it].optInt("unread") }) { index ->
                        if (drawer.admitsFolderPage(page, model.page.value) && !inPage && !model.reading && rows.selection.isEmpty() && index in folders.indices) {
                            list.setSelection(0)
                            model.send("folder", index)
                        } else notice("Mailbox changed. Open the folder list again.")
                    }
                }
                if (unified) drawer.bind("Unified inbox", null)
                else drawer.bind(model.activeUser, chooseFolder.takeIf { folders.size > 1 }, page)
                val entries = page.getJSONArray("rows").objects()
                if (!unified && entries.isNotEmpty()) {
                    val unread = entries.filterNot { it.optBoolean("read") }
                    if (unread.isNotEmpty()) action("Mark page as read") { actions.markPageRead(unread) }
                }
                val stars = entries.filter { it.optBoolean("star") }
                if (stars.isNotEmpty()) action("Starred on page (${stars.size})") {
                    choose("Starred", stars.map { it.label("subject").ifBlank { "(No subject)" } }) {
                        if (model.page.value === page) model.send("read", stars[it].getInt("id"))
                    }
                }
                if (page.optBoolean("newer")) action("Newer") { model.send("newer") }
                if (page.optBoolean("older")) action("Older") { model.send("older") }
            }
            if (!unified && page.optJSONObject("draftOwner") != null)
                action("Local drafts") { showLocalDrafts(page.getJSONObject("draftOwner")) }
            if (authorizing) {
                if (mailbox) action("Cancel sign-in", Glyph.Close) { model.stopPolling() }
            }
            else if (mailbox || model.accounts.value.isNotEmpty()) action("Settings") { settings() }
            if (search.query.toString() != model.filter) search.setQuery(model.filter, false)
        }
        if (!reading && web?.isVisible == true) web?.clear()
        web?.isVisible = reading
        list.isVisible = !reading && mailbox
        if (model.searching && !selecting && !reading) toolbar.menu.findItem(99)?.expandActionView()
        val restoring = !mailbox && model.busy.value && !authorizing
        compose.isVisible = mailbox && !authorizing && !reading && !selecting && !model.searching
        if (mailbox) updateMailboxEmptyState(reading)
        else {
            empty.isVisible = !restoring && !reading
            if (empty.isVisible) {
                empty.removeAllViews()
                empty.addView(ImageView(this).apply { setImageResource(R.drawable.ic_email_launcher_foreground)
                    setBackgroundResource(R.drawable.email_launcher_plate) }, dp(84), dp(84))
                connect.bind(when {
                        authorizing -> "Cancel sign-in"
                        model.accounts.value.isEmpty() -> "Add account"
                        else -> "Choose account"
                }, true, palette.buttonPalette)
                empty.addView(connect, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(16) })
            }
        }
    }

    internal fun reply(page: JSONObject) {
        if (model.page.value !== page) return
        val all = page.optJSONObject("replyAllFields")
        val direct = page.getJSONObject("replyFields")
        if (all == null) editor = Composer(this, direct)
        else choose("Reply", listOf("Reply to sender", "Reply all")) { index ->
            if (model.page.value === page) editor = Composer(this, if (index == 0) direct else all)
        }
    }

    internal fun attachments(page: JSONObject) = documents.show(page)

    private fun reader() = web ?: MessageReader(this).also {
        it.isVisible = false
        content.addView(it)
        web = it
    }

    internal fun choose(title: String, names: List<String>, onPick: (Int) -> Unit) {
        MailSheet(this).setTitle(title).setItems(names.toTypedArray()) { _, i -> onPick(i) }.show()
    }

    private fun canRefreshMailbox(): Boolean {
        val page = model.page.value
        return !inPage && editor == null && !model.reading && !model.searching &&
            rows.selection.isEmpty() && !authorizing && !model.busy.value &&
            (page.optBoolean("unified") || page.optJSONArray("folders")?.optJSONObject(page.optInt("folder", -1)) != null)
    }

    internal fun refresh() {
        if (!canRefreshMailbox()) return
        if (model.page.value.optBoolean("unified")) model.syncUnified() else model.send("refresh")
    }

    internal fun accounts() {
        val labels = model.accounts.value
        if (labels.isEmpty()) return signIn()
        val page = model.page.value
        val unified = page.optBoolean("unified")
        val selected = if (unified) labels.size else labels.indexOf("${model.activeUser} · ${model.activeHost}")
        fun valid() = model.accounts.value == labels
        drawer.accounts(labels, selected, counts = { index ->
            if (!valid()) MailAccountCounts() else model.countsForAccount(index).let {
                MailAccountCounts(it.unread, it.starred, it.observedAtMillis)
            }
        },
            add = { if (valid()) signIn() },
            unified = { if (valid() && !model.page.value.optBoolean("unified")) { list.setSelection(0); model.unified() } },
            select = { if (valid()) { list.setSelection(0); model.signIn(it) } })
    }

    private enum class Login { USER, HOST, PASSWORD }

    private fun signIn() {
        choose("Add account", listOf("Google", "Microsoft", "IMAP over TLS")) { i ->
            val manual = i == 2
            val specs = listOf(
                CredentialFieldSpec(Login.USER, if (manual) "Username" else "Email", CredentialKeyboard.TEXT),
                CredentialFieldSpec(Login.HOST, "IMAP server · 993", CredentialKeyboard.URI),
                CredentialFieldSpec(Login.PASSWORD, "App password"),
            ).take(if (manual) 3 else 1)
            val values = mutableMapOf<Login, String>()
            val form = CredentialFieldGroup(this, controls, specs) { id, text -> values[id] = text }
            fun bind(validate: Boolean) = form.bind(specs.map {
                val value = values[it.id].orEmpty()
                CredentialFieldState(it.id, value, error = if (validate && value.isBlank()) "Required" else null)
            })
            bind(false)
            val formView = if(manual) withLocalMailAccess(form.view) else form.view
            showPage(if (manual) "IMAP over TLS" else if (i == 0) "Google" else "Microsoft",
                formView, action = "Continue", submit = submit@{
                if (specs.any { values[it.id].isNullOrBlank() }) { bind(true); return@submit }
                val login = JSONObject().put("user", values.getValue(Login.USER).trim())
                if (manual) model.send("connect", login.put("host", values.getValue(Login.HOST).trim()).put("password", values[Login.PASSWORD]))
                else model.send("oauth", login.put("provider", if (i == 0) "google" else "microsoft"))
                mailbox()
            }, cleanup = { form.close(); values.clear() })
        }
    }

    private inner class Messages : BaseAdapter() {
        val projection = MessageListProjection()
        val items get() = projection.items
        val selection: MutableSet<Int> = linkedSetOf()
        fun clearSelection() {
            if (selection.isEmpty()) return
            selection.clear()
            render()
        }
        private fun toggle(id: Int) {
            if (!selection.add(id)) selection.remove(id)
            render()
        }
        private fun timestamp(millis: Long): String {
            val time = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            val flags = when (java.time.temporal.ChronoUnit.DAYS.between(time, java.time.LocalDate.now())) {
                0L -> DateUtils.FORMAT_SHOW_TIME
                in 1L..6L -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
                else -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
            }
            return DateUtils.formatDateTime(this@MainActivity, millis, flags)
        }
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].getLong("id")
        private val backgrounds by lazy {
            resources.getIntArray(if (dark) MailUi.array.contact_picture_fallback_background_colors_dark
                else MailUi.array.contact_picture_fallback_background_colors_light)
        }
        override fun getView(position: Int, convert: View?, parent: ViewGroup): View {
            val unified = model.page.value.optBoolean("unified")
            fun swipe(action: Int): ((Int) -> Unit)? = when (action) {
                1 -> { id -> model.send("seen", id) }
                2 -> if (unified) null else ::toggle
                3 -> { id -> model.send("star", id) }
                else -> null
            }
            val row = (convert as? NativeMessageItemView)?.takeIf { it.unified == unified } ?: NativeMessageItemView(
                this@MainActivity, palette, backgrounds,
                onOpen = { if (selection.isEmpty()) model.send("read", it) else toggle(it) },
                onSelect = ::toggle,
                onStar = { model.send("star", it) },
                onSeen = { model.send("seen", it) },
                showAvatar = true, senderFirst = mailSettings.senderAboveSubject,
                previewLines = mailSettings.previewLines, swipe = mailSettings.swipe, unified = unified,
                swipeLeft = swipe(mailSettings.left), swipeRight = swipe(mailSettings.right),
            )
            val item = items[position]
            val binding = projection.actionBinding(item)
            val message = NativeMessageItemView.Message(
                item.getInt("id"), item.label("subject"), item.label("sender"), item.label("address"),
                item.label("preview"), item.optBoolean("read"), item.optBoolean("star"),
                answered = item.optBoolean("answered"), forwarded = item.optBoolean("forwarded"),
                attachments = item.optBoolean("attachments"), threadCount = item.optInt("threadCount"),
                account = accountLabel(item),
            )
            row.bind(message, message.id in selection, if (item.isNull("date")) "" else timestamp(item.getLong("date")),
                binding) { id ->
                val admitted = !inPage && editor == null && !model.reading &&
                    projection.admitsAction(binding, model.page.value, id)
                if (!admitted) notice("Message changed. Choose the message again.")
                admitted
            }
            return row
        }
    }

    override fun onResume() {
        super.onResume()
        app.smallthingz.bettermail.mcp.McpTools.foreground = java.lang.ref.WeakReference(this)
        web?.let { reader -> reader.post { reader.scheduleResponsiveLook() } }
    }

    override fun onPause() {
        web?.retireView()
        if (app.smallthingz.bettermail.mcp.McpTools.foreground.get() === this)
            app.smallthingz.bettermail.mcp.McpTools.foreground.clear()
        super.onPause()
    }

    override fun onStop() {
        drawer.close()
        editor?.persistOnStop()
        super.onStop()
    }

    override fun onDestroy() {
        clearPage()
        compose.close()
        connect.close()
        web?.let { content.removeView(it); it.destroy() }
        super.onDestroy()
    }
}
