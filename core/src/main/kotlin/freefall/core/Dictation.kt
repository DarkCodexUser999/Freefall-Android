package freefall.core

/**
 * Decides when the user has finished talking. Speech recognizers give up after a short silence, so this strings
 * several of their sessions together until nobody has said anything for [pause] milliseconds, or less when what they said
 * is already a complete short command.
 */
class Dictation(private val start: Long, private val pause: Long = 2000, private val patience: Long = 8000) {
    private val parts = mutableListOf<String>()
    private var current = ""
    private var lastWords = start
    private var voiceWithoutWords = false
    private var reportsWords = false

    val text get() = (parts + current).filter { it.isNotBlank() }.joinToString(" ")

    /** The recognizer hears a voice. Not every phone reports words before the sentence is over. */
    fun voice() {
        voiceWithoutWords = !reportsWords // Otherwise it may be noise, and the words will tell.
    }

    fun words(partial: String, now: Long) {
        if (partial.isBlank() || partial == current) return
        reportsWords = true
        voiceWithoutWords = false
        current = partial
        lastWords = now
    }

    /** One recognizer session is over, with its final text or with nothing. */
    fun sessionEnded(final: String?, now: Long) {
        // Without words on the way there is no telling how long the silence has been, so it starts counting now.
        if (!final.isNullOrBlank() && current.isEmpty()) lastWords = now
        parts += if (final.isNullOrBlank()) current else final
        current = ""
        voiceWithoutWords = false
    }

    /** How long to go on listening from [now]. Zero or less means the user is done. */
    fun remaining(now: Long): Long = when {
        voiceWithoutWords -> pause
        text.isEmpty() -> start + patience - now
        else -> lastWords + wait() - now
    }

    /** Nothing sensible follows "scroll down". "Open YouTube" may still turn into "open YouTube and search". */
    private fun wait(): Long = when (Instant.match(text, 1, 1)) {
        null -> pause
        is Command.Open -> pause * 7 / 10
        else -> pause * 4 / 10
    }
}
