package freefall.core

import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue

/** What a spoken request sounds like when the user pauses. */
enum class Pause {
    /** It makes sense as it stands. */
    COMPLETE,

    /** They are still thinking about the rest. */
    CUT_OFF,

    /** Nobody could tell. The length of the silence decides. */
    UNKNOWN,
}

/**
 * A model reply that was asked for before it was certain to be needed, and is kept until it is. One thread fills it while
 * another reads.
 */
internal class HeadStart(val task: String, val screen: Observation) {
    private class Piece(val text: String?, val error: IOException? = null)

    private val pieces = LinkedBlockingQueue<Piece>()
    private val seen = mutableListOf<Piece>()

    fun add(text: String) = pieces.put(Piece(text))

    fun end(error: IOException? = null) = pieces.put(Piece(null, error))

    private fun next() = pieces.take().also { seen += it }

    /** Waits for the first whole line that says something. Null when the reply failed or was empty. */
    fun firstLine(): String? {
        val text = StringBuilder()
        while (true) {
            val piece = next()
            text.append(piece.text ?: "\n")
            val lines = text.split('\n').dropLast(1).map { it.trim() }
            lines.firstOrNull { it.isNotEmpty() && !it.startsWith("```") }?.let { return if (piece.error == null) it else null }
            if (piece.text == null) return null
        }
    }

    /** The whole reply from the start, as if it were arriving now. */
    @Throws(IOException::class)
    fun replay(onText: (String) -> Unit) {
        val before = seen.toList()
        seen.clear()
        val all = before.iterator()
        while (true) {
            val piece = if (all.hasNext()) all.next() else pieces.take()
            piece.error?.let { throw it }
            onText(piece.text ?: return)
        }
    }
}
