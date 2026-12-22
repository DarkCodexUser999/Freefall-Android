package freefall.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Freefall's own overlay: a small button that opens into a bar, plus a dot that shows where it taps.
 * Every method runs on the main thread.
 */
@SuppressLint("ClickableViewAccessibility", "SetTextI18n")
class Bar(private val context: Context, private val actions: Actions) {
    interface Actions {
        fun submit(text: String)
        fun talk()
        fun stop()
        fun answer(yes: Boolean)

        /** The user touched the screen outside the bar. */
        fun touchedOutside()
    }

    private enum class Mode { BUTTON, INPUT, WORKING, QUESTION }

    private val windows = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private var mode = Mode.BUTTON
    private var attached = false
    private var typing = false

    private val params = LayoutParams(
        WRAP_CONTENT, WRAP_CONTENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, IDLE_FLAGS, PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.END
        y = dp(48)
        x = dp(8)
        title = "Freefall"
    }

    private val button = label("◢", 20f).apply {
        setTextColor(ACCENT)
        gravity = Gravity.CENTER
        contentDescription = "Open Freefall"
        setOnClickListener { show(Mode.INPUT) }
    }
    private val message = label("", 15f).apply { maxLines = 8 }
    private val input = EditText(context).apply {
        hint = "What should I do?"
        setTextColor(Color.WHITE)
        setHintTextColor(0xFF9AA3B2.toInt())
        maxLines = 4
        imeOptions = EditorInfo.IME_ACTION_GO
        setRawInputType(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES)
        // After a result the bar gives the keyboard back to the app until it is tapped again.
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && !typing) show(Mode.INPUT)
            false
        }
        setOnEditorActionListener { _, id, _ -> (id == EditorInfo.IME_ACTION_GO).also { if (it) send() } }
    }
    private val inputRow = row(action("Close") { close() }, action("Talk") { actions.talk() }, action("Go", ACCENT) { send() })
    private val workingRow = row(action("Stop", ACCENT) { actions.stop() })
    private val questionRow = row(action("No") { actions.answer(false) }, action("Yes", ACCENT) { actions.answer(true) })

    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(8))
        listOf(message, input, inputRow, workingRow, questionRow).forEach { addView(it, MATCH_PARENT, WRAP_CONTENT) }
    }
    private val root = LinearLayout(context).apply {
        background = GradientDrawable().apply { setColor(0xF2141821.toInt()); cornerRadius = dp(22).toFloat() }
        filterTouchesWhenObscured = true
        addView(button, dp(44), dp(44))
        addView(card, dp(300), WRAP_CONTENT)
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) actions.touchedOutside()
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

    fun attach() {
        if (attached) return
        attached = true
        show(Mode.BUTTON)
        windows.addView(root, params)
        windows.addView(dot, dotParams)
    }

    fun detach() {
        if (!attached) return
        attached = false
        windows.removeView(root)
        windows.removeView(dot)
    }

    fun working(text: String) {
        message.text = text
        show(Mode.WORKING)
    }

    fun ask(question: String) {
        message.text = question
        show(Mode.QUESTION)
    }

    /** The end of a task, or something to tell the user: leaves the input in view for the next request. */
    fun result(text: String) {
        message.text = text
        show(Mode.INPUT, focus = false)
    }

    fun close() {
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

    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        actions.submit(text)
    }

    private fun show(next: Mode, focus: Boolean = next == Mode.INPUT) {
        mode = next
        button.visible(mode == Mode.BUTTON)
        card.visible(mode != Mode.BUTTON)
        input.visible(mode == Mode.INPUT)
        inputRow.visible(mode == Mode.INPUT)
        workingRow.visible(mode == Mode.WORKING)
        questionRow.visible(mode == Mode.QUESTION)
        message.visible(message.text.isNotEmpty())
        val keyboard = context.getSystemService(InputMethodManager::class.java)
        // Only take the keyboard while the user is writing to Freefall, or typing would go here instead of the app.
        typing = focus
        params.flags = if (typing) TYPING_FLAGS else IDLE_FLAGS
        if (!typing) {
            input.clearFocus()
            if (attached) keyboard.hideSoftInputFromWindow(root.windowToken, 0)
        }
        if (attached) windows.updateViewLayout(root, params)
        if (focus) {
            input.requestFocus()
            input.postDelayed({ if (mode == Mode.INPUT) keyboard.showSoftInput(input, 0) }, 200)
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
        minWidth = dp(64)
        filterTouchesWhenObscured = true
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun row(vararg views: View) = LinearLayout(context).apply {
        gravity = Gravity.END
        views.forEach { addView(it, WRAP_CONTENT, WRAP_CONTENT) }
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
