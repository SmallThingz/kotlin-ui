package smallthingz.ui.email

/** For the reconstructed message only. Inline colors and button decoration take precedence. */
object ReaderLinkStyle {
    fun css(primary: Int): String {
        val color = (primary and 0xffffff).toString(16).padStart(6, '0')
        // Inline prose stays inline. For block and inline-block actions the width
        // limit must include padding and borders, including at enlarged text zoom.
        return "a{color:#$color}" +
            "a[href]{box-sizing:border-box;max-width:100%;min-width:0;overflow-wrap:anywhere;" +
            "text-underline-offset:0.16em;text-decoration-skip-ink:auto}" +
            "a[href]:focus-visible{outline:2px solid #$color;outline-offset:2px}"
    }
}
