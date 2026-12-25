package smallthingz.ui.inject

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import smallthingz.ui.components.NativeFeedbackTone
import smallthingz.ui.components.NativeFloatingActionRecipe
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.text.NativeTypographyRole
import smallthingz.ui.text.view.ParagraphView
import kotlin.math.roundToInt

private fun Context.screenColumn() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
private fun Context.dp(value: Float) = (value * resources.displayMetrics.density).roundToInt()
private fun Context.screenItem(bottom: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
    bottomMargin = dp(bottom)
}
private fun InjectAppearance.screenBody(context: Context) = context.screenColumn().apply {
    setPadding(context.dp(spacing.HORIZONTAL_DP), context.dp(spacing.SECTION_VERTICAL_DP),
        context.dp(spacing.HORIZONTAL_DP), context.dp(spacing.BOTTOM_DP))
}
private fun InjectAppearance.liveParagraph(message: String = "") =
    paragraph(message, NativeTypographyRole.BODY_MEDIUM).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

/** Native detail shell; the owner still manages the window, page motion and route/model state. */
class InjectPluginDetailFrame(
    private val context: Context,
    private val ui: InjectAppearance,
    toolbar: View,
) {
    val view = context.screenColumn()
    private val status = ui.liveParagraph()
    private val statusSurface = feedbackSurface(status).apply { visibility = View.GONE }
    val detail = context.screenColumn()
    val pageHost = FrameLayout(context)
    private val body = ui.screenBody(context).apply {
        addView(statusSurface, context.screenItem(ui.spacing.SECTION_VERTICAL_DP))
        addView(detail, context.screenItem())
    }
    val detailViewport = viewport(body)
    val applicationsHost = FrameLayout(context).apply {
        visibility = View.GONE
        background = ui.defaults.backdrops.pageBackground(ui.scheme)
    }
    init {
        view.addView(toolbar, context.screenItem())
        view.addView(pageHost, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        pageHost.addView(detailViewport, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        pageHost.addView(applicationsHost, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    data class Secondary(val content: LinearLayout, val viewport: ScrollView)
    /** Each route receives an independent native viewport; removal/retention remain host policy. */
    fun createSecondary(): Secondary {
        val content = ui.screenBody(context)
        val viewport = viewport(content)
        pageHost.addView(viewport, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        return Secondary(content, viewport)
    }

    private fun viewport(content: View) = ui.scrollViewport(content, fill = true).apply {
        background = ui.defaults.backdrops.pageBackground(ui.scheme)
    }
    fun bindStatus(message: String?, error: Boolean) {
        status.setText(message.orEmpty())
        updateTone(statusSurface, status, error)
        statusSurface.visibility = if (message == null) View.GONE else View.VISIBLE
    }

    private fun updateTone(surface: NativeGroupLayout, paragraph: ParagraphView, error: Boolean) {
        paragraph.setTextColor(ui.defaults.groupSurfaces.feedback.bind(surface, ui.scheme,
            if (error) NativeFeedbackTone.ERROR else NativeFeedbackTone.INFO))
    }
    private fun feedbackSurface(message: ParagraphView): NativeGroupLayout {
        val recipe = ui.defaults.groupSurfaces.feedback
        return recipe.create(context).apply {
            message.setPaddingRelative(context.dp(recipe.contentStartDp), context.dp(recipe.contentVerticalInsetDp),
                context.dp(recipe.contentStartDp), context.dp(recipe.contentVerticalInsetDp))
            addRow(message, NativeGroupLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }
    fun messageSurface(message: String, error: Boolean = false, empty: Boolean = false): NativeGroupLayout {
        val paragraph = ui.liveParagraph(message)
        if (empty) {
            val recipe = ui.defaults.groupSurfaces.emptyLibrary
            return recipe.create(context).apply {
                recipe.bindImmediately(this, ui.scheme)
                val inset = context.dp(ui.defaults.detailCards.paddingDp)
                paragraph.setPadding(inset, inset, inset, inset)
                addRow(paragraph, NativeGroupLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
        }
        return feedbackSurface(paragraph).apply { updateTone(this, paragraph, error) }
    }
}

/** Home/catalog scroll composition; content and action lifetime remain owned by the host. */
class InjectPluginHomeFrame(
    private val context: Context,
    ui: InjectAppearance,
    toolbar: View,
    browsing: Boolean,
) {
    val view = context.screenColumn()
    val notice = ui.liveParagraph().apply { visibility = View.GONE }
    val catalogStatus = if (browsing) ui.liveParagraph().apply {
        visibility = View.GONE
        setPadding(0, context.dp(8), 0, context.dp(8))
    } else null
    val entries = context.screenColumn()
    val retryHost = context.screenColumn()
    private val content = ui.screenBody(context).apply {
        addView(notice, context.screenItem(12))
        catalogStatus?.let { addView(it, context.screenItem()) }
        addView(entries, context.screenItem())
        addView(retryHost, context.screenItem())
    }
    val scroll = ui.scrollViewport(content, fill = true)
    init {
        view.addView(toolbar, context.screenItem())
        view.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    /** The host retains the action and closes this exact clearance lease before retiring the root. */
    fun attachFloatingAction(parent: FrameLayout, action: View): AutoCloseable {
        require(view.parent === parent)
        val floating = NativeFloatingActionRecipe.Default
        parent.addView(action, floating.layoutParams(context))
        return floating.bindScrollClearance(action, content)
    }
}
