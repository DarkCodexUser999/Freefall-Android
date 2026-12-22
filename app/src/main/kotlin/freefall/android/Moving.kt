package freefall.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View

/** The quarter ring that turns while Freefall works. Draws only while it is visible, and stands still without animations. */
class Ring(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Look.YELLOW
        strokeWidth = Look.dp(context, 4).toFloat()
    }
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val inset = Look.dp(context, 3.5f).toFloat()
        box.set(inset, inset, width - inset, height - inset)
        val moving = ValueAnimator.areAnimatorsEnabled()
        val angle = if (moving) SystemClock.uptimeMillis() % TURN_MS * 360f / TURN_MS else 0f
        canvas.drawArc(box, angle - 90, 90f, false, paint)
        if (moving) postInvalidateOnAnimation()
    }

    private companion object {
        const val TURN_MS = 1100L
    }
}

/** Four bars that follow the microphone. */
class Wave(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = 0.3f

    /** [decibels] as speech recognizers report them, roughly -2 for silence to 10 for a loud voice. */
    fun hear(decibels: Float) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val now = ((decibels + 2) / 12).coerceIn(0f, 1f)
        level = level * 0.4f + (0.3f + 0.7f * now) * 0.6f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val wide = Look.dp(context, 5).toFloat()
        val step = Look.dp(context, 9).toFloat()
        BARS.forEachIndexed { i, (color, tall) ->
            paint.color = color
            val half = Look.dp(context, tall) * level / 2
            canvas.drawRoundRect(i * step, height / 2f - half, i * step + wide, height / 2f + half, wide / 2, wide / 2, paint)
        }
    }

    private companion object {
        val BARS = listOf(Look.CORAL to 17, Look.YELLOW to 26, Look.SKY to 22, Look.WHITE to 15)
    }
}
