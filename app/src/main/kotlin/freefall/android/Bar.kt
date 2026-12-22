package freefall.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.text.method.ScrollingMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Freefall's own overlay: a small button that opens into a bar, plus a dot that shows where it taps.
 * Every method runs on the main thread.
 */
@SuppressLint("ClickableViewAccessibility", "SetTextI18n")
class Bar(private val context: Context, private val settings: Settings, private val actions: Actions) {
    interface Actions {
        fun submit(text: String, guide: Boolean)

        /** What the user typed after Freefall asked them something. */
        fun reply(text: String)
        fun talk()

        /** The user has finished talking. */
        fun doneTalking()

        /** The user is about to ask for something. */
        fun opened()
        fun stop()
        fun answer(yes: Boolean)

        /** Something touched the screen outside the bar, at this uptime: the user, or Freefall's own gesture. */
        fun touchedOutside(at: Long)
    }

    private enum class Mode { BUTTON, INPUT, REPLY, LISTENING, WORKING, QUESTION }

    private val windows = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private var mode = Mode.BUTTON
    private var attached = false
    private var typing = false

    private val params = LayoutParams(
        WRAP_CONTENT, WRAP_CONTENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, IDLE_FLAGS, PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.END
        val saved = settings.buttonPosition
        x = saved?.first ?: dp(8)
        y = saved?.second ?: dp(48)
        title = "Freefall"
    }

    private val button = label("◢", 20f).apply {
        setTextColor(ACCENT)
        gravity = Gravity.CENTER
        contentDescription = "Open Freefall"
        setOnClickListener { open() }
        setOnTouchListener(Drag())
    }
    private val message = label("", 15f).apply {
        maxLines = 12
        movementMethod = ScrollingMovementMethod()
    }
    private val input = EditText(context).apply {
        hint = "What should I do?"
        setTextColor(Color.WHITE)
        setHintTextColor(0xFF9AA3B2.toInt())
        maxLines = 4
        imeOptions = EditorInfo.IME_ACTION_GO
        setRawInputType(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES)
        // After a result the bar gives the keyboard back to the app until it is tapped again.
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && !typing) show(mode, focus = true)
            false
        }
        setOnEditorActionListener { _, id, _ -> (id == EditorInfo.IME_ACTION_GO).also { if (it) send() } }
    }
    private val inputRow = row(action("Close") { close() }, action("Talk") { actions.talk() },
        action("Explain") { send(guide = true) }, action("Go", ACCENT) { send() })
    private val replyRow = row(action("Stop") { actions.stop() }, action("Talk") { actions.talk() }, action("Send", ACCENT) { send() })
    private val listeningRow = row(action("Cancel") { actions.stop() }, action("Done", ACCENT) { actions.doneTalking() })
    private val workingRow = row(action("Stop", ACCENT) { actions.stop() })
    private val questionRow = row(action("No") { actions.answer(false) }, action("Yes", ACCENT) { actions.answer(true) })

    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(8))
        listOf(message, input, inputRow, replyRow, listeningRow, workingRow, questionRow).forEach { addView(it, MATCH_PARENT, WRAP_CONTENT) }
    }
    private val root = LinearLayout(context).apply {
        background = GradientDrawable().apply { setColor(0xF2141821.toInt()); cornerRadius = dp(22).toFloat() }
        filterTouchesWhenObscured = true
        addView(button, dp(44), dp(44))
        addView(card, minOf(dp(320), context.resources.displayMetrics.widthPixels - dp(16)), WRAP_CONTENT)
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) actions.touchedOutside(event.eventTime)
            false
        }
    }

    private val dot = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x66FF7A3D)
            setStroke(dp(2), ACCENT)
        }
        alpha = 0f
    }
    private val dotParams = LayoutParams(
        dp(36), dp(36), LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        title = "Freefall pointer"
    }

    private val marks = mutableListOf<View>()

    fun attach() {
        if (attached) return
        windows.addView(root, params)
        windows.addView(dot, dotParams)
        attached = true
        show(Mode.BUTTON)
    }

    fun detach() {
        if (!attached) return
        attached = false
        clearMarks()
        // At once, without a fade: this also runs as the screen turns off.
        windows.removeViewImmediate(root)
        windows.removeViewImmediate(dot)
    }

    fun listening(text: String) {
        message.text = text
        show(Mode.LISTENING)
    }

    fun working(text: String) {
        message.text = text
        show(Mode.WORKING)
    }

    fun ask(question: String) {
        message.text = question
        show(Mode.QUESTION)
    }

    /** Freefall needs an answer in the user's own words. */
    fun askForReply(question: String) {
        message.text = question
        show(Mode.REPLY, focus = true)
    }

    fun open() {
        actions.opened()
        show(Mode.INPUT)
    }

    /** The end of a task, or something to tell the user: leaves the input in view for the next request. */
    fun result(text: String) {
        message.text = text
        show(Mode.INPUT, focus = false)
        // Do not sit on top of what the markers point at.
        val half = context.resources.displayMetrics.heightPixels / 2
        if (marks.any { (it.layoutParams as LayoutParams).y < half }) place(atBottom = true)
    }

    fun close() {
        clearMarks()
        message.text = ""
        input.setText("")
        show(Mode.BUTTON)
    }

    /** While a gesture runs, it must land on the app and not on this bar. */
    fun passThrough(on: Boolean) {
        val flags = params.flags
        params.flags = if (on) flags or LayoutParams.FLAG_NOT_TOUCHABLE else flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (attached && params.flags != flags) windows.updateViewLayout(root, params)
    }

    fun pointAt(x: Float, y: Float) {
        if (!attached) return
        dotParams.x = x.toInt() - dp(18)
        dotParams.y = y.toInt() - dp(18)
        windows.updateViewLayout(dot, dotParams)
        dot.animate().cancel()
        dot.alpha = 1f
        dot.animate().alpha(0f).setStartDelay(350).setDuration(300).start()
    }

    /** A numbered marker for Guide mode. It never takes touches, so the user can tap what it points at. */
    fun mark(x: Float, y: Float, label: String) {
        if (!attached) return
        val text = listOf("${marks.size + 1}", label).filter { it.isNotBlank() }.joinToString("  ")
        val view = label(text, 14f).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply { setColor(ACCENT); cornerRadius = dp(14).toFloat() }
            setTextColor(0xFF141821.toInt())
            maxWidth = dp(200)
        }
        view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        // Just under the place itself, so it does not cover it, and never off the edge.
        val screen = context.resources.displayMetrics
        val place = LayoutParams(WRAP_CONTENT, WRAP_CONTENT, dotParams.type, dotParams.flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = dotParams.layoutInDisplayCutoutMode
            title = "Freefall marker"
            this.x = (x.toInt() - view.measuredWidth / 2).coerceIn(0, maxOf(0, screen.widthPixels - view.measuredWidth))
            this.y = y.toInt() + dp(14)
        }
        windows.addView(view, place)
        marks += view
    }

    fun clearMarks() {
        marks.forEach(windows::removeView)
        marks.clear()
    }

    private fun send(guide: Boolean = false) {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        if (mode == Mode.REPLY) actions.reply(text) else actions.submit(text, guide)
    }

    private fun place(atBottom: Boolean) {
        params.gravity = (if (atBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.END
        params.y = if (atBottom) dp(64) else settings.buttonPosition?.second ?: dp(48)
        if (attached) windows.updateViewLayout(root, params)
    }

    private fun show(next: Mode, focus: Boolean = next == Mode.INPUT) {
        mode = next
        if (params.gravity and Gravity.BOTTOM == Gravity.BOTTOM && next != Mode.INPUT) place(atBottom = false)
        button.visible(mode == Mode.BUTTON)
        card.visible(mode != Mode.BUTTON)
        input.visible(mode == Mode.INPUT || mode == Mode.REPLY)
        input.hint = if (mode == Mode.REPLY) "Your answer" else "What should I do?"
        replyRow.visible(mode == Mode.REPLY)
        inputRow.visible(mode == Mode.INPUT)
        listeningRow.visible(mode == Mode.LISTENING)
        workingRow.visible(mode == Mode.WORKING)
        questionRow.visible(mode == Mode.QUESTION)
        message.maxLines = if (mode == Mode.WORKING) 2 else 12 // Cover as little of the app as possible.
        message.visible(message.text.isNotEmpty())
        val keyboard = context.getSystemService(InputMethodManager::class.java)
        // Only take the keyboard while the user is writing to Freefall, or typing would go here instead of the app.
        typing = focus
        params.flags = if (typing) TYPING_FLAGS else IDLE_FLAGS
        // Taps by an app do not count as use, so a long task would otherwise be cut short by the screen timeout.
        if (mode in listOf(Mode.LISTENING, Mode.WORKING, Mode.QUESTION)) params.flags = params.flags or LayoutParams.FLAG_KEEP_SCREEN_ON
        if (!typing) {
            input.clearFocus()
            if (attached) keyboard.hideSoftInputFromWindow(root.windowToken, 0)
        }
        if (attached) windows.updateViewLayout(root, params)
        if (focus) {
            input.requestFocus()
            input.postDelayed({ if (typing) keyboard.showSoftInput(input, 0) }, 200)
        }
    }

    /** Moves the button with the finger. A touch that hardly moves is still a tap. */
    private inner class Drag : View.OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var fromX = 0f
        private var fromY = 0f
        private var startX = 0
        private var startY = 0
        private var moving = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fromX = event.rawX
                    fromY = event.rawY
                    startX = params.x
                    startY = params.y
                    moving = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - fromX
                    val dy = event.rawY - fromY
                    if (!moving && maxOf(abs(dx), abs(dy)) < slop) return true
                    moving = true
                    val screen = context.resources.displayMetrics
                    params.x = (startX - dx.toInt()).coerceIn(0, maxOf(0, screen.widthPixels - view.width))
                    params.y = (startY + dy.toInt()).coerceIn(0, maxOf(0, screen.heightPixels - view.height))
                    windows.updateViewLayout(root, params)
                }
                MotionEvent.ACTION_UP -> if (moving) settings.buttonPosition = params.x to params.y else view.performClick()
            }
            return true
        }
    }

    private fun label(text: String, size: Float) = TextView(context).apply {
        this.text = text
        textSize = size
        setTextColor(Color.WHITE)
    }

    private fun action(text: String, color: Int = Color.WHITE, onClick: () -> Unit) = label(text, 15f).apply {
        setTextColor(color)
        gravity = Gravity.CENTER
        minHeight = dp(44)
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, TypedValue.COMPLEX_UNIT_SP)
        filterTouchesWhenObscured = true
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun row(vararg views: View) = LinearLayout(context).apply {
        // Equal shares of the row, so four buttons still fit a narrow screen or a large font.
        views.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
    }

    private fun View.visible(on: Boolean) {
        visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun dp(value: Int) = (value * density).toInt()

    private companion object {
        val ACCENT = 0xFFFF7A3D.toInt()
        const val TYPING_FLAGS = LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        const val IDLE_FLAGS = TYPING_FLAGS or LayoutParams.FLAG_NOT_FOCUSABLE
    }
}
