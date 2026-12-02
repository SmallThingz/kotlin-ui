package smallthingz.ui.zfm

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams as LinearParams
import smallthingz.ui.components.NativeButtonInputPolicy
import smallthingz.ui.components.NativeClickableRow
import smallthingz.ui.components.NativeChip
import smallthingz.ui.components.NativeMaterialButtonStyle
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeText
import smallthingz.ui.components.NativeTextRole
import smallthingz.ui.components.NativeTextStyle
import kotlin.math.roundToInt

/** A retained file identity and its actual actions. The app owns data, admission and raster lifetime. */
class ZfmStorageRowView(
    context: Context,
    private val theme: ZfmTheme,
    moreGlyph: Drawable,
    expandGlyph: Drawable,
    val selectionControl: NativeChip,
) : NativeClickableRow(context, { null }) {
    data class Content(val name: String, val directory: Boolean, val detail: String, val note: String = "",
        val grid: Boolean = false, val moreDescription: String, val selectDescription: String,
        val expandDescription: String)

    val image = ImageView(context).apply {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        scaleType = ImageView.ScaleType.FIT_CENTER
    }
    val filename = ZfmFilenameText(context, theme.palette, theme.fileGrid.titleStyle)
    val detail = NativeText(context, theme.palette, theme.fileGrid.detailStyle, NativeTextRole.MUTED)
    val note = NativeText(context, theme.palette, theme.fileGrid.detailStyle, NativeTextRole.MUTED)
    private var binding: Any? = null
    private var grid = false
    private var selecting = false
    private var longDescription: String? = null
    private val body = LinearLayout(context)
    private var activate: (() -> Unit)? = null
    private var longPress: (() -> Unit)? = null
    private var select: (() -> Unit)? = null
    private var more: (() -> Unit)? = null
    private var expand: (() -> Unit)? = null
    private val iconRecipe = theme.buttons.text.copy(surface = NativeMaterialButtonStyle(
        horizontalPaddingDp = 0, verticalPaddingDp = 0, minimumWidthDp = 48, minimumHeightDp = 48,
        iconSizeDp = 24, showLabel = false, radiusDp = 24f))
    private fun action(glyph: Drawable, callback: () -> Unit) = NativeMaterialButtonView(context,
        iconRecipe, theme.density, theme.fontResolver,
        NativeButtonInputPolicy(revisionKey = { binding }, delayPressForParent = true), callback).apply {
        setLeadingIcon(glyph.mutate())
        layoutParams = LinearParams(dp(48), dp(48))
    }
    val moreAction = action(moreGlyph) { if (binding != null && isEnabled) more?.invoke() }
    val expandAction = action(expandGlyph) { if (binding != null && isEnabled) expand?.invoke() }
    private val controls = LinearLayout(context).apply {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        addView(selectionControl, LinearParams(dp(48), dp(48)))
        addView(expandAction)
        addView(moreAction)
    }
    private val glyph = FrameLayout(context).apply {
        addView(image, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
    }
    private val labels = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(filename, LinearParams(-1, -2))
        addView(detail, LinearParams(-1, -2).apply { topMargin = dp(theme.fileGrid.metadataGapDp) })
        addView(note, LinearParams(-1, -2))
    }
    private val identity = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val listIdentityParams = LinearParams(0, -2, 1f)
    private val listControlsParams = LinearParams(-2, -2)

    init {
        layoutParams = ViewGroup.LayoutParams(-1, -2)
        minimumHeight = dp(56)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        addView(body, ViewGroup.LayoutParams(-1, -2))
        isFocusable = true
        filename.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        detail.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        note.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        detail.maxLines = 2; note.maxLines = 2
        selectionControl.setOnClickListener { if (binding != null && isEnabled) select?.invoke() }
        selectionControl.onFocusChangeListener = OnFocusChangeListener { _, focused ->
            if (!selecting && !focused) selectionControl.visibility = GONE
        }
        arrange()
    }

    /** A new key cancels old pending input; equal-key state updates keep the existing focus visit. */
    fun bind(key: Any, content: Content, fallback: Drawable, glyphColor: Int,
        enabled: Boolean, selected: Boolean, selecting: Boolean, previewing: Boolean,
        onActivate: () -> Unit, onLongPress: () -> Unit, onSelect: () -> Unit,
        onMore: () -> Unit, onExpand: (() -> Unit)?) {
        val changedOwner = binding !== key
        if (changedOwner) {
            cancelPendingInputEvents(); selectionControl.cancelPendingInputEvents()
            selectionControl.isEnabled = false
            moreAction.cancelPendingInputEvents(); expandAction.cancelPendingInputEvents()
        }
        binding = key
        isClickable = true
        if (changedOwner || longDescription != content.selectDescription) {
            longDescription = content.selectDescription
            bindRowLongClick(content.selectDescription) { if (binding != null && isEnabled) { longPress?.invoke(); true } else false }
        }
        activate = onActivate; longPress = onLongPress; select = onSelect; more = onMore; expand = onExpand
        val changedLayout = grid != content.grid
        grid = content.grid
        filename.applyStyle(if (grid) theme.fileGrid.titleStyle else NativeTextStyle(14f, weight = 500))
        detail.applyStyle(if (grid) theme.fileGrid.detailStyle else NativeTextStyle(12f))
        filename.bindName(content.name, content.directory)
        detail.text = content.detail; detail.visibility = if (content.detail.isEmpty()) GONE else VISIBLE
        note.text = content.note; note.visibility = if (content.note.isEmpty()) GONE else VISIBLE
        contentDescription = listOf(content.name, content.detail, content.note).filter(String::isNotEmpty).joinToString("\n")
        moreAction.contentDescription = content.moreDescription
        expandAction.contentDescription = content.expandDescription
        selectionControl.contentDescription = content.selectDescription
        if (changedOwner) {
            image.imageTintList = ColorStateList.valueOf(glyphColor)
            image.scaleType = ImageView.ScaleType.FIT_CENTER
            image.setImageDrawable(fallback)
        }
        if (changedLayout) arrange()
        bindSelection(enabled, selected, selecting, previewing)
    }

    fun bindSelection(enabled: Boolean, selected: Boolean, selecting: Boolean, previewing: Boolean,
        selectDescription: String? = null) {
        this.selecting = selecting
        bindAction(enabled, theme.ink)
        isClickable = enabled && binding != null && hasRowAction
        isLongClickable = enabled && binding != null && hasRowLongAction
        isSelected = selected; isActivated = selected || previewing
        setBackgroundColor(if (isActivated) theme.selection else Color.TRANSPARENT)
        alpha = if (enabled) 1f else .5f
        selectionControl.bindChecked(selected, enabled)
        if (selectDescription != null) selectionControl.contentDescription = selectDescription
        selectionControl.visibility = if (selecting || selectionControl.hasFocus()) VISIBLE else GONE
        moreAction.visibility = if (selecting) GONE else VISIBLE
        expandAction.visibility = if (expand == null) GONE else VISIBLE
        val palette = theme.buttonPalette.copy(accent = theme.ink)
        moreAction.bind("", enabled, palette)
        expandAction.bind("", enabled, palette)
    }

    /** Raster arrival is admitted by the app's original callback guard, never by this view. */
    fun bindBitmap(bitmap: Bitmap) {
        image.imageTintList = null
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.setImageBitmap(bitmap)
    }

    fun retire() {
        binding = null
        activate = null; longPress = null; select = null; more = null; expand = null
        cancelPendingInputEvents(); selectionControl.cancelPendingInputEvents()
        moreAction.cancelPendingInputEvents(); expandAction.cancelPendingInputEvents()
        retireRow()
        isLongClickable = false
        selectionControl.isEnabled = false; moreAction.isEnabled = false; expandAction.isEnabled = false
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val active = binding != null && isEnabled
        info.isClickable = active && hasRowAction
        info.isLongClickable = active && hasRowLongAction
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
        if (info.isClickable) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
            AccessibilityNodeInfo.ACTION_CLICK, contentDescription))
        if (info.isLongClickable) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
            AccessibilityNodeInfo.ACTION_LONG_CLICK, selectionControl.contentDescription))
    }

    private fun move(child: View, parent: LinearLayout, params: LinearParams) {
        (child.parent as? ViewGroup)?.removeView(child)
        parent.addView(child, params)
    }
    private fun arrange() {
        body.removeAllViews(); identity.removeAllViews(); header.removeAllViews()
        (glyph.parent as? ViewGroup)?.removeView(glyph)
        (labels.parent as? ViewGroup)?.removeView(labels)
        (controls.parent as? ViewGroup)?.removeView(controls)
        if (grid) {
            body.orientation = LinearLayout.VERTICAL
            move(glyph, header, LinearParams(0, dp(48), 1f))
            move(controls, header, LinearParams(-2, -2))
            body.addView(header, LinearLayout.LayoutParams(-1, -2))
            body.addView(labels, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        } else {
            move(glyph, identity, LinearParams(dp(40), dp(48)))
            move(labels, identity, LinearParams(0, -2, 1f).apply { marginStart = dp(8) })
            body.addView(identity)
            body.addView(controls)
        }
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!grid) {
            controls.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            val identityMinimum = dp(48) + (dp(96) * resources.configuration.fontScale.coerceAtLeast(1f)).roundToInt()
            val inline = available >= identityMinimum + controls.measuredWidth
            body.orientation = if (inline) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            listIdentityParams.width = if (inline) 0 else -1
            listIdentityParams.weight = if (inline) 1f else 0f
            listControlsParams.width = if (inline) -2 else -1
            if (identity.layoutParams !== listIdentityParams) identity.layoutParams = listIdentityParams
            if (controls.layoutParams !== listControlsParams) controls.layoutParams = listControlsParams
        }
        measureChild(body, widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(resolveSize(body.measuredWidth + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(maxOf(minimumHeight, body.measuredHeight + paddingTop + paddingBottom), heightMeasureSpec))
    }
    override val hasRowAction: Boolean get() = binding != null && activate != null
    override fun activateRow() { activate?.invoke() }
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        body.layout(paddingLeft, paddingTop, paddingLeft + body.measuredWidth, paddingTop + body.measuredHeight)
        layoutRowIndication()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}
