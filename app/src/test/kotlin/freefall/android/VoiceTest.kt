package freefall.android

import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.shadows.ShadowTextToSpeech

/** Talking and listening, with a simulated recognizer and speaker. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
class VoiceTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val events = mutableListOf<String>()
    private val voice = Voice(context, object : Voice.Events {
        override fun hearing(partial: String) = Unit
        override fun loudness(decibels: Float) = Unit
        override fun heard(text: String) { events += "heard $text" }
        override fun failed(reason: String) { events += "failed $reason" }
    })

    @Before fun aPhoneWithSpeechRecognition() {
        val service = ComponentName("speech", "speech.Service")
        shadowOf(context.packageManager).addServiceIfNotPresent(service)
        shadowOf(context.packageManager).addIntentFilterForService(service, IntentFilter(RecognitionService.SERVICE_INTERFACE))
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun recognizer() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    private fun words(text: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }

    @Test fun aPauseInTheMiddleIsFine() {
        voice.listen(); pass(500)
        recognizer().triggerOnPartialResults(words("open YouTube")); pass(700)
        recognizer().triggerOnResults(words("open YouTube")); pass(800)
        recognizer().triggerOnPartialResults(words("and search")); pass(700)
        assertEquals(emptyList<String>(), events)
        recognizer().triggerOnResults(words("and search for cats")); pass(4000)
        assertEquals(listOf("heard open YouTube and search for cats"), events)
    }

    @Test fun doneDoesNotWaitForSilence() {
        voice.listen(); pass(300)
        recognizer().triggerOnPartialResults(words("go ho")); pass(100)
        voice.done()
        recognizer().triggerOnResults(words("go home")); pass(0)
        assertEquals(listOf("heard go home"), events)
        pass(10_000)
        assertEquals(1, events.size)
    }

    @Test fun doneWorksWhenTheRecognizerSaysNothingMore() {
        voice.listen(); pass(300)
        recognizer().triggerOnPartialResults(words("go home"))
        voice.done(); pass(2000)
        assertEquals(listOf("heard go home"), events)
    }

    @Test fun silenceAndErrors() {
        voice.listen(); pass(5000)
        recognizer().triggerOnError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT); pass(1000)
        assertEquals(emptyList<String>(), events) // Still time to start talking.
        pass(5000)
        voice.listen(); pass(100)
        recognizer().triggerOnError(SpeechRecognizer.ERROR_NETWORK); pass(100)
        assertEquals(listOf("failed I didn't catch that.", "failed Speech recognition needs a connection."), events)
    }

    @Test fun cancelIsFinal() {
        voice.listen(); pass(100)
        recognizer().triggerOnPartialResults(words("go home"))
        voice.cancel(); pass(10_000)
        assertEquals(emptyList<String>(), events)
    }

    @Test fun speaksInOrderAndThenCarriesOn() {
        voice.speak("One"); voice.speak("Two") { events += "then" }
        val speaker = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
        speaker.onInitListener.onInit(TextToSpeech.SUCCESS)
        pass(1000)
        assertEquals(listOf("One", "Two"), speaker.spokenTextList)
        assertEquals(listOf("then"), events)
    }
}
