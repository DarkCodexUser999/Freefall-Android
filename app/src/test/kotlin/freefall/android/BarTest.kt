package freefall.android

import android.content.Context
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWindowManagerImpl

/** The floating bar's states, on a simulated Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
class BarTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val calls = mutableListOf<String>()
    private val settings = Settings(context)
    private var keyboard: Int? = null
    private lateinit var bar: Bar

    @Before fun setUp() {
        bar = Bar(context, settings, object : Bar.Actions {
            override fun submit(text: String, guide: Boolean) { calls += if (guide) "explain $text" else "do $text" }
            override fun reply(text: String) { calls += "reply $text" }
            override fun talk() { calls += "talk" }
            override fun doneTalking() { calls += "done talking" }
            override fun opened() { calls += "opened" }
            override fun stop() { calls += "stop" }
            override fun answer(yes: Boolean) { calls += "answer $yes" }
            override fun retry() { calls += "retry" }
            override fun powerOff() { calls += "power off" }
            override fun touchedOutside(at: Long) { calls += "outside" }
            override fun keyboardTop() = keyboard
        })
        bar.attach()
    }

    private fun windows() = (shadowOf(context.getSystemService(WindowManager::class.java)) as ShadowWindowManagerImpl).views
    private fun window(title: String) = windows().first { params(it).title == title }
    private fun params(v: View) = v.layoutParams as WindowManager.LayoutParams
    private fun root() = window("Freefall")
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun shown(v: View): Boolean = v.visibility == View.VISIBLE && (v.parent as? View)?.let(::shown) ?: true
    private fun buttons() = all(root()).filter { it.hasOnClickListeners() && shown(it) && it !is TextView }
    private fun names() = buttons().map { it.contentDescription.toString() }
    private fun texts() = all(root()).filterIsInstance<TextView>().filter { it !is EditText && shown(it) }.map { it.text.toString() }
    private fun tap(name: String) = buttons().first { it.contentDescription == name }.performClick()
    private fun type(text: String) = all(root()).filterIsInstance<EditText>().single().setText(text)
    private fun flag(flag: Int) = params(root()).flags and flag != 0
    private fun takesKeyboard() = !flag(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    private fun resting() = names() == listOf("Open Freefall")

    @Test fun goAndShowMeHow() {
        assertTrue(resting())
        assertFalse(takesKeyboard())
        tap("Open Freefall")
        assertTrue(takesKeyboard())
        assertEquals(listOf("Turn off", "Talk"), names())
        type("open maps")
        assertEquals(listOf("Show me how", "Go"), names())
        tap("Go")
        type("where is wifi"); tap("Show me how")
        type("  "); tap("Talk")
        assertEquals(listOf("opened", "do open maps", "explain where is wifi", "talk"), calls)
    }

    @Test fun questions() {
        bar.ask("Tap \"OK\"? The dialog says: Delete 3 photos")
        assertEquals(listOf("Tap \"OK\"?", "The dialog says: Delete 3 photos"), texts())
        assertEquals(listOf("No", "Yes"), names())
        assertFalse(takesKeyboard())
        tap("Yes"); tap("No")
        bar.askForReply("Which one?")
        assertTrue(takesKeyboard())
        type("the blue one"); tap("Go")
        assertEquals(listOf("answer true", "answer false", "reply the blue one"), calls)
    }

    @Test fun listening() {
        bar.listening("open YouTube and search for cats")
        assertEquals(listOf("open YouTube and search for cats"), texts())
        assertEquals(listOf("Cancel", "Done talking"), names())
        bar.listening("", "Which Anna do you mean, Anna Berg or Anna Lund?")
        assertEquals(listOf("Which Anna do you mean, Anna Berg or Anna Lund?"), texts())
        bar.touchedOutside()
        assertEquals(listOf("Cancel", "Done talking"), names())
        tap("Done talking"); tap("Cancel")
        assertEquals(listOf("done talking", "stop"), calls)
    }

    @Test fun workingIsOneStopButton() {
        bar.open()
        bar.working("Tapping")
        assertEquals(listOf("Stop. Tapping"), names())
        assertTrue(flag(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON))
        bar.result("Done.")
        assertFalse(takesKeyboard())
        assertFalse(flag(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON))
        assertEquals(listOf("Done."), texts())
    }

    @Test fun tappingAnAnswerStartsTheNextRequest() {
        for (show in listOf<(String) -> Unit>(bar::result, bar::problem, bar::ask)) {
            show("Opened Netflix.")
            all(root()).filterIsInstance<TextView>().first { it.text.toString() == "Opened Netflix." }.performClick()
        }
        assertEquals(listOf("opened", "opened"), calls) // Not on a question: that needs a yes or a no.
        assertEquals(listOf("No", "Yes"), names())
    }

    @Test fun problemsCanBeTriedAgain() {
        bar.problem("Google Gemini is too busy right now (error 503). Try again in a minute.")
        assertEquals(listOf("Google Gemini is too busy right now (error 503).", "Try again in a minute."), texts())
        tap("Try again"); tap("Close")
        assertEquals(listOf("retry"), calls)
        assertTrue(resting())
    }

    @Test fun turningOffAsksOnce() {
        bar.open(); tap("Turn off")
        assertEquals("Turn off?", texts().first())
        tap("No")
        assertTrue(resting())
        bar.open(); tap("Turn off"); tap("Yes, turn off")
        assertEquals("power off", calls.last())
    }

    @Test fun aTouchElsewhereClosesIt() {
        bar.open(); type("half a requ")
        keyboard = 500
        bar.keyboardMoved()
        bar.touchedOutside() // Android also reports touches on the keyboard.
        assertFalse(resting())
        assertEquals(500, params(window("Freefall curtain")).height)
        keyboard = null
        bar.touchedOutside()
        assertTrue(resting())
        bar.open()
        assertEquals(listOf("Show me how", "Go"), names()) // The half-typed request is still there.
        root().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        assertTrue(resting())
    }

    @Test fun gesturesPassThroughTheBar() {
        bar.passThrough(true)
        assertTrue(flag(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE))
        bar.result("Almost there.")
        assertTrue(flag(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE))
        bar.passThrough(false)
        assertFalse(flag(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE))
    }

    @Test fun markersStayWhileTheUserFollowsThem() {
        val before = windows().size
        bar.mark(10f, 10f, "Tap here")
        bar.mark(500f, 300f, "")
        assertEquals(listOf("1  Tap here", "2"), windows().drop(before).map { (it as TextView).text.toString() })
        bar.result("Tap the first row.")
        assertEquals(Gravity.BOTTOM, params(root()).gravity and Gravity.VERTICAL_GRAVITY_MASK) // Out of their way.
        bar.touchedOutside()
        assertEquals(before + 2, windows().size)
        tap("Close")
        assertEquals(before, windows().size)
        assertEquals(Gravity.TOP, params(root()).gravity and Gravity.VERTICAL_GRAVITY_MASK)
        bar.detach()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, windows().size)
    }

    @Test fun opensTowardsTheMiddleOfTheScreen() {
        val screen = context.resources.displayMetrics.widthPixels
        fun side() = params(root()).gravity and Gravity.HORIZONTAL_GRAVITY_MASK
        bar.open()
        assertEquals(Gravity.RIGHT, side())
        bar.close()
        bar.detach()
        settings.buttonPosition = screen - 48 to 100 // At the left edge.
        setUp()
        bar.open()
        assertEquals(Gravity.LEFT, side())
        assertTrue(params(root()).x >= 0)
        assertTrue(params(root()).x + params(root()).width <= screen)
    }

    @Test fun onlyTheRoundButtonTakesTouchesWhileItRests() {
        val grip = window("Freefall button")
        fun takesTouches(v: View) = params(v).flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0
        val width = params(root()).width
        assertTrue(takesTouches(grip) && !takesTouches(root()))
        grip.performClick()
        assertFalse(resting())
        assertTrue(takesTouches(root()) && !takesTouches(grip))
        bar.working("Tapping")
        assertTrue(takesTouches(grip) && !takesTouches(root()))
        grip.performClick()
        assertEquals("stop", calls.last())
        bar.result("Done.")
        assertEquals(width, params(root()).width) // A window that changes its width makes the bar twitch.
    }
}
