package freefall.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech

/** Speech in and out, with whatever speech services the phone has. Runs on the main thread. */
class Voice(private val context: Context, private val events: Events) {
    interface Events {
        fun hearing(partial: String)
        fun heard(text: String)
        fun failed(reason: String)
    }

    private var recognizer: SpeechRecognizer? = null
    private var speaker: TextToSpeech? = null
    private var speakerReady = false
    private var waiting: String? = null

    fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            events.failed("This phone has no speech recognition. You can type instead.")
            return
        }
        cancel()
        speaker?.stop()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(Listener())
            startListening(intent)
        }
        events.hearing("")
    }

    fun cancel() {
        recognizer?.destroy()
        recognizer = null
    }

    fun speak(text: String) {
        waiting = text
        if (speaker == null) {
            speaker = TextToSpeech(context) { status ->
                speakerReady = status == TextToSpeech.SUCCESS
                sayWaiting()
            }
        } else {
            sayWaiting()
        }
    }

    fun quiet() {
        waiting = null
        speaker?.stop()
    }

    fun close() {
        cancel()
        speaker?.shutdown()
        speaker = null
    }

    private fun sayWaiting() {
        if (!speakerReady) return
        waiting?.let { speaker?.speak(it, TextToSpeech.QUEUE_ADD, null, "reply") }
        waiting = null
    }

    private inner class Listener : RecognitionListener {
        override fun onPartialResults(results: Bundle?) = best(results)?.let(events::hearing) ?: Unit

        override fun onResults(results: Bundle?) {
            cancel()
            val text = best(results)
            if (text == null) events.failed("I didn't catch that.") else events.heard(text)
        }

        override fun onError(error: Int) {
            cancel()
            events.failed(
                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow the microphone in the Freefall app first."
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't catch that."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition needs a connection."
                    else -> "Speech recognition stopped (error $error). You can type instead."
                },
            )
        }

        private fun best(results: Bundle?) =
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
