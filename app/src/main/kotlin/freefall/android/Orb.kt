package freefall.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * What moves while Freefall works: three ribbons of light that flow around the round button, in the colours of the
 * microphone wave, with the stop square in the middle. Draws a little outside its own bounds, so no parent may clip it.
 * It draws only while it is visible, and stands still when animations are turned off.
 */
class Orb(context: Context) : View(context) {
    private val dp = context.resources.displayMetrics.density
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.SCREEN }
    private val ripple = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Look.CORAL
    }
    private val square = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Look.WHITE }
    private val path = Path()
    private val middle = FloatArray(POINTS)
    private val half = FloatArray(POINTS)

    private var last = 0L
    private var age = 0f
    private var flow = 0f
    private var energy = 0f
    private var sinceTap = NEVER

    /** A task starts: the light grows in from the edge. */
    fun start() {
        last = 0
        age = 0f
        flow = 0f
        energy = 0f
        sinceTap = NEVER
        invalidate()
    }

    /** Freefall touches the screen: a ripple goes out and the light speeds up for a moment. */
    fun tapped() {
        energy = 1f
        sinceTap = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val moving = ValueAnimator.areAnimatorsEnabled()
        if (moving) {
            val now = SystemClock.uptimeMillis()
            step(if (last == 0L) 0f else minOf(0.05f, (now - last) / 1000f))
            last = now
        } else {
            age = 1f
            flow = 0.6f
            sinceTap = NEVER
        }
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(dp, dp)
        paint(canvas)
        canvas.restore()
        if (moving) postInvalidateOnAnimation()
    }

    internal fun step(seconds: Float) {
        age += seconds
        sinceTap += seconds
        energy *= exp(-seconds / 0.45f)
        flow += seconds * (1 + 2.2f * energy)
    }

    /** In dp, with the middle of the button at 0, 0. */
    internal fun paint(canvas: Canvas) {
        val grown = 1 - (1 - minOf(1f, age / 0.45f)).pow(3)
        val swell = 1.5f + 1.1f * energy + 0.3f * sin(flow * 1.3f)
        val base = 23 - 5 * grown
        for (i in 0..2) {
            val shift = i * TURN / 3
            val way = if (i == 1) -1 else 1
            for (k in 0 until POINTS) {
                val a = k * TURN / POINTS
                middle[k] = base + grown * swell *
                    (sin(2 * a + way * flow * 1.9f + shift) * 0.75f + sin(3 * a - way * flow * 1.3f + 2 * shift) * 0.45f)
                half[k] = grown * (0.35f + 1.75f * (0.5f + 0.5f * sin(a - flow * 2.6f + shift)).pow(1.6f))
            }
            light.color = COLOURS[i]
            // Two wide, faint copies make the glow. A real blur would cost far more.
            glow(canvas, 2.4f * grown, 26)
            glow(canvas, 1.1f * grown, 56)
            glow(canvas, 0f, 245)
        }
        if (sinceTap < RIPPLE) {
            val left = 1 - sinceTap / RIPPLE
            ripple.alpha = (217 * left).toInt()
            ripple.strokeWidth = 2 * left + 0.5f
            canvas.drawCircle(0f, 0f, 24 + 7 * (1 - left * left), ripple)
        }
        canvas.drawRoundRect(-5.5f, -5.5f, 5.5f, 5.5f, 2.8f, 2.8f, square)
    }

    private fun glow(canvas: Canvas, more: Float, alpha: Int) {
        path.rewind()
        path.fillType = Path.FillType.EVEN_ODD // Rewinding forgets it, and the ring would be a disc.
        for (side in intArrayOf(1, -1)) {
            for (k in 0 until POINTS) {
                val r = middle[k] + side * (half[k] + more)
                if (k == 0) path.moveTo(COS[k] * r, SIN[k] * r) else path.lineTo(COS[k] * r, SIN[k] * r)
            }
            path.close()
        }
        light.alpha = alpha
        canvas.drawPath(path, light)
    }

    private companion object {
        const val POINTS = 72
        const val TURN = (2 * PI).toFloat()
        const val RIPPLE = 0.5f
        const val NEVER = 9f
        val COLOURS = intArrayOf(Look.CORAL, Look.YELLOW, Look.SKY)
        val COS = FloatArray(POINTS) { cos(it * TURN / POINTS) }
        val SIN = FloatArray(POINTS) { sin(it * TURN / POINTS) }
    }
}

/** The same three colours, once around the edge of an answer when a task is done. Set it as the bar's foreground. */
class EdgeLight(context: Context) : Drawable() {
    private val dp = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3 * dp
    }
    private val edge = Path()
    private val piece = Path()
    private val measure = PathMeasure()
    private val ease = PathInterpolator(0.35f, 0.1f, 0.3f, 1f)
    internal var time = END

    /** Starts [after] a while, in milliseconds, when the bar has its new shape. */
    fun run(after: Long) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        ValueAnimator.ofFloat(0f, END).apply {
            startDelay = after
            duration = (END * 1000).toLong()
            interpolator = LinearInterpolator() // Each colour eases on its own, below.
            addUpdateListener {
                time = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    override fun draw(canvas: Canvas) {
        if (time <= 0f || time >= END) return
        val radius = 24 * dp
        edge.rewind()
        edge.addRoundRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), radius, radius, Path.Direction.CW)
        measure.setPath(edge, false)
        val length = measure.length
        COLOURS.forEachIndexed { i, colour ->
            val part = ((time - i * DELAY) / LAP).coerceIn(0f, 1f)
            val seen = minOf(part / 0.12f, (1 - part) / 0.3f, 1f)
            if (seen <= 0f) return@forEachIndexed
            val from = ease.getInterpolation(part) * length
            piece.rewind()
            measure.getSegment(from, minOf(length, from + 0.16f * length), piece, true)
            if (from + 0.16f * length > length) measure.getSegment(0f, from + 0.16f * length - length, piece, true)
            paint.color = colour
            paint.alpha = (255 * seen).toInt()
            canvas.drawPath(piece, paint)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val LAP = 0.9f
        const val DELAY = 0.06f
        const val END = LAP + 2 * DELAY
        val COLOURS = intArrayOf(Look.CORAL, Look.YELLOW, Look.SKY)
    }
}
