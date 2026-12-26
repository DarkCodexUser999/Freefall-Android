package freefall.android

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import freefall.android.Look.look
import freefall.android.Look.symbol
import kotlin.math.abs

/**
 * Freefall's own overlay: a round button that opens into a small black bar, plus a dot that shows where it taps.
 * Symbols instead of words, to cover as little of the app as possible. Every method runs on the main thread.
 */
@SuppressLint("ClickableViewAccessibility")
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

        /** After a problem: do the same again. */
        fun retry()
        fun powerOff()

        /** Something touched the screen outside the bar, at this uptime: the user, or Freefall's own gesture. */
        fun touchedOutside(at: Long)

        /** The top of the on-screen keyboard, or null while there is none. */
        fun keyboardTop(): Int?
    }

    private enum class Mode(val width: Int) {
        RESTING(48), OPEN(196), LISTENING(280), WORKING(48), REPLY(280), QUESTION(300), RESULT(252), PROBLEM(260), TURN_OFF(264)
    }

    private val windows = context.getSystemService(WindowManager::class.java)
    private var mode = Mode.RESTING
    private var attached = false
    private var typing = false
    private var atBottom = false

    private val params = LayoutParams(
        WRAP_CONTENT, WRAP_CONTENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, IDLE_FLAGS, PixelFormat.TRANSLUCENT,
    ).apply { title = "Freefall" }

    // Everything the bar can show. Each state makes some of it visible.
    private val mark = Eyes(context).apply {
        describe("Open Freefall")
        isClickable = true
        defaultFocusHighlightEnabled = false // It is square, and this is round.
        setOnClickListener { open() }
    }
    private val orb = Orb(context)
    private val stop = FrameLayout(context).apply {
        addView(orb, MATCH_PARENT, MATCH_PARENT)
        clipChildren = false
        tap("Stop") { actions.stop() }
    }
    private val wave = Wave(context)
    private val question = text(17f, 700).apply { setPadding(dp(18), dp(10), dp(18), 0) }
    private val title = text(17f, 700).apply {
        maxLines = 5
        movementMethod = ScrollingMovementMethod()
    }
    private val detail = text(15f, 600, Look.SOFT).apply {
        maxLines = 5
        movementMethod = ScrollingMovementMethod()
    }
    private val words = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(7), dp(4), dp(7))
        addView(title, MATCH_PARENT, WRAP_CONTENT)
        addView(detail, MATCH_PARENT, WRAP_CONTENT)
        // Tapping an answer or a problem starts the next request. Not on a long one, where a finger may be scrolling.
        val texts = listOf(title, detail)
        val next = View.OnClickListener {
            if (mode in listOf(Mode.RESULT, Mode.PROBLEM) && marks.isEmpty() && texts.none { it.canScrollVertically(1) || it.canScrollVertically(-1) }) open()
        }
        texts.forEach { it.setOnClickListener(next) }
    }
    private val input = EditText(context).apply {
        look(17f, 700)
        setHintTextColor(Look.SOFT)
        textCursorDrawable = GradientDrawable().apply { setColor(Look.YELLOW); setSize(dp(2), 0) }
        background = null
        setPadding(dp(18), dp(10), 0, dp(10))
        minHeight = dp(48)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 4
        imeOptions = EditorInfo.IME_ACTION_GO
        setRawInputType(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES)
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && !typing) show(mode, focus = true)
            false
        }
        setOnEditorActionListener { _, id, _ -> (id == EditorInfo.IME_ACTION_GO).also { if (it) send() } }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = typedOrNot()
        })
    }
    private val power = key(R.drawable.ic_power, "Turn off", 21, Look.SOFT) { show(Mode.TURN_OFF) }
    private val eye = key(R.drawable.ic_eye, "Show me how") { send(guide = true) }
    private val cross = key(R.drawable.ic_close, "Close") { crossed() }
    private val mainSymbol = ImageView(context)
    private var mainAction = {}
    private val main = FrameLayout(context).apply {
        addView(mainSymbol, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
        mainSymbol.setPadding(dp(7.5f), dp(7.5f), dp(7.5f), dp(7.5f))
        tap("") { mainAction() }
    }

    private val row = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        clipChildren = false // The orb's ripple goes a little beyond the button.
        addView(mark, dp(48), dp(48))
        addView(stop, dp(48), dp(48))
        addView(wave, LinearLayout.LayoutParams(dp(32), dp(26)).apply { marginStart = dp(18) })
        addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(input, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        listOf(power, eye, cross, main).forEach { addView(it, dp(44), dp(48)) }
    }
    private val light = EdgeLight(context)
    private val shell = Shell(dp(28).toFloat())
    private val pill = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        background = shell
        foreground = light
        elevation = dp(6).toFloat()
        addView(question, MATCH_PARENT, WRAP_CONTENT)
        addView(row, MATCH_PARENT, WRAP_CONTENT)
    }
    private val root = object : FrameLayout(context) {
        /** Back closes the bar while it has the keyboard. */
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_BACK || mode != Mode.OPEN) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP) close()
            return true
        }
    }.apply {
        // Room for the shadow, which would otherwise be cut off at the edge of the window.
        setPadding(dp(PAD), dp(PAD), dp(PAD), dp(PAD))
        clipToPadding = false
        clipChildren = false
        filterTouchesWhenObscured = true
        addView(pill, FrameLayout.LayoutParams(dp(48), WRAP_CONTENT, Gravity.END))
        setOnTouchListener { _, event ->
            // Beside the bar, within its window, is outside as well.
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE || event.actionMasked == MotionEvent.ACTION_DOWN) actions.touchedOutside(event.eventTime)
            false
        }
    }

    /** Takes the touches on the round button. The button itself is drawn by the bar's window. */
    private val grip = View(context).apply {
        setOnClickListener { if (mode == Mode.WORKING) stop.performClick() else open() }
        setOnTouchListener(Drag())
    }
    private val gripParams = LayoutParams(dp(48), dp(48), LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, IDLE_FLAGS, PixelFormat.TRANSLUCENT)
        .apply { title = "Freefall button" }

    /** Touches are Freefall's own at the moment, and meant for the app underneath. */
    private var passing = false
    private var back: Any? = null
    private var morph: ValueAnimator? = null

    /** Where the round button is, in pixels from the right and top edges. */
    private var position = settings.buttonPosition ?: (dp(12) to dp(48))

    /**
     * Catches a tap on the app while the user is typing. Touches on the keyboard also count as outside the bar, and
     * newer Android versions do not say where a touch landed, so the area above the keyboard gets a window of its own.
     */
    private val curtain = View(context).apply {
        visibility = View.GONE
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) close()
            true
        }
    }
    private val curtainParams = LayoutParams(
        MATCH_PARENT, 1, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP
        title = "Freefall curtain"
    }

    private val dot = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x66FF6B4A)
            setStroke(dp(3), Look.CORAL)
        }
        alpha = 0f
    }
    private val dotParams = LayoutParams(
        dp(56), dp(56), LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        title = "Freefall pointer"
    }

    private val marks = mutableListOf<View>()

    /** A task went well, and the round button has not smiled about it yet. */
    private var pleased = false

    fun attach() {
        if (attached) return
        windows.addView(curtain, curtainParams) // First, so that it lies under the bar.
        windows.addView(root, params)
        windows.addView(grip, gripParams)
        windows.addView(dot, dotParams)
        attached = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // The way newer versions report Back.
            back = OnBackInvokedCallback { if (mode == Mode.OPEN) close() }.also {
                root.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        }
        show(Mode.RESTING)
    }

    fun detach() {
        if (!attached) return
        attached = false
        morph?.cancel()
        shell.morph(null, 1f)
        clearMarks()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (back as? OnBackInvokedCallback)?.let { root.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it) }
        }
        // At once, without a fade: this also runs as the screen turns off.
        listOf(root, grip, dot, curtain).forEach(windows::removeViewImmediate)
    }

    fun open() {
        actions.opened()
        show(Mode.OPEN, focus = true)
    }

    /** Shows what was [heard] so far, or before that the [prompt], such as a question to answer. */
    fun listening(heard: String, prompt: String = "Listening…") {
        val going = mode == Mode.LISTENING && hearing
        hearing = heard.isNotBlank()
        if (going && hearing) {
            // New words arrive several times a second, and nothing else changes with them.
            title.text = heard
            return
        }
        if (hearing) {
            title.text = heard
            detail.text = ""
            detail.visible(false)
        } else {
            say(prompt)
        }
        show(Mode.LISTENING)
    }

    fun hear(decibels: Float) = wave.hear(decibels)

    fun working(step: String) {
        stop.describe("Stop. $step")
        if (mode == Mode.WORKING) {
            grip.describe("Stop. $step")
            return
        }
        orb.start()
        show(Mode.WORKING)
    }

    fun ask(text: String) {
        say(text)
        show(Mode.QUESTION)
    }

    /** Freefall needs an answer in the user's own words. */
    fun askForReply(text: String) {
        question.text = text
        input.setText("")
        show(Mode.REPLY, focus = true)
    }

    fun result(text: String) {
        if (mode == Mode.WORKING) {
            light.run(after = MORPH_MS)
            pleased = true
        }
        say(text)
        title.maxLines = 5
        // Do not sit on top of what the markers point at.
        val half = context.resources.displayMetrics.heightPixels / 2
        atBottom = marks.any { (it.layoutParams as LayoutParams).y < half }
        show(Mode.RESULT)
    }

    fun problem(text: String) {
        pleased = false
        say(text)
        show(Mode.PROBLEM)
    }

    /** Back to the round button. A half-typed request stays for next time. */
    fun close() {
        clearMarks()
        show(Mode.RESTING)
    }

    /** The user touched something else. */
    fun touchedOutside() {
        val idle = mode in listOf(Mode.OPEN, Mode.RESULT, Mode.PROBLEM, Mode.TURN_OFF)
        if (idle && marks.isEmpty() && !(typing && actions.keyboardTop() != null)) close()
    }

    /** The keyboard came, went or changed its height. */
    fun keyboardMoved() {
        val top = if (attached && typing && mode == Mode.OPEN) actions.keyboardTop() else null
        val height = top ?: 1
        curtain.visible(top != null)
        if (!attached || curtainParams.height == height) return
        curtainParams.height = height
        windows.updateViewLayout(curtain, curtainParams)
    }

    /** While a gesture runs, it must land on the app and not on this bar. */
    fun passThrough(on: Boolean) {
        if (passing == on) return
        passing = on
        shareTouches()
        if (!attached) return
        windows.updateViewLayout(root, params)
        windows.updateViewLayout(grip, gripParams)
    }

    fun pointAt(x: Float, y: Float) {
        if (!attached) return
        if (mode == Mode.WORKING) orb.tapped()
        dotParams.x = x.toInt() - dp(28)
        dotParams.y = y.toInt() - dp(28)
        windows.updateViewLayout(dot, dotParams)
        dot.animate().cancel()
        dot.alpha = 1f
        // Closes in on the place, then fades.
        dot.scaleX = 1f
        dot.scaleY = 1f
        dot.animate().scaleX(0.55f).scaleY(0.55f).setStartDelay(0).setDuration(180).withEndAction {
            dot.animate().alpha(0f).setStartDelay(220).setDuration(260).start()
        }.start()
    }

    /** A numbered marker for "show me how". It never takes touches, so the user can tap what it points at. */
    fun mark(x: Float, y: Float, label: String) {
        if (!attached) return
        val text = listOf("${marks.size + 1}", label).filter { it.isNotBlank() }.joinToString("  ")
        val view = text(15f, 700, Look.INK).apply {
            this.text = text
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply { setColor(Look.YELLOW); cornerRadius = dp(16).toFloat() }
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
        view.alpha = 0f
        windows.addView(view, place)
        view.animate().alpha(1f).setStartDelay(marks.size * 90L).setDuration(220).start()
        marks += view
    }

    /** Another screen came up, so the markers point at nothing now. The answer stays. */
    fun screenChanged() {
        if (mode != Mode.RESULT || marks.isEmpty()) return
        clearMarks()
        show(Mode.RESULT)
    }

    fun clearMarks() {
        marks.forEach(windows::removeView)
        marks.clear()
        atBottom = false
    }

    private fun send(guide: Boolean = false) {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        if (mode == Mode.REPLY) actions.reply(text) else actions.submit(text, guide)
    }

    private fun crossed() = when (mode) {
        Mode.LISTENING -> actions.stop()
        Mode.QUESTION -> actions.answer(false)
        else -> close()
    }

    /** The first sentence large, the rest smaller below it. */
    /** Whether the bar shows words of the user, and not a question of ours. */
    private var hearing = false

    private fun say(text: String) {
        val end = SENTENCE_END.find(text)?.range?.first?.plus(1) ?: text.length
        title.text = text.substring(0, end).trim()
        detail.text = text.substring(end).trim()
        title.scrollTo(0, 0)
        detail.scrollTo(0, 0)
        detail.visible(detail.text.isNotEmpty())
    }

    private fun show(next: Mode, focus: Boolean = false) {
        val fresh = mode != next
        mode = next
        // Only take the keyboard while the user is writing to Freefall, or typing would go here instead of the app.
        val hadKeyboard = typing
        typing = focus

        if (mode == Mode.RESTING && pleased) {
            pleased = false
            mark.smile()
        }
        mark.visible(mode == Mode.RESTING)
        stop.visible(mode == Mode.WORKING)
        wave.visible(mode == Mode.LISTENING)
        question.visible(mode == Mode.REPLY)
        input.visible(mode == Mode.OPEN || mode == Mode.REPLY)
        input.hint = if (mode == Mode.REPLY) "Your answer" else "Ask me"
        words.visible(mode in listOf(Mode.LISTENING, Mode.QUESTION, Mode.RESULT, Mode.PROBLEM, Mode.TURN_OFF))
        if (mode == Mode.TURN_OFF) say("Turn off? This also removes the permission. To use Freefall again, open the app.")
        // The user's own words stay on one line that keeps the newest in sight. A question is shown in full.
        val oneLine = mode == Mode.LISTENING && hearing
        title.setSingleLine(oneLine)
        title.ellipsize = if (oneLine) TextUtils.TruncateAt.START else null
        title.movementMethod = if (oneLine) null else ScrollingMovementMethod()
        title.text = title.text.toString() // Android never shortens a text that was set while it could scroll.
        if (!oneLine) title.maxLines = 5
        cross.visible(mode in listOf(Mode.LISTENING, Mode.QUESTION, Mode.PROBLEM, Mode.TURN_OFF) || mode == Mode.RESULT && marks.isNotEmpty())
        cross.describe(if (mode == Mode.QUESTION || mode == Mode.TURN_OFF) "No" else if (mode == Mode.LISTENING) "Cancel" else "Close")
        shell.skin = context.getDrawable(if (mode == Mode.QUESTION) R.drawable.bar_confirm else R.drawable.bar)
        mainButton()

        params.flags = if (typing) TYPING_FLAGS else IDLE_FLAGS
        shareTouches()
        grip.describe((if (mode == Mode.WORKING) stop else mark).contentDescription.toString())
        // Taps by an app do not count as use, so a long task would otherwise be cut short by the screen timeout.
        if (mode in listOf(Mode.LISTENING, Mode.WORKING, Mode.QUESTION)) params.flags = params.flags or LayoutParams.FLAG_KEEP_SCREEN_ON
        if (!typing) {
            input.clearFocus()
            if (attached && hadKeyboard) context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0)
        }
        flow(fresh)
        keyboardMoved()
        if (focus) {
            input.requestFocus()
            showKeyboard()
        }
    }

    /** Android ignores this until the window has the focus, which can take a moment, so it asks again if needed. */
    private fun showKeyboard(tries: Int = 6) {
        if (!typing || !attached || tries == 0 || actions.keyboardTop() != null) return
        context.getSystemService(InputMethodManager::class.java).showSoftInput(input, 0)
        input.postDelayed({ showKeyboard(tries - 1) }, 150)
    }

    /** The round button at the right end, whatever it does in this state. */
    private fun mainButton() {
        val typed = input.text.isNotBlank()
        power.visible(mode == Mode.OPEN && !typed)
        eye.visible(mode == Mode.OPEN && typed)
        main.visible(mode != Mode.RESTING && mode != Mode.WORKING)
        when (mode) {
            Mode.LISTENING -> main(R.drawable.ic_check_main, "Done talking") { actions.doneTalking() }
            Mode.QUESTION -> main(R.drawable.ic_check_main, "Yes", R.drawable.main_yellow) { actions.answer(true) }
            Mode.TURN_OFF -> main(R.drawable.ic_power_main, "Yes, turn off", R.drawable.main_coral) { actions.powerOff() }
            Mode.PROBLEM -> main(R.drawable.ic_retry_main, "Try again") { actions.retry() }
            else -> if (typed && mode != Mode.RESULT) main(R.drawable.ic_go_main, "Go") { send() } else main(R.drawable.ic_mic_main, "Talk") { actions.talk() }
        }
    }

    private fun main(symbol: Int, label: String, circle: Int = R.drawable.main_white, action: () -> Unit) {
        mainSymbol.symbol(symbol, Look.INK)
        mainSymbol.setBackgroundResource(circle)
        main.describe(label)
        mainAction = action
    }

    /** Swaps the symbols and nothing else: a new field would close the keyboard. */
    private fun typedOrNot() {
        if (mode != Mode.OPEN && mode != Mode.REPLY) return
        mainButton()
        flow(fresh = false)
    }

    private fun width(): Int {
        val wanted = if (mode == Mode.OPEN && input.text.isNotBlank()) 252 else mode.width
        return minOf(dp(wanted), context.resources.displayMetrics.widthPixels - dp(24))
    }

    /**
     * Puts the bar where the round button is, growing towards the middle of the screen and never over its edge. The window
     * itself always has room for the widest bar. If it changed its width, Android would show the old picture at the new
     * place for a moment, and the bar would twitch.
     */
    private fun place() {
        val screen = context.resources.displayMetrics
        val round = dp(48)
        val (right, top) = position
        val left = screen.widthPixels - right - round
        val fromLeft = left + round / 2 < screen.widthPixels / 2
        val width = width()
        val button = (if (fromLeft) left else right).coerceIn(dp(PAD), screen.widthPixels - round - dp(PAD))
        val near = if (small()) button else button.coerceIn(dp(12), maxOf(dp(12), screen.widthPixels - width - dp(12)))
        // Above the keyboard, wherever the button is.
        val y = if (typing) minOf(top, screen.heightPixels * 2 / 5) else top
        val side = if (fromLeft) Gravity.LEFT else Gravity.RIGHT

        params.gravity = (if (atBottom) Gravity.BOTTOM else Gravity.TOP) or side
        params.width = minOf(dp(WIDEST), screen.widthPixels)
        params.height = WRAP_CONTENT
        params.x = (button - dp(PAD)).coerceIn(0, screen.widthPixels - params.width)
        params.y = (if (atBottom) dp(64) else y) - dp(PAD)
        pill.layoutParams = (pill.layoutParams as FrameLayout.LayoutParams).apply {
            this.width = width
            gravity = side or Gravity.TOP
            val aside = near - dp(PAD) - params.x
            setMargins(if (fromLeft) aside else 0, 0, if (fromLeft) 0 else aside, 0)
        }
        row.gravity = Gravity.CENTER_VERTICAL or side

        gripParams.gravity = Gravity.TOP or side
        gripParams.x = button
        gripParams.y = top
        if (!attached) return
        windows.updateViewLayout(root, params)
        windows.updateViewLayout(grip, gripParams)
    }

    /** The bar is only a round button, resting or working. */
    private fun small() = mode == Mode.RESTING || mode == Mode.WORKING

    /** The window is wider than the round button and must not take taps from the app beside it, so [grip] takes them. */
    private fun shareTouches() {
        val watch = LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val none = LayoutParams.FLAG_NOT_TOUCHABLE
        params.flags = params.flags and (watch or none).inv() or (if (small()) none else watch) or (if (passing) none else 0)
        gripParams.flags = gripParams.flags and (watch or none).inv() or (if (small()) watch else none) or (if (passing) none else 0)
    }

    /** Moves the bar to its new shape and lets its body flow there from where it is now. [fresh] content fades in on the way. */
    private fun flow(fresh: Boolean) {
        val held = listOf(params.gravity, params.x, params.y)
        val old = Rect(shell.visible()).apply { offset(pill.left, pill.top) }
        val shown = attached && pill.width > 0
        morph?.cancel()
        shell.morph(null, 1f)
        place()
        if (!shown || held != listOf(params.gravity, params.x, params.y) || !ValueAnimator.areAnimatorsEnabled()) return

        val at = pill.layoutParams as FrameLayout.LayoutParams
        pill.measure(View.MeasureSpec.makeMeasureSpec(at.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val left = dp(PAD) + if (at.gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.LEFT) at.leftMargin
        else params.width - 2 * dp(PAD) - at.rightMargin - at.width
        if (!fresh && old == Rect(left, dp(PAD), left + at.width, dp(PAD) + pill.measuredHeight)) return

        params.height = maxOf(pill.measuredHeight, old.height()) + 2 * dp(PAD)
        windows.updateViewLayout(root, params)
        old.offset(-left, -dp(PAD))

        fun step(part: Float) {
            shell.morph(old, part)
            if (fresh) listOf(question, row).forEach { it.alpha = minOf(1f, part / 0.6f) }
        }
        pill.clipToOutline = true // Words must not show outside the body while it is still small.
        step(0f)
        morph = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = MORPH_MS
            interpolator = PathInterpolator(0.25f, 0.1f, 0.1f, 1f)
            addUpdateListener { step(it.animatedValue as Float) }
            doOnEnd { cut ->
                morph = null
                listOf(question, row).forEach { it.alpha = 1f }
                pill.clipToOutline = false
                if (cut) return@doOnEnd
                shell.morph(null, 1f)
                params.height = WRAP_CONTENT
                if (attached) windows.updateViewLayout(root, params)
            }
            start()
        }
    }

    private fun ValueAnimator.doOnEnd(work: (cut: Boolean) -> Unit) = addListener(object : AnimatorListenerAdapter() {
        private var cut = false

        override fun onAnimationCancel(animation: Animator) {
            cut = true
        }

        override fun onAnimationEnd(animation: Animator) = work(cut)
    })

    /** Moves the button with the finger. A touch that hardly moves is still a tap. */
    private inner class Drag : View.OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var fromX = 0f
        private var fromY = 0f
        private var start = 0 to 0
        private var moving = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fromX = event.rawX
                    fromY = event.rawY
                    start = position
                    moving = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - fromX
                    val dy = event.rawY - fromY
                    if (mode != Mode.RESTING || !moving && maxOf(abs(dx), abs(dy)) < slop) return true
                    if (!moving) morph?.end()
                    moving = true
                    val screen = context.resources.displayMetrics
                    position = (start.first - dx.toInt()).coerceIn(0, maxOf(0, screen.widthPixels - view.width)) to
                        (start.second + dy.toInt()).coerceIn(0, maxOf(0, screen.heightPixels - view.height))
                    place()
                }
                MotionEvent.ACTION_UP -> if (moving) settings.buttonPosition = position else view.performClick()
            }
            return true
        }
    }

    private fun text(size: Float, weight: Int, color: Int = Look.WHITE) = TextView(context).apply { look(size, weight, color) }

    private fun key(symbol: Int, label: String, size: Int = 24, color: Int = Look.WHITE, action: () -> Unit) = ImageView(context).apply {
        symbol(symbol, color)
        setPadding(dp((44 - size) / 2f), dp((48 - size) / 2f), dp((44 - size) / 2f), dp((48 - size) / 2f))
        tap(label, action)
    }

    private fun View.tap(label: String, action: () -> Unit) {
        describe(label)
        filterTouchesWhenObscured = true
        isClickable = true
        setOnClickListener { action() }
    }

    /** For screen readers, and as a hint on a long press. */
    private fun View.describe(label: String) {
        contentDescription = label
        tooltipText = label
    }

    private fun View.visible(on: Boolean) {
        visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun dp(value: Number) = Look.dp(context, value)

    private companion object {
        const val PAD = 8

        /** The widest bar, and room for it to keep off both edges. */
        const val WIDEST = 324
        const val MORPH_MS = 280L
        val SENTENCE_END = Regex("[.?!]\\s")
        const val TYPING_FLAGS = LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        const val IDLE_FLAGS = TYPING_FLAGS or LayoutParams.FLAG_NOT_FOCUSABLE
    }
}
