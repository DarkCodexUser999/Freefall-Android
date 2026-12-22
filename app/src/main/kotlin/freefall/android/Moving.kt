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
