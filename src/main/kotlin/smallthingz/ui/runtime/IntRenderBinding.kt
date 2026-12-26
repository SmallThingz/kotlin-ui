package smallthingz.ui.runtime

/**
 * One UI-thread owner and one stable renderer per target. Put formatting inside
 * the renderer so equal inputs skip both construction and view writes.
 * Call [invalidate] after changing the target or a non-key input such as locale.
 * Render synchronously without calling back into this binding.
 */
class IntRenderBinding(private val render: Renderer) {
    fun interface Renderer {
        fun render(value: Int)
    }

    private var valid = false
    private var last = 0

    fun bind(value: Int) {
        if (valid && last == value) return
        // A failed render may have changed part of the target. Retry even the old key.
        valid = false
        render.render(value)
        last = value
        valid = true
    }

    fun invalidate() {
        valid = false
    }
}
