package smallthingz.ui.central

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import smallthingz.ui.R
import smallthingz.ui.common.ControlTheme
import smallthingz.ui.common.ToggleRow
import smallthingz.ui.common.ToggleState
import kotlin.math.roundToInt

/** Supply only owned remote devices. Status and app names are localized display text. */
data class LinkedDevice(val id: String, val name: String, val status: String)
data class SyncApp(val id: String, val name: String, val status: String, val enabled: Boolean,
    val canChange: Boolean = true)

sealed interface Review {
    /** Unique attempt ID and short display code supplied by the host. */
    data class Pair(val attemptId: String, val deviceName: String, val code: String) : Review {
        init { require(attemptId.isNotBlank() && deviceName.isNotBlank() && code.isNotBlank()) }
    }
    data class Unlink(val deviceId: String) : Review
}

data class CentralState(
    val devices: List<LinkedDevice>,
    val apps: List<SyncApp>,
    val review: Review? = null,
    val notice: String? = null,
    val busy: Boolean = false,
) {
    init {
        require(devices.all { it.id.isNotBlank() && it.name.isNotBlank() })
        require(apps.all { it.id.isNotBlank() && it.name.isNotBlank() })
        require(devices.distinctBy { it.id }.size == devices.size)
        require(apps.distinctBy { it.id }.size == apps.size)
    }
}

sealed interface CentralAction {
    object StartPairing : CentralAction
    data class ConfirmPairing(val attemptId: String) : CentralAction
    data class Cancel(val review: Review) : CentralAction
    data class RequestUnlink(val deviceId: String) : CentralAction
    data class Revoke(val deviceId: String) : CentralAction
    data class SetSync(val appId: String, val enabled: Boolean) : CentralAction
}

/** Bind immutable snapshots on the UI thread. The host validates every intent before acting. */
class CentralPanel(
    private val context: Context,
    private val theme: ControlTheme,
    dispatch: (CentralAction) -> Unit,
) : AutoCloseable {
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val view = ScrollView(context).apply {
        setBackgroundColor(theme.colors.surface)
        addView(body, android.widget.FrameLayout.LayoutParams(-1, -2))
        addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val inset = maxOf(dp(16), (right - left - dp(640)) / 2)
            body.setPadding(inset, dp(12), inset, dp(24))
        }
    }
    private var listener: ((CentralAction) -> Unit)? = dispatch
    private val labels = mutableMapOf<String, TextView>()
    private val buttons = mutableMapOf<CentralAction, Button>()
    private val rows = mutableMapOf<String, ToggleRow>()

    fun bind(state: CentralState) {
        if (listener == null) return
        val ordered = linkedSetOf<View>()
        val editable = !state.busy && state.review == null
        fun label(key: String, value: String, heading: Boolean = false, announce: Boolean = false) {
            val label = labels.getOrPut(key) {
                TextView(context).apply {
                    isAccessibilityHeading = heading
                    if (announce) accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                    textSize = if (heading) 22f else 16f
                    setTextColor(theme.colors.onSurface)
                    setPadding(0, dp(if (heading) 20 else 8), 0, dp(6))
                }
            }
            if (label.text.toString() != value) label.text = value
            ordered.add(label)
        }
        fun button(value: String, action: CentralAction, allowed: Boolean = true) {
            val button = buttons.getOrPut(action) {
                Button(context).apply {
                    isAllCaps = false
                    setSingleLine(false)
                    minimumHeight = dp(48)
                    filterTouchesWhenObscured = true
                    setOnClickListener { if (isEnabled) listener?.invoke(action) }
                }
            }
            if (button.text.toString() != value) button.text = value
            button.isEnabled = allowed && !state.busy
            ordered.add(button)
        }

        label("devices", context.getString(R.string.central_devices), heading = true)
        state.notice?.let { label("notice", it, announce = true) }
        when (val review = state.review) {
            null -> button(context.getString(R.string.central_start), CentralAction.StartPairing)
            is Review.Pair -> {
                label("compare", context.getString(R.string.central_compare, review.deviceName), announce = true)
                label("code", review.code, heading = true)
                button(context.getString(R.string.central_match), CentralAction.ConfirmPairing(review.attemptId))
            }
            is Review.Unlink -> {
                state.devices.singleOrNull { it.id == review.deviceId }?.let {
                    label("warning", context.getString(R.string.central_warning, it.name), announce = true)
                    button(context.getString(R.string.central_confirm), CentralAction.Revoke(it.id))
                }
            }
        }
        state.review?.let { button(context.getString(R.string.central_cancel), CentralAction.Cancel(it)) }
        if (state.devices.isEmpty()) label("empty", context.getString(R.string.central_empty))
        state.devices.forEach {
            label("device:${it.id}", it.name + "\n" + it.status)
            button(context.getString(R.string.central_remove, it.name), CentralAction.RequestUnlink(it.id), editable)
        }
        label("apps", context.getString(R.string.central_apps), heading = true)
        state.apps.forEach { app ->
            val allowed = editable && app.canChange && state.devices.isNotEmpty()
            val toggle = ToggleState(context.getString(R.string.central_sync, app.name), app.enabled,
                allowed, app.status)
            val id = app.id
            val row = rows.getOrPut(id) {
                ToggleRow(context, toggle, theme) { enabled ->
                    listener?.invoke(CentralAction.SetSync(id, enabled))
                }
            }
            row.bind(toggle, theme)
            ordered.add(row.view)
        }
        labels.values.removeAll { it !in ordered }
        buttons.values.removeAll {
            if (it in ordered) false else {
                it.setOnClickListener(null)
                true
            }
        }
        rows.values.removeAll {
            if (it.view in ordered) false else {
                it.close()
                true
            }
        }
        for (i in body.childCount - 1 downTo 0) {
            if (body.getChildAt(i) !in ordered) body.removeViewAt(i)
        }
        ordered.forEachIndexed { i, child ->
            if (child.parent == null) body.addView(child, i, LinearLayout.LayoutParams(-1, -2))
        }
        // Reorder in place without detaching the focused view.
        if (ordered.withIndex().any { body.getChildAt(it.index) !== it.value }) {
            ordered.forEach { body.bringChildToFront(it) }
        }
    }

    override fun close() {
        listener = null
        buttons.values.forEach { it.setOnClickListener(null) }
        rows.values.forEach { it.close() }
        rows.clear()
        buttons.clear()
        labels.clear()
        body.removeAllViews()
    }
}
