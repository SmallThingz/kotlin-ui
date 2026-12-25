package smallthingz.ui.reverb

import java.util.Collections

/** Immutable, validated UI-only data. Parsing and any submission authority belong to the host. */
class ReverbDrawingFormSpec(
    groups: Map<String, String>,
    inputs: List<Input>,
    ranges: List<Range>,
    val submit: String,
) {
    val groups: Map<String, String> = Collections.unmodifiableMap(LinkedHashMap(groups))
    val inputs: List<Input> = Collections.unmodifiableList(ArrayList(inputs))
    val ranges: List<Range> = Collections.unmodifiableList(ArrayList(ranges))

    data class Input(val id: String, val label: String, val group: String?, val field: Field)
    class Range(val label: String, val lower: Input, val upper: Input, val minGap: Int, val unit: String) {
        init { require(lower.field is Field.Slider && upper.field is Field.Slider) }
        val grid = lower.field as Field.Slider
        val initial = grid.initial..(upper.field as Field.Slider).initial

        fun accepts(lowerValue: Int, upperValue: Int) = upperValue.toLong() - lowerValue >= minGap
    }
    sealed interface Field {
        data class Text(val initial: String) : Field
        data class Toggle(val initial: Boolean) : Field
        data class Numeric(val initial: String, val min: Double?, val max: Double?) : Field {
            fun accepts(text: String): Boolean {
                if (text.length > MAX_TEXT || !decimal.matches(text)) return false
                val value = text.toDoubleOrNull() ?: return false
                return value.isFinite() && (min == null || value >= min) && (max == null || value <= max)
            }
        }
        class Choice(val initial: String, options: Map<String, String>) : Field {
            val options: Map<String, String> = java.util.Collections.unmodifiableMap(LinkedHashMap(options))
        }
        data class Slider(val initial: Int, val min: Int, val max: Int, val step: Int) : Field {
            init { require(step > 0) }
            val intervals = ((max.toLong() - min) / step).toInt()
            fun value(index: Int) = (min.toLong() + index.toLong() * step).toInt()

            fun draftValue(raw: String?): Int? = raw?.toIntOrNull()?.takeIf { n ->
                n.toString() == raw && n in min..max && (n.toLong() - min) % step == 0L
            }
        }
    }

    init {
        require(this.groups.size <= 16 && this.inputs.size <= MAX_INPUTS && this.ranges.size <= MAX_INPUTS / 2)
        require(validLabel(submit))
        for ((id, label) in this.groups) require(groupId.matches(id) && validLabel(label))
        val ids = mutableSetOf<String>()
        for (input in this.inputs) {
            require(inputId.matches(input.id) && ids.add(input.id) && validLabel(input.label) &&
                (input.group == null || input.group in this.groups))
            when (val field = input.field) {
                is Field.Text -> require(field.initial.length <= MAX_TEXT && '\u0000' !in field.initial)
                is Field.Toggle -> Unit
                is Field.Numeric -> require((field.min == null || field.min.isFinite()) &&
                    (field.max == null || field.max.isFinite()) && field.accepts(field.initial))
                is Field.Choice -> require(field.options.size <= 16 && field.initial in field.options &&
                    field.options.all { validLabel(it.key) && validLabel(it.value) })
                is Field.Slider -> {
                    require(field.step > 0 && field.initial in field.min..field.max)
                    val span = field.max.toLong() - field.min
                    require(span / field.step in 0L..10000L && (field.initial.toLong() - field.min) % field.step == 0L)
                }
            }
        }
        val paired = mutableSetOf<String>()
        for (range in this.ranges) {
            require(validLabel(range.label) && range.lower in this.inputs && range.upper in this.inputs &&
                paired.add(range.lower.id) && paired.add(range.upper.id))
            val a = range.lower.field as Field.Slider
            val b = range.upper.field as Field.Slider
            require(range.lower.group == range.upper.group && a.min == b.min && a.max == b.max && a.step == b.step)
            val span = a.max.toLong() - a.min
            require(span in 1L..Int.MAX_VALUE.toLong() && span % a.step == 0L &&
                range.minGap >= 0 && range.minGap % a.step == 0 && range.accepts(a.initial, b.initial))
            require(range.unit.length <= 24 && range.unit.none { it.isISOControl() || it == '\u2028' || it == '\u2029' })
        }
    }

    companion object {
        const val MAX_INPUTS = 32
        const val MAX_TEXT = 1024
        private val inputId = Regex("[A-Za-z][A-Za-z0-9_]{0,63}")
        private val groupId = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,95}")
        private val decimal = Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
        private fun validLabel(value: String) = value.isNotBlank() && value.length <= 160 && value.none(Char::isISOControl)
    }
}
