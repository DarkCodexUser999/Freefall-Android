package freefall.core

/** One line of the command language. Coordinates are in the space the model writes. */
sealed interface Command {
    data class Click(val x: Int, val y: Int) : Command
    data class DoubleTap(val x: Int, val y: Int) : Command
    data class LongPress(val x: Int, val y: Int) : Command
    data class Drag(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : Command
    data class Scroll(val x: Int, val y: Int, val dx: Int, val dy: Int) : Command
    data class PressElement(val id: Int) : Command

    /** Names what to tap instead of numbering it, so the model can write it before it has seen the screen. */
    data class PressLabel(val label: String) : Command
    data class TypeInto(val id: Int, val text: String) : Command
    data class Type(val text: String) : Command
    data class Press(val key: Key) : Command
    data class Open(val target: String) : Command

    /** Done by Android itself, without touching the screen. */
    data class Do(val what: Quick) : Command
    data class Timer(val seconds: Int) : Command

    /** On the 24-hour clock. */
    data class Alarm(val hour: Int, val minute: Int) : Command
    data class Wait(val ms: Long) : Command
    data class Say(val text: String) : Command
    data class Ask(val question: String) : Command
    data class Point(val x: Int, val y: Int, val label: String) : Command
    data class PointElement(val id: Int, val label: String) : Command
    data class Note(val text: String) : Command
    data class Done(val summary: String) : Command

    /** Asks for a picture of the screen, on a turn that came without one. */
    data object Look : Command

    /** Changes something on the phone, so it passes the safety gate and needs a fresh look afterwards. */
    val acts: Boolean
        get() = when (this) {
            is Wait, is Say, is Ask, is Note, is Done, is Point, is PointElement, is Look -> false
            else -> true
        }
}

enum class Key { BACK, HOME, RECENTS, NOTIFICATIONS, ENTER }

class BadCommand(message: String) : Exception(message)

object CommandParser {
    const val MAX_TYPE_CHARS = 2000
    const val DAY = 24 * 3600
    private val clock = Regex("([01]?\\d|2[0-3]):([0-5]\\d)")
    private const val MAX_WAIT_MS = 10_000L
    private val fence = Regex("^`{3}\\w*$")
    private val number = Regex("-?\\d+(?:\\.\\d+)?")

    /** Null for a line with nothing in it (blank, or a stray code fence). */
    fun parse(raw: String): Command? {
        val line = raw.trim()
        if (line.isEmpty() || fence.matches(line)) return null
        val word = line.substringBefore(' ').lowercase()
        val rest = line.substringAfter(' ', "").trim()
        return when (word) {
            "click", "tap" ->
                if (rest.startsWith("#")) Command.PressElement(element(rest, line))
                else if (rest.startsWith("\"")) label(rest, line)
                else ints(rest, 2, line).let { Command.Click(it[0], it[1]) }
            "double" -> ints(rest, 2, line).let { Command.DoubleTap(it[0], it[1]) }
            "long" -> ints(rest, 2, line).let { Command.LongPress(it[0], it[1]) }
            "drag" -> ints(rest, 4, line).let { Command.Drag(it[0], it[1], it[2], it[3]) }
            "scroll" -> ints(rest, 4, line).let { Command.Scroll(it[0], it[1], it[2], it[3]) }
            "press" ->
                if (rest.startsWith("#")) Command.PressElement(element(rest, line))
                else if (rest.startsWith("\"")) label(rest, line)
                else Command.Press(key(rest))
            "type" ->
                if (rest.startsWith("#")) {
                    val id = element(rest.substringBefore(' '), line)
                    Command.TypeInto(id, typed(rest.substringAfter(' ', ""), line))
                } else {
                    Command.Type(typed(rest, line))
                }
            "open" -> Command.Open(quoted(rest, line).ifBlank { throw BadCommand("open needs a name") })
            "phone" -> quoted(rest, line).trim().lowercase().let { words ->
                Command.Do(Quick.entries.firstOrNull { it.words == words } ?: throw BadCommand("phone cannot do that: ${line.take(60)}"))
            }
            "timer" -> Command.Timer(ints(rest, 1, line)[0].also { if (it !in 1..DAY) throw BadCommand("a timer runs up to 24 hours: ${line.take(60)}") })
            "alarm" -> clock.matchEntire(rest)?.let { Command.Alarm(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
                ?: throw BadCommand("alarm needs a time like 07:30: ${line.take(60)}")
            "wait" -> Command.Wait(ints(rest, 1, line)[0].toLong().coerceIn(0, MAX_WAIT_MS))
            "say", "answer" -> Command.Say(quoted(rest, line))
            "ask" -> Command.Ask(quoted(rest, line).ifBlank { throw BadCommand("ask needs a question") })
            "point" -> point(rest, line)
            "note" -> Command.Note(quoted(rest, line))
            "look" -> Command.Look
            "done" -> Command.Done(if (rest.isEmpty()) "" else quoted(rest, line))
            else -> throw BadCommand("unknown command: ${line.take(60)}")
        }
    }

    private fun label(rest: String, line: String) =
        Command.PressLabel(quoted(rest, line).trim().ifEmpty { throw BadCommand("press needs a name: ${line.take(60)}") })

    private fun point(rest: String, line: String): Command {
        val quote = rest.indexOf('"')
        val target = (if (quote < 0) rest else rest.substring(0, quote)).trim()
        val label = if (quote < 0) "" else quoted(rest.substring(quote), line)
        if (target.startsWith("#")) return Command.PointElement(element(target, line), label)
        return ints(target, 2, line).let { Command.Point(it[0], it[1], label) }
    }

    private fun typed(rest: String, line: String): String {
        val text = quoted(rest, line)
        if (text.length > MAX_TYPE_CHARS) throw BadCommand("type is limited to $MAX_TYPE_CHARS characters")
        return text
    }

    private fun element(token: String, line: String): Int =
        token.removePrefix("#").toIntOrNull() ?: throw BadCommand("bad element number: ${line.take(60)}")

    private fun ints(rest: String, count: Int, line: String): List<Int> {
        val parts = rest.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        if (parts.size != count || parts.any { !number.matches(it) }) {
            throw BadCommand("expected $count numbers: ${line.take(60)}")
        }
        return parts.map { it.toDouble().toInt() }
    }

    private fun key(name: String): Key = when (name.lowercase()) {
        "back" -> Key.BACK
        "home" -> Key.HOME
        "recents" -> Key.RECENTS
        "notifications" -> Key.NOTIFICATIONS
        "enter", "return" -> Key.ENTER
        else -> throw BadCommand("unknown key: ${name.take(30)}")
    }

    /** A double-quoted string with \n, \t, \" and \\ escapes, and nothing after it. */
    private fun quoted(rest: String, line: String): String {
        if (!rest.startsWith("\"")) throw BadCommand("expected quoted text: ${line.take(60)}")
        val out = StringBuilder()
        var i = 1
        while (i < rest.length) {
            val c = rest[i]
            when {
                c == '"' -> {
                    if (rest.substring(i + 1).isNotBlank()) throw BadCommand("text after the quote: ${line.take(60)}")
                    return out.toString()
                }
                c == '\\' && i + 1 < rest.length -> {
                    i++
                    when (val e = rest[i]) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        '"', '\\' -> out.append(e)
                        else -> out.append('\\').append(e)
                    }
                }
                else -> out.append(c)
            }
            i++
        }
        throw BadCommand("missing closing quote: ${line.take(60)}")
    }
}

/** Turns streamed text into complete lines. */
class LineSplitter {
    private val pending = StringBuilder()

    fun feed(chunk: String): List<String> {
        pending.append(chunk)
        val lines = mutableListOf<String>()
        while (true) {
            val end = pending.indexOf("\n")
            if (end < 0) return lines
            lines += pending.substring(0, end)
            pending.delete(0, end + 1)
        }
    }

    fun rest(): String = pending.toString().also { pending.clear() }
}
