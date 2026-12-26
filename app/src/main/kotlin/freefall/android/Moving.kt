package freefall.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import kotlin.math.exp
import kotlin.math.sin

/** Four bars that follow the microphone. */
class Wave(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = QUIET
    private var wanted = QUIET
    private var last = 0L
    private var time = 0f

    /** [decibels] as speech recognizers report them, roughly -2 for silence to 10 for a loud voice. */
    fun hear(decibels: Float) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val now = ((decibels + 2) / 12).coerceIn(0f, 1f)
        wanted = QUIET + (1 - QUIET) * now
        invalidate()
    }

    /** The microphone reports a few times a second. In between, the bars glide, and they breathe a little in silence. */
    override fun onDraw(canvas: Canvas) {
        val moving = ValueAnimator.areAnimatorsEnabled()
        if (moving) {
            val now = SystemClock.uptimeMillis()
            val passed = if (last == 0L) 0f else minOf(0.05f, (now - last) / 1000f)
            last = now
            time += passed
            level += (wanted - level) * (1 - exp(-passed / 0.07f))
        }
        val wide = Look.dp(context, 5).toFloat()
        val step = Look.dp(context, 9).toFloat()
        BARS.forEachIndexed { i, (color, tall) ->
            paint.color = color
            val half = Look.dp(context, tall) * (level + 0.07f * sin(time * 5 + i * 1.3f)) / 2
            canvas.drawRoundRect(i * step, height / 2f - half, i * step + wide, height / 2f + half, wide / 2, wide / 2, paint)
        }
        if (moving) postInvalidateOnAnimation()
    }

    private companion object {
        const val QUIET = 0.3f
        val BARS = listOf(Look.CORAL to 17, Look.YELLOW to 26, Look.SKY to 22, Look.WHITE to 15)
    }
}
