package freefall.android

import android.content.Context
import android.content.res.ColorStateList
import android.widget.ImageView
import android.widget.TextView

/** Colours, type and symbols shared by the bar and the setup screen. */
object Look {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val SOFT = 0xFFC9CCD2.toInt()
    const val INK = 0xFF0B0B0D.toInt()
    const val YELLOW = 0xFFFFC93C.toInt()
    const val CORAL = 0xFFFF6B4A.toInt()
    const val SKY = 0xFF6EC3FF.toInt()

    fun dp(context: Context, value: Number) = (value.toFloat() * context.resources.displayMetrics.density + 0.5f).toInt()

    fun TextView.look(size: Float, weight: Int, color: Int = WHITE) {
        typeface = resources.getFont(R.font.figtree)
        fontVariationSettings = "'wght' $weight"
        textSize = size
        setTextColor(color)
    }

    fun ImageView.symbol(drawable: Int, color: Int?) {
        setImageResource(drawable)
        imageTintList = color?.let(ColorStateList::valueOf)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }
}
