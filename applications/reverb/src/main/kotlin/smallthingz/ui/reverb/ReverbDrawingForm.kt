package smallthingz.ui.reverb

import android.content.Context
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.SeekBar
import java.io.Closeable
import java.text.NumberFormat
import smallthingz.ui.components.NativeChoice
import smallthingz.ui.components.NativeChoiceSemantics
import smallthingz.ui.components.NativeMaterialButtonView
import smallthingz.ui.components.NativeRangeSlider
import smallthingz.ui.components.NativeSegmentedChoice
import smallthingz.ui.components.NativeSlider
import smallthingz.ui.components.NativeToggleRow

/** Shared native form presentation; no parser, backend, admission lease or request handle. */
class ReverbDrawingForm(
    private val context: Context,
    private val theme: () -> ReverbTheme,
    spec: ReverbDrawingFormSpec,
    private val invalidRequestLabel: String,
    requestSubmit: () -> Unit,
) : Closeable {
    // Match the host's window-local widget owner, including theme preview replacement.
    private var widgetTheme = theme()
    private var widgetOwner = ReverbApplicationWidgets(context, widgetTheme)
    private fun widgets(): ReverbApplicationWidgets {
        val current = theme()
        if (current !== widgetTheme) {
            widgetTheme = current
            widgetOwner = ReverbApplicationWidgets(context, current)
        }
        return widgetOwner
    }

    private class BoundInput(
        val draftKey: String,
        val read: () -> String,
        val bind: (String) -> Unit,
        val acceptsDraft: (String) -> Boolean = { true },
        val validateSubmit: (String) -> Boolean = { true },
    )
    private val fields = linkedMapOf<String, BoundInput>()
    private class BoundRange(val read: () -> IntRange, val bind: (IntRange) -> Unit)
    private val ranges = linkedMapOf<ReverbDrawingFormSpec.Range, BoundRange>()
    private val owned = mutableListOf<AutoCloseable>()
    private var closed = false
    private val result = widgets().text().apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }
    private val action: NativeMaterialButtonView = widgets().button(spec.submit, primary = true, action = requestSubmit)
    val view = ReverbFormScroll(context)

    init {
        val body = view.body
        val byGroup = spec.inputs.groupBy { it.group }
        for (group in listOf<String?>(null) + spec.groups.keys) {
            val inputs = byGroup[group] ?: continue
            if (group != null) body.addView(widgets().text(spec.groups.getValue(group), heading = true))
            val surface = widgets().settingsGroup()
            for (input in inputs) {
                val range = spec.ranges.firstOrNull { input == it.lower || input == it.upper }
                if (range == null) surface.addRow(control(input))
                else if (range !in ranges) surface.addRow(rangeControl(range))
            }
            body.addView(surface)
        }
        body.addView(action)
        body.addView(result)
        bindSubmissionEnabled(false)
    }


    private fun rangeControl(range: ReverbDrawingFormSpec.Range): View {
        val grid = range.grid
        var committed = range.initial
        val slider = NativeRangeSlider(context, theme().palette.settingsControls, grid.min, grid.max,
            grid.step, committed.first, committed.last,
            "${range.label}, ${range.lower.label} ${range.unit}".trimEnd(),
            "${range.label}, ${range.upper.label} ${range.unit}".trimEnd(), minGap = range.minGap)
        val label = widgets().text()
        val format = NumberFormat.getIntegerInstance(context.resources.configuration.locales[0])
        fun readout(low: Int, high: Int) {
            label.text = "${range.label}  ${format.format(low)}–${format.format(high)}${range.unit}"
        }
        readout(committed.first, committed.last)
        slider.onRangePreview = ::readout
        slider.onRangeCommitted = { low, high -> committed = low..high }
        ranges[range] = BoundRange({ committed }) { values ->
            committed = values
            slider.setValues(values.first, values.last)
            readout(values.first, values.last)
        }
        owned.add(AutoCloseable {
            slider.onRangePreview = null
            slider.onRangeCommitted = null
            slider.isEnabled = false
        })
        return view.withReadout(label, slider)
    }

    private fun control(input: ReverbDrawingFormSpec.Input): View = when (val field = input.field) {
        is ReverbDrawingFormSpec.Field.Text -> editor(input, field.initial, null)
        is ReverbDrawingFormSpec.Field.Numeric -> editor(input, field.initial, field)
        is ReverbDrawingFormSpec.Field.Toggle -> {
            var checked = field.initial
            lateinit var row: NativeToggleRow
            fun bind(value: Boolean) {
                checked = value
                widgets().bindToggle(row, value)
            }
            row = widgets().toggle(input.label, ::bind)
            bind(field.initial)
            owned.add(row)
            fields[input.id] = BoundInput("toggle/${input.id}", { checked.toString() },
                { bind(it == "true") }, { it == "true" || it == "false" })
            row
        }
        is ReverbDrawingFormSpec.Field.Choice -> {
            val options = field.options.map { (value, label) ->
                NativeChoice(value, label, semantics = NativeChoiceSemantics.RADIO)
            }
            var selected = field.initial
            val choice = NativeSegmentedChoice(context, theme().palette.settingsControls,
                theme().appearance.settingsSelectors.segmented.choiceStyle,
                activateOnFocusNavigation = false)
            fun bind(value: String) {
                selected = value
                choice.bind(options, value)
            }
            bind(field.initial)
            choice.onSelectionRequest = { value ->
                bind(value)
                true
            }
            owned.add(choice)
            fields[input.id] = BoundInput("choice/${input.id}", { selected }, ::bind, field.options::containsKey)
            labeled(input.label, choice)
        }
        is ReverbDrawingFormSpec.Field.Slider -> {
            val slider = NativeSlider(context, theme().palette.settingsControls).apply {
                max = field.intervals
                progress = ((field.initial.toLong() - field.min) / field.step).toInt()
                isEnabled = field.intervals != 0
            }
            val label = widgets().text()
            fun updateLabel() {
                label.text = "${input.label}  ${field.value(slider.progress)}"
            }
            updateLabel()
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) = updateLabel()
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
            fields[input.id] = BoundInput("slider/${input.id}", { field.value(slider.progress).toString() },
                { value -> slider.progress = ((value.toLong() - field.min) / field.step).toInt() },
                { value -> field.draftValue(value) != null })
            slider.id = View.generateViewId()
            label.labelFor = slider.id
            view.withReadout(label, slider)
        }
    }

    private fun labeled(label: String, field: View) = view.labeled(widgets().text(label), field)

    private fun editor(input: ReverbDrawingFormSpec.Input, initial: String, number: ReverbDrawingFormSpec.Field.Numeric?): View {
        val editor = widgets().input().apply {
            if (number != null) {
                // Keep signed decimal input and exponent notation usable, including pasted defaults.
                setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
                    InputType.TYPE_NUMBER_FLAG_SIGNED)
            }
            filters = arrayOf(InputFilter.LengthFilter(ReverbDrawingFormSpec.MAX_TEXT))
            isSaveEnabled = false
            setText(initial)
        }
        val type = if (number == null) "text" else "number"
        fields[input.id] = BoundInput("$type/${input.id}", { editor.text.toString() }, editor::setText,
            validateSubmit = { text ->
                val valid = '\u0000' !in text && (number == null || number.accepts(text))
                if (!valid) {
                    editor.requestFocus()
                    editor.error = invalidRequestLabel
                }
                valid
            })
        return widgets().labeledInput(input.label, editor)
    }

    /** At most MAX_INPUTS strings, each at most MAX_TEXT UTF-16 units. No action or result is saved. */
    fun snapshotDraft(): Bundle = Bundle().apply {
        if (closed) return@apply
        for (field in fields.values) putString(field.draftKey, field.read())
        for ((range, binding) in ranges) {
            val values = binding.read()
            putString("slider/${range.lower.id}", values.first.toString())
            putString("slider/${range.upper.id}", values.last.toString())
        }
    }

    /** Caller checks the snapshot revision. Accept the whole typed field set before binding any values. */
    fun restoreDraft(draft: Bundle): Boolean {
        if (closed || draft.size() != fields.size + 2 * ranges.size) return false
        val values = fields.values.map { field ->
            val value = draft.getString(field.draftKey) ?: return false
            if (value.length > ReverbDrawingFormSpec.MAX_TEXT || !field.acceptsDraft(value)) return false
            field to value
        }
        val pairs = ranges.map { (range, binding) ->
            val low = range.grid.draftValue(draft.getString("slider/${range.lower.id}")) ?: return false
            val high = range.grid.draftValue(draft.getString("slider/${range.upper.id}")) ?: return false
            if (!range.accepts(low, high)) return false
            binding to (low..high)
        }
        for ((field, value) in values) field.bind(value)
        for ((binding, pair) in pairs) binding.bind(pair)
        return true
    }

    /** Host invokes only after checking its current lease; this only validates and reads native fields. */
    fun submissionValues(): Map<String, String>? {
        if (closed) return null
        val values = linkedMapOf<String, String>()
        for ((id, field) in fields) {
            val value = field.read()
            if (!field.validateSubmit(value)) return null
            values[id] = value
        }
        for ((range, binding) in ranges) {
            val pair = binding.read()
            values[range.lower.id] = pair.first.toString()
            values[range.upper.id] = pair.last.toString()
        }
        return values
    }

    fun bindSubmissionEnabled(value: Boolean) {
        if (!closed) widgets().bindButton(action, value, primary = true)
    }

    fun hideResult() { if (!closed) result.visibility = View.GONE }

    fun showResult(text: String) {
        if (closed) return
        result.text = text
        result.visibility = View.VISIBLE
    }

    override fun close() {
        if (closed) return
        closed = true
        action.close()
        owned.forEach { it.close() }
    }
}
