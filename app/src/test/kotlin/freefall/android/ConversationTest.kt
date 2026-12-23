package freefall.android

import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import freefall.core.Agent
import freefall.core.Command
import freefall.core.Device
import freefall.core.Host
import freefall.core.Observation
import freefall.core.Space
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.shadows.ShadowTextToSpeech
import org.robolectric.shadows.ShadowWindowManagerImpl

/** Talking with the whole service: ask, hear that it is done, ask the next thing. No model, only instant commands. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
class ConversationTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private lateinit var service: FreefallService

    @Before fun start() {
        val speech = ComponentName("speech", "speech.Service")
        shadowOf(context.packageManager).addServiceIfNotPresent(speech)
        shadowOf(context.packageManager).addIntentFilterForService(speech, IntentFilter(RecognitionService.SERVICE_INTERFACE))
        service = Robolectric.setupService(FreefallService::class.java)
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
    }

    @After fun end() {
        service.onUnbind(null)
    }

    /** Tasks run on their own threads, in real time, while the main thread's clock is simulated. */
    private fun pass(ms: Long) = repeat((ms / 100).toInt()) {
        Thread.sleep(5)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
    }

    private fun say(text: String) {
        shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()).triggerOnPartialResults(
            Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) },
        )
    }

    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun shown(v: View): Boolean = v.visibility == View.VISIBLE && (v.parent as? View)?.let(::shown) ?: true
    private fun onBar(): List<String> {
        val windows = (shadowOf(context.getSystemService(WindowManager::class.java)) as ShadowWindowManagerImpl).views
        val root = windows.first { (it.layoutParams as WindowManager.LayoutParams).title == "Freefall" }
        return all(root).filterIsInstance<TextView>().filter { shown(it) && it.text.isNotEmpty() }.map { it.text.toString() }
    }

    private val speaker get() = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())

    private fun firstRequest() {
        service.talk()
        speaker.onInitListener.onInit(TextToSpeech.SUCCESS)
        pass(300)
        say("go home")
        pass(1500)
    }

    @Test fun saysItIsDoneAndAsksForMore() {
        firstRequest()
        pass(2000)
        assertEquals("Anything else?", speaker.spokenTextList.last())
        assertEquals(listOf("Anything else?"), onBar()) // Listening again.
        val answers = speaker.spokenTextList.size
        say("go back")
        pass(4000)
        assertTrue(speaker.spokenTextList.size > answers)
        pass(7000) // Nobody answers, so it stops listening and shows the last answer.
        assertFalse("Anything else?" in onBar())
        assertTrue(onBar().isNotEmpty())
    }

    @Test fun noThanksEndsIt() {
        firstRequest()
        pass(2000)
        say("no thanks")
        pass(4000)
        assertEquals(emptyList<String>(), onBar())
    }

    @Test fun touchingThePhoneEndsItToo() {
        firstRequest()
        pass(2000)
        service.touchedOutside(Long.MAX_VALUE)
        assertEquals(emptyList<String>(), onBar())
        assertTrue(shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()).isDestroyed)
    }

    private fun askYesOrNo(answer: String): String {
        service.talk()
        speaker.onInitListener.onInit(TextToSpeech.SUCCESS)
        pass(300)
        val field = FreefallService::class.java.getDeclaredField("host").apply { isAccessible = true }
        val host = field.get(service) as Host
        FreefallService::class.java.getDeclaredField("aloud").apply { isAccessible = true }.set(service, true)
        FreefallService::class.java.getDeclaredField("agent").apply { isAccessible = true }
            .set(service, Agent(Nothing, host, null, Space.PIXELS))
        var result = "waiting"
        Thread { result = host.confirm("Tap \"Send\"?").toString() }.start()
        pass(500)
        assertTrue(speaker.spokenTextList.last().startsWith("Tap \"Send\"?"))
        say(answer)
        pass(3000)
        return result
    }

    private object Nothing : Device {
        override fun glance() = observe()
        override fun observe() = Observation(1, 1, null, "", emptyList())
        override fun picture(): String? = null
        override fun perform(command: Command, screen: Observation): String? = null
        override fun point(x: Int, y: Int, label: String) = Unit
    }

    @Test fun aQuestionCanBeAnsweredAloud() {
        assertEquals("true", askYesOrNo("yes"))
        assertEquals("false", askYesOrNo("no"))
    }

    @Test fun anUnclearAnswerIsNotAYes() {
        assertEquals("waiting", askYesOrNo("yes but later"))
    }
}
