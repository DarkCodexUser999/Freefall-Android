package freefall.android

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/**
 * The bar's black body. It can be drawn at another place and size than the view it belongs to, which is how the bar
 * changes its shape smoothly: the words are laid out once, at their final size, and only the drawing moves. Resizing
 * the view on every frame would lay out the text again each time, and its lines would jump about.
 */
class Shell(private val radius: Float) : Drawable() {
    /** What the body looks like. */
    var skin: Drawable? = null
        set(value) {
            field = value
            invalidateSelf()
        }

    private var from: Rect? = null
    private var part = 1f
    private val now = Rect()

    /** Where the body is drawn at this moment, relative to the view. */
    fun visible(): Rect {
        val start = from ?: return bounds
        fun mix(a: Int, b: Int) = (a + (b - a) * part).toInt()
        now.set(mix(start.left, bounds.left), mix(start.top, bounds.top), mix(start.right, bounds.right), mix(start.bottom, bounds.bottom))
        return now
    }

    /** Draws the body [part] of the way, 0 to 1, between [start] and the view's own size. */
    fun morph(start: Rect?, part: Float) {
        from = start
        this.part = part
        invalidateSelf() // Also makes the view ask for the outline again, for its shadow.
    }

    override fun draw(canvas: Canvas) {
        skin?.let {
            it.bounds = visible()
            it.draw(canvas)
        }
    }

    override fun getOutline(outline: Outline) {
        val body = visible()
        outline.setRoundRect(body, minOf(radius, body.height() / 2f))
        outline.alpha = 1f
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
