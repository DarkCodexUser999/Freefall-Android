package freefall.core

/**
 * Decides when the user has finished talking. Speech recognizers give up after a short silence, so this strings several of
 * their sessions together. After a short [pause] someone who understands the words is asked whether the request sounds
 * finished. Without an answer, a silence of [enough] milliseconds ends it. When it sounded cut off, the user gets [think].
 */
class Dictation(
    private val start: Long,
    private val pause: Long = 700,
    private val enough: Long = 2000,
    private val think: Long = 7000,
    private val patience: Long = 8000,
) {
    private val parts = mutableListOf<String>()
    private var current = ""
    private var lastWords = start
    private var voiceWithoutWords = false
    private var reportsWords = false
    private var unfinished = false
    private var asked = ""

    val text get() = (parts + current).filter { it.isNotBlank() }.joinToString(" ")

    /** The recognizer hears a voice. Not every phone reports words before the sentence is over. */
    fun voice() {
        voiceWithoutWords = !reportsWords // Otherwise it may be noise, and the words will tell.
    }

    fun words(partial: String, now: Long) {
        if (partial.isBlank() || partial == current) return
        reportsWords = true
        voiceWithoutWords = false
        unfinished = false
        current = partial
        lastWords = now
    }

    /** One recognizer session is over, with its final text or with nothing. */
    fun sessionEnded(final: String?, now: Long) {
        // Without words on the way there is no telling how long the silence has been, so it starts counting now.
        if (!final.isNullOrBlank() && current.isEmpty()) {
            lastWords = now
            unfinished = false
        }
        parts += if (final.isNullOrBlank()) current else final
        current = ""
        voiceWithoutWords = false
    }

    /** The words so far are clearly not all of it. */
    fun soundsUnfinished() {
        unfinished = true
    }

    /** The words to ask about, once per pause. Null while the user is talking or when they were asked about already. */
    fun toAskAbout(now: Long): String? {
        if (text.isEmpty() || voiceWithoutWords || now < lastWords + pause || Speech.same(text, asked)) return null
        asked = text
        return text
    }

    /** How long until there may be something to ask about. */
    fun untilPause(now: Long): Long = lastWords + pause - now

    /** How long to go on listening from [now]. Zero or less means the user is done. */
    fun remaining(now: Long): Long = when {
        voiceWithoutWords -> enough
        text.isEmpty() -> start + patience - now
        else -> lastWords + (if (unfinished) think else enough) - now
    }
}
