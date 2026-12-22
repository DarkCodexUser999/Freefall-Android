package freefall.android

import android.content.Context
import android.os.Looper
import android.view.Gravity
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
    private lateinit var bar: Bar

    @Before fun setUp() {
        bar = Bar(context, Settings(context), object : Bar.Actions {
            override fun submit(text: String, guide: Boolean) { calls += if (guide) "explain $text" else "do $text" }
            override fun reply(text: String) { calls += "reply $text" }
            override fun talk() { calls += "talk" }
            override fun doneTalking() { calls += "done talking" }
            override fun opened() { calls += "opened" }
            override fun stop() { calls += "stop" }
            override fun answer(yes: Boolean) { calls += "answer $yes" }
            override fun touchedOutside(at: Long) { calls += "outside" }
        })
        bar.attach()
    }

    private fun windows() = (shadowOf(context.getSystemService(WindowManager::class.java)) as ShadowWindowManagerImpl).views
    private fun root() = windows().first()
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun shown(v: View): Boolean = v.visibility == View.VISIBLE && (v.parent as? View)?.let(::shown) ?: true
    private fun visibleTexts() = all(root()).filterIsInstance<TextView>().filter { it !is EditText && shown(it) }.map { it.text.toString() }
    private fun tap(text: String) = all(root()).filterIsInstance<TextView>().first { shown(it) && it.text.toString() == text }.performClick()
    private fun type(text: String) = all(root()).filterIsInstance<EditText>().single().setText(text)
    private fun takesKeyboard() =
        (root().layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0
    private fun takesTouches() =
        (root().layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0

    @Test fun goAndExplain() {
        assertEquals(listOf("◢"), visibleTexts())
        assertFalse(takesKeyboard())
        bar.open()
        assertTrue(takesKeyboard())
        type("open maps"); tap("Go")
        type("where is wifi"); tap("Explain")
        type("  "); tap("Go")
        assertEquals(listOf("opened", "do open maps", "explain where is wifi"), calls)
    }

    @Test fun questions() {
        bar.ask("Send it?")
        assertEquals(listOf("Send it?", "No", "Yes"), visibleTexts())
        assertFalse(takesKeyboard())
        tap("Yes")
        bar.askForReply("Which one?")
        assertTrue(takesKeyboard())
        type("the blue one"); tap("Send")
        assertEquals(listOf("answer true", "reply the blue one"), calls)
    }

    @Test fun listeningHasADoneButton() {
        bar.listening("open maps")
        assertEquals(listOf("open maps", "Cancel", "Done"), visibleTexts())
        assertFalse(takesKeyboard())
        tap("Done")
        assertEquals(listOf("done talking"), calls)
    }

    @Test fun aResultGivesTheKeyboardBack() {
        bar.open()
        bar.working("Tapping")
        assertEquals(listOf("Tapping", "Stop"), visibleTexts())
        bar.result("Done.")
        assertFalse(takesKeyboard())
        assertTrue("Done." in visibleTexts())
    }

    @Test fun gesturesPassThroughTheBar() {
        bar.passThrough(true)
        assertFalse(takesTouches())
        bar.passThrough(false)
        assertTrue(takesTouches())
    }

    @Test fun markersComeAndGo() {
        val before = windows().size
        bar.mark(10f, 10f, "Tap here")
        bar.mark(500f, 300f, "")
        assertEquals(listOf("1  Tap here", "2"), windows().drop(before).map { (it as TextView).text.toString() })
        bar.clearMarks()
        assertEquals(before, windows().size)
        bar.detach()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, windows().size)
    }

    @Test fun theAnswerMovesOutOfTheWayOfItsMarkers() {
        fun atBottom() = (root().layoutParams as WindowManager.LayoutParams).gravity and Gravity.BOTTOM == Gravity.BOTTOM
        bar.mark(10f, 10f, "Tap here")
        bar.result("Tap the first row.")
        assertTrue(atBottom())
        bar.close()
        assertFalse(atBottom())
    }
}
