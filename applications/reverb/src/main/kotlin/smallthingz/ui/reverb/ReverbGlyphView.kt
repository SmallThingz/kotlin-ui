package smallthingz.ui.reverb

import android.content.Context
import smallthingz.ui.icons.NativeGlyphView

class ReverbGlyphView(context: Context, icon: ReverbIcon, color: Int) :
    NativeGlyphView<ReverbIcon>(context, icon, color, ::ReverbIconDrawable) {
    fun bind(icon: ReverbIcon, color: Int) = bindGlyph(icon, color)
    fun bindImmediately(icon: ReverbIcon, color: Int) = bindGlyphImmediately(icon, color)
}
