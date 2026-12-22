package freefall.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import freefall.core.Dictation

/** Speech in and out, with whatever speech services the phone has. Runs on the main thread. */
class Voice(private val context: Context, private val events: Events) {
    interface Events {
        fun hearing(partial: String)
        fun loudness(decibels: Float)
        fun heard(text: String)
        fun failed(reason: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var dictation: Dictation? = null
    private var finishing = false
    private var busyRetries = 0

    private var speaker: TextToSpeech? = null
    private var speakerReady = false
    private val waiting = mutableListOf<Pair<String, (() -> Unit)?>>()
    private val afterwards = mutableMapOf<String, () -> Unit>()
    private var spoken = 0

    fun listen() {
        cancel()
        quiet()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            events.failed("This phone has no speech recognition. You can type instead.")
            return
        }
        prepareSpeaker() // Starting it takes a moment, and the reply will be read aloud.
        dictation = Dictation(SystemClock.elapsedRealtime())
        startSession()
        events.hearing("")
    }

    /** The user says they are done: use what was heard, without waiting for silence. */
    fun done() {
        if (dictation == null || finishing) return
        finishing = true
        main.removeCallbacks(silence)
        recognizer?.stopListening() // Its last words are still on the way.
        main.postDelayed(finish, LAST_WORDS_MS)
    }

    fun cancel() {
        dictation = null
        finishing = false
        busyRetries = 0
        main.removeCallbacks(silence)
        main.removeCallbacks(finish)
        main.removeCallbacks(restart)
        recognizer?.destroy()
        recognizer = null
    }

    private fun startSession() {
        recognizer?.destroy()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // Some phones respect these and some ignore them; Dictation covers both.
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(Listener())
            startListening(intent)
        }
        waitForSilence()
    }

    private fun waitForSilence() {
        main.removeCallbacks(silence)
        val left = dictation?.remaining(SystemClock.elapsedRealtime()) ?: return
        if (!finishing) main.postDelayed(silence, left.coerceAtLeast(0))
    }

    private val silence = Runnable {
        val left = dictation?.remaining(SystemClock.elapsedRealtime()) ?: return@Runnable
        if (left > 0) waitForSilence() else done()
    }
    private val restart = Runnable { if (dictation != null) startSession() }
    private val finish = Runnable {
        val text = dictation?.text ?: return@Runnable
        cancel()
        if (text.isEmpty()) events.failed("I didn't catch that.") else events.heard(text)
    }

    private fun sessionEnded(final: String?) {
        val now = SystemClock.elapsedRealtime()
        val heard = dictation ?: return
        heard.sessionEnded(final, now)
        if (finishing || heard.remaining(now) <= 0) {
            main.removeCallbacks(finish)
            finish.run()
        } else {
            startSession()
        }
    }

    /** Reads [text] aloud after anything already being read, then calls [then], unless [quiet] comes first. */
    fun speak(text: String, then: (() -> Unit)? = null) {
        if (text.isBlank()) return
        waiting += text to then
        prepareSpeaker()
        sayWaiting()
    }

    fun quiet() {
        waiting.clear()
        afterwards.clear()
        speaker?.stop()
    }

    fun close() {
        cancel()
        quiet()
        speaker?.shutdown()
        speaker = null
        speakerReady = false
    }

    private fun prepareSpeaker() {
        if (speaker != null) return
        speaker = TextToSpeech(context) { status ->
            main.post {
                speakerReady = status == TextToSpeech.SUCCESS
                speaker?.setOnUtteranceProgressListener(Progress())
                sayWaiting()
            }
        }
    }

    private fun sayWaiting() {
        if (!speakerReady) return
        for ((text, then) in waiting) {
            val id = "reply ${spoken++}"
            if (then != null) afterwards[id] = then
            speaker?.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        }
        waiting.clear()
    }

    private inner class Progress : UtteranceProgressListener() {
        override fun onStart(id: String?) = Unit
        override fun onDone(id: String?) {
            main.post { afterwards.remove(id)?.invoke() }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) {
            main.post { afterwards.remove(id) }
        }
    }

    private inner class Listener : RecognitionListener {
        /** A session that was replaced can still report. */
        private val session = sessions++
        private val old get() = session != sessions - 1 || dictation == null

        override fun onBeginningOfSpeech() {
            if (!old) dictation?.voice()
        }

        override fun onPartialResults(results: Bundle?) {
            val words = best(results)
            if (old || words == null) return
            dictation?.words(words, SystemClock.elapsedRealtime())
            events.hearing(dictation?.text.orEmpty())
            waitForSilence()
        }

        override fun onResults(results: Bundle?) {
            if (!old) sessionEnded(best(results))
        }

        override fun onError(error: Int) {
            if (old) return
            val nothingHeard = dictation?.text.isNullOrEmpty()
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> sessionEnded(null)
                // The one before may not have let go of the microphone yet.
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT ->
                    if (!finishing && busyRetries++ < 3) main.postDelayed(restart, 200) else end(error, nothingHeard)
                else -> end(error, nothingHeard)
            }
        }

        private fun end(error: Int, nothingHeard: Boolean) {
            if (!nothingHeard) {
                finish.run()
                return
            }
            cancel()
            events.failed(
                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow the microphone in the Freefall app first."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition needs a connection."
                    else -> "Speech recognition stopped (error $error). You can type instead."
                },
            )
        }

        private fun best(results: Bundle?) =
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onRmsChanged(rmsdB: Float) {
            if (!old) events.loudness(rmsdB)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private var sessions = 0

    private companion object {
        const val SILENCE_MS = 2000L
        const val LAST_WORDS_MS = 1500L
    }
}
