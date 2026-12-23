package freefall.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Freefall's face: two eyes for a black round background. They blink now and then, glance around, and smile after a
 * finished task. Between two moves nothing is drawn and nothing runs, and nothing starts while they are out of sight
 * or animations are turned off.
 */
class Eyes(context: Context) : View(context) {
    private enum class Move(val millis: Long) { BLINK(180), GLANCE(1800), SMILE(1900) }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.WHITE }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Look.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
    }
    private val happy = Path().apply {
        for (side in listOf(-1, 1)) {
            moveTo(side * MIDDLE - 4, 2.3f)
            quadTo(side * MIDDLE, -5.8f, side * MIDDLE + 4, 2.3f)
        }
    }

    // What to draw: how open the eyes are, where they look, how far the face has hopped, and whether it smiles.
    private var open = 1f
    private var aside = 0f
    private var hop = 0f
    private var smiling = false

    private var side = 1
    private var smileNext = false
    private var animator: ValueAnimator? = null
    private val idle = Runnable { play(if (Random.nextInt(3) == 0) Move.GLANCE else Move.BLINK) }

    /** Something went well. Shows at once, or as soon as the eyes come into sight. */
    fun smile() {
        smileNext = true
        if (isAttachedToWindow && isShown) wake()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) wake() else rest()
    }

    override fun onDetachedFromWindow() {
        rest()
        super.onDetachedFromWindow()
    }

    private fun wake() {
        rest()
        if (!ValueAnimator.areAnimatorsEnabled()) smileNext = false
        else if (smileNext) play(Move.SMILE)
        else waitForNext()
    }

    private fun rest() {
        removeCallbacks(idle)
        animator?.cancel()
        animator = null
        pose(Move.BLINK, 1f)
    }

    private fun waitForNext() {
        postDelayed(idle, Random.nextLong(4_000, 9_000))
    }

    private fun play(move: Move) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        if (move == Move.SMILE) smileNext = false
        if (move == Move.GLANCE) side = -side
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = move.millis
            interpolator = LinearInterpolator()
            addUpdateListener {
                val part = it.animatedValue as Float
                pose(move, part)
                if (part == 1f) waitForNext()
            }
            start()
        }
    }

    /** The face at one moment of a move, from 0 to 1. Every move starts and ends with open eyes, looking ahead. */
    private fun pose(move: Move, at: Float) {
        open = 1f
        aside = 0f
        hop = 0f
        smiling = false
        when (move) {
            Move.BLINK -> open = abs(2 * at - 1)
            Move.GLANCE -> aside = side * 3.5f * (smooth(at / 0.15f) - smooth((at - 0.75f) / 0.15f))
            Move.SMILE -> {
                smiling = at in 0.05f..0.95f
                open = if (at < 0.5f) 1 - at / 0.05f else 1 - (1 - at) / 0.05f
                if (at in 0.1f..0.5f) hop = 3f * abs(sin((at - 0.1f) / 0.2f * PI.toFloat())) * (1.2f - at)
            }
        }
        open = open.coerceIn(0.1f, 1f)
        invalidate()
    }

    private fun smooth(part: Float) = part.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height) / 48f // Drawn for a button of 48 dp.
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(size, size)
        canvas.translate(aside, -hop)
        if (smiling) canvas.drawPath(happy, line)
        else for (eye in listOf(-MIDDLE, MIDDLE)) {
            canvas.drawRoundRect(eye - WIDTH / 2, -HEIGHT / 2 * open, eye + WIDTH / 2, HEIGHT / 2 * open, WIDTH / 2, WIDTH / 2 * open, fill)
        }
        canvas.restore()
    }

    private companion object {
        const val MIDDLE = 7.5f
        const val WIDTH = 5.8f
        const val HEIGHT = 10.4f
    }
}
