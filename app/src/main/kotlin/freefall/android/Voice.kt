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
import freefall.core.Speech

/** Speech in and out, with whatever speech services the phone has. Runs on the main thread. */
class Voice(private val context: Context, private val events: Events) {
    interface Events {
        fun hearing(partial: String)
        fun loudness(decibels: Float)

        /** A pause in the talking. Answer with [finished] or [goOn], or not at all, and the length of the silence decides. */
        fun paused(text: String)
        fun heard(text: String)

        /** The user had more to say after all. The full text follows as [heard]. */
        fun resumed()

        /** Nobody said anything, after a [listen] that did not insist. */
        fun silence()
        fun failed(reason: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var dictation: Dictation? = null
    private var finishing = false
    private var insist = true
    private var busyRetries = 0

    /** What was handed over as the request. The microphone stays open a little longer, in case there is more. */
    private var accepted: String? = null
    private var extended = false

    private var speaker: TextToSpeech? = null
    private var speakerReady = false
    private val waiting = mutableListOf<Pair<String, (() -> Unit)?>>()
    private val afterwards = mutableMapOf<String, () -> Unit>()
    private var spoken = 0

    /** With [insist] false, hearing nothing is fine: that is somebody with no more to ask. */
    fun listen(insist: Boolean = true) {
        cancel()
        quiet()
        this.insist = insist
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            fail("This phone has no speech recognition. You can type instead.")
            return
        }
        prepareSpeaker() // Starting it takes a moment, and the reply will be read aloud.
        val now = SystemClock.elapsedRealtime()
        dictation = if (insist) Dictation(now) else Dictation(now, patience = FOLLOW_UP_MS)
        startSession()
        events.hearing("")
    }

    val listening get() = dictation != null

    /** How long ago the last word was heard. */
    val quietFor get() = dictation?.quietFor(SystemClock.elapsedRealtime())

    private fun fail(reason: String) = if (insist) events.failed(reason) else events.silence()

    /** The user says they are done: use what was heard, without waiting for silence. */
    fun done() {
        if (dictation == null || finishing || accepted != null) return
        finishing = true
        main.removeCallbacks(tick)
        recognizer?.stopListening() // Its last words are still on the way.
        main.postDelayed(finish, LAST_WORDS_MS)
    }

    /** [text] makes sense as it stands. Ignored when the user has gone on talking since. */
    fun finished(text: String) {
        val listening = dictation ?: return
        if (finishing || accepted != null || !Speech.same(listening.text, text)) return
        val wait = listening.untilSettled(SystemClock.elapsedRealtime())
        main.removeCallbacks(settled)
        complete = text
        if (wait > 0) main.postDelayed(settled, wait) else accept(listening.text)
    }

    private var complete = ""
    private val settled = Runnable { finished(complete) }

    /** [text] is clearly not all of it. */
    fun goOn(text: String) {
        val listening = dictation ?: return
        if (finishing || accepted != null || !Speech.same(listening.text, text)) return
        listening.soundsUnfinished()
        keepTime()
    }

    private fun accept(text: String) {
        accepted = text
        extended = false
        main.removeCallbacks(tick)
        main.removeCallbacks(settled)
        // The longer it has been quiet already, the less likely it is that more follows. The reply waits for this.
        val quiet = dictation?.quietFor(SystemClock.elapsedRealtime()) ?: 0
        main.postDelayed(close, (LINGER_MS - quiet).coerceAtLeast(LINGER_AT_LEAST_MS))
        events.heard(text)
    }

    /** Lets go of the microphone, also in the moments after a request was handed over. */
    fun cancel() {
        dictation = null
        finishing = false
        busyRetries = 0
        accepted = null
        listOf(tick, finish, restart, close, settled).forEach(main::removeCallbacks)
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
        keepTime()
    }

    /** Sets the clock for whatever comes first: a pause worth asking about, or a silence that ends it. */
    private fun keepTime() {
        main.removeCallbacks(tick)
        val listening = dictation ?: return
        if (finishing || accepted != null) return
        val now = SystemClock.elapsedRealtime()
        val pause = listening.untilPause(now)
        main.postDelayed(tick, (if (pause > 0) minOf(pause, listening.remaining(now)) else listening.remaining(now)).coerceAtLeast(0))
    }

    private val tick = Runnable {
        val listening = dictation ?: return@Runnable
        val now = SystemClock.elapsedRealtime()
        if (listening.remaining(now) > 0) {
            val words = listening.toAskAbout(now)
            keepTime()
            if (words != null) events.paused(words)
        } else if (listening.text.isEmpty()) {
            done()
        } else {
            accept(listening.text)
        }
    }
    private val restart = Runnable { if (dictation != null) startSession() }
    private val close = Runnable {
        cancel()
        sayWaiting()
    }
    private val finish = Runnable {
        val text = dictation?.text ?: return@Runnable
        cancel()
        if (text.isEmpty()) fail("I didn't catch that.") else events.heard(text)
    }

    private fun sessionEnded(final: String?) {
        val now = SystemClock.elapsedRealtime()
        val listening = dictation ?: return
        listening.sessionEnded(final, now)
        if (accepted != null) {
            if (!goesOn()) startSession()
        } else if (finishing || listening.remaining(now) <= 0) {
            main.removeCallbacks(finish)
            finish.run()
        } else {
            startSession()
        }
    }

    /** After the request was handed over: is there more of it now? */
    private fun goesOn(): Boolean {
        val before = accepted ?: return false
        val now = dictation?.text ?: return false
        if (Speech.words(now) <= Speech.words(before)) return false
        accepted = null
        main.removeCallbacks(close)
        waiting.clear() // What was to be said about the first half.
        events.resumed()
        events.hearing(now)
        keepTime()
        return true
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
                if (!speakerReady) {
                    // No voice on this phone: the bar shows the words, and the conversation goes on without them.
                    speaker = null
                    waiting.mapNotNull { it.second }.also { waiting.clear() }.forEach { it() }
                    return@post
                }
                speaker?.setOnUtteranceProgressListener(Progress())
                sayWaiting()
            }
        }
    }

    private fun sayWaiting() {
        // Not into an open microphone, and not over the user's next words.
        if (!speakerReady || accepted != null) return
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
            if (old) return
            dictation?.voice()
            if (accepted != null && !extended) {
                // Somebody is talking: wait for the words. Once, because it may be a television.
                extended = true
                main.removeCallbacks(close)
                main.postDelayed(close, VOICE_MS)
            }
        }

        override fun onPartialResults(results: Bundle?) {
            val words = best(results)
            if (old || words == null) return
            dictation?.words(words, SystemClock.elapsedRealtime())
            if (accepted != null) {
                goesOn()
                return
            }
            events.hearing(dictation?.text.orEmpty())
            keepTime()
        }

        override fun onResults(results: Bundle?) {
            if (!old) sessionEnded(best(results))
        }

        override fun onError(error: Int) {
            if (old) return
            if (accepted != null) {
                close.run()
                return
            }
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
            fail(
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

        /** How long after the last word more of the request may still come. */
        const val LINGER_MS = 2200L
        const val LINGER_AT_LEAST_MS = 600L

        /** How long to wait for words once somebody is heard talking. */
        const val VOICE_MS = 1500L
        const val FOLLOW_UP_MS = 6000L
    }
}
