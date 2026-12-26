package freefall.core

import java.io.IOException
import java.util.Locale
import kotlin.concurrent.thread

/** The phone, as the agent sees it. Implementations throw [DeviceException] with a reason the user can read. */
interface Device {
    /** Reads the screen as it is, for commands that do not depend on what is on it. */
    fun glance(): Observation

    /** Waits for the screen to settle, then reads its controls. */
    fun observe(): Observation

    /** A picture of the screen last observed, as a base64 JPEG. Null when Android does not allow one. */
    fun picture(): String?

    /** Runs one command. Returns null on success, or why it did not happen. */
    fun perform(command: Command, screen: Observation): String?

    /** Marks a place on the screen for the user. Never touches the app underneath. */
    fun point(x: Int, y: Int, label: String)
}

class DeviceException(message: String) : Exception(message)

interface Host {
    fun status(text: String)
    fun say(text: String)

    /** Blocks until the user answers. No answer is a no. */
    fun confirm(question: String): Boolean

    /** Blocks until the user replies in their own words. Null when they do not. */
    fun ask(question: String): String?
}

enum class Mode {
    /** Operates the phone. */
    DO,

    /** Plans every step and touches nothing. */
    DRY_RUN,

    /** Explains and points; the user does the tapping. */
    GUIDE,
}

/** A finished request, kept for a while so that "now do the same for Anna" makes sense. */
data class Exchange(val request: String, val result: String)

/** [byUser]: not finished because the user stopped it, which is no reason to try again. */
data class Outcome(val finished: Boolean, val message: String, val byUser: Boolean = false)

/** Where the time went, in milliseconds. */
class Timing {
    var turns = 0
    var looking = 0L
    var thinking = 0L
    var acting = 0L

    override fun toString() = (if (turns == 1) "1 turn" else "$turns turns") +
        ": looking %.1f s, waiting for the model %.1f s, acting %.1f s".format(Locale.ROOT, looking / 1000.0, thinking / 1000.0, acting / 1000.0)
}

/**
 * The loop: look, ask the model, run each line as it arrives, look again.
 * One agent runs one task. [stop] may be called from any thread.
 */
class Agent(
    private val device: Device,
    private val host: Host,
    private val planner: Planner?,
    private val space: Space,
    private val mode: Mode = Mode.DO,
    private val judge: RiskJudge? = null,
    private val earlier: List<Exchange> = emptyList(),
    private val maxTurns: Int = 30,
    private val spoken: Boolean = false,
) {
    @Volatile var stopped = false
        private set

    private val ran = mutableListOf<String>()
    private val feedback = mutableListOf<String>()
    private val planned = mutableListOf<String>()
    private val notes = mutableListOf<String>()
    private val answers = mutableListOf<String>()
    private var pictureWanted = false
    private var confused = false
    val timing = Timing()
    private val dryRun get() = mode == Mode.DRY_RUN

    fun stop() {
        stopped = true
        planner?.cancel()
        judge?.cancel()
    }

    @Volatile private var headStart: HeadStart? = null

    /**
     * Called when the user pauses while speaking: asks the model already, and learns from the start of its reply whether
     * the request sounds finished. Nothing is touched until [run] is called with the same request. If the user goes on
     * talking instead, [stop] this agent and forget it. Blocks until there is a verdict.
     */
    fun prepare(task: String): Pause = synchronized(this) { ahead(task) }

    private fun ahead(task: String): Pause {
        if (Speech.cutOff(task)) return Pause.CUT_OFF
        val screen = try {
            val glance = device.glance()
            if (Instant.match(task, glance.width, glance.height) != null) return Pause.COMPLETE
            if (planner == null || stopped) return Pause.UNKNOWN
            look()
        } catch (e: DeviceException) {
            return Pause.UNKNOWN // Said when the task really starts.
        }
        val ahead = HeadStart(task, screen)
        val user = Prompt.context(task, screen, space, 1, maxTurns, ran, feedback, notes, answers, earlier, paused = true, spoken = spoken)
        thread(name = "freefall-ahead") {
            try {
                planner.stream(Prompt.system(space), user, screen.jpegBase64, ahead::add)
                ahead.end()
            } catch (e: IOException) {
                ahead.end(e)
            }
        }
        val first = ahead.firstLine() ?: return Pause.UNKNOWN
        if (first.trimEnd('.').equals(Prompt.MORE, true)) return Pause.CUT_OFF
        headStart = ahead
        return Pause.COMPLETE
    }

    /** Waits for a [prepare] that is still running. */
    fun run(task: String): Outcome {
        val outcome = synchronized(this) { attempt(task) }
        if (planned.isEmpty()) return outcome
        val steps = planned.mapIndexed { i, step -> "${i + 1}. $step" }.joinToString("\n")
        return outcome.copy(message = "Dry run. I would do this:\n$steps\n${outcome.message}")
    }

    private fun attempt(task: String): Outcome = try {
        work(task)
    } catch (e: Finished) {
        e.outcome
    } catch (e: DeviceException) {
        Outcome(false, e.message.orEmpty())
    }

    private fun work(task: String): Outcome {
        val gate = SafetyGate(task)
        if (mode == Mode.GUIDE) return explain(task, look(picture = true))
        val glance = timed({ timing.looking += it }) { device.glance() }
        Instant.match(task, glance.width, glance.height)?.let { command ->
            val problem = execute(command, describe(command), gate, glance)
            if (problem == null) return Outcome(true, if (dryRun) "I touched nothing." else finished(command))
            // The model may know better, for example when the app has another name.
            if (planner == null) return Outcome(false, problem)
            feedback += "${describe(command)} failed: $problem"
        }
        if (planner == null) return Outcome(false, "Choose a model in Settings first.")
        var ahead = headStart?.takeIf { Speech.same(it.task, task) }
        var screen = ahead?.screen ?: look()

        var lastTurn: Any? = null
        var repeats = 0
        for (turn in 1..maxTurns) {
            checkStopped()
            host.status(THINKING)
            timing.turns = turn
            val lines = turn(task, screen, gate, turn, ahead)
            ahead = null
            // Scrolling a long list repeats a line too, but then the screen moves.
            val now = lines to screen.elements
            repeats = if (now == lastTurn) repeats + 1 else 0
            if (repeats > 0) pictureWanted = true
            if (repeats >= 2) return Outcome(false, "I kept trying the same thing, so I stopped.")
            lastTurn = now
            screen = look()
        }
        return Outcome(false, "I ran out of steps before finishing.")
    }

    /** Most screens are clear from their list of controls. Taking, sending and reading a picture costs time, so only when needed. */
    private fun look(picture: Boolean = false): Observation = timed({ timing.looking += it }) {
        val screen = device.observe()
        val wanted = picture || pictureWanted || confused || screen.needsPicture
        val jpeg = if (wanted) device.picture() else null
        if (jpeg == null && screen.elements.isEmpty()) throw DeviceException("I can't see this screen.")
        if (jpeg == null && pictureWanted) feedback += "no screenshot is possible on this screen"
        pictureWanted = false
        confused = false
        if (jpeg == null) screen else screen.with(jpeg)
    }

    private inline fun <T> timed(add: (Long) -> Unit, work: () -> T): T {
        val start = System.nanoTime()
        try {
            return work()
        } finally {
            add((System.nanoTime() - start) / 1_000_000)
        }
    }

    private fun explain(task: String, screen: Observation): Outcome {
        if (planner == null) return Outcome(false, "Choose a model in Settings first.")
        host.status("Thinking…")
        val said = mutableListOf<String>()
        fun line(raw: String) {
            checkStopped()
            // A line this mode does not have, or a place that does not exist, costs a pointer and not the answer.
            val command = try {
                CommandParser.parse(raw)?.let { space.toPixels(it, screen.width, screen.height) }
            } catch (e: BadCommand) {
                null
            }
            when (command) {
                is Command.Say -> said += command.text
                is Command.Point -> device.point(command.x, command.y, command.label)
                is Command.PointElement -> screen.element(command.id)?.let { device.point(it.centerX, it.centerY, command.label) }
                else -> Unit
            }
        }
        val splitter = LineSplitter()
        val user = Prompt.context(task, screen, space, 1, 1, ran, feedback, notes, answers, earlier)
        try {
            planner.stream(Prompt.guide(space), user, screen.jpegBase64) { splitter.feed(it).forEach(::line) }
        } catch (e: IOException) {
            checkStopped()
            return Outcome(false, e.message ?: "I could not reach the model.")
        }
        line(splitter.rest())
        return if (said.isEmpty()) Outcome(false, "I could not work out an answer. Try asking in another way.")
        else Outcome(true, said.joinToString("\n"))
    }

    /** One model reply. Returns the lines it wrote. */
    private fun turn(task: String, screen: Observation, gate: SafetyGate, turn: Int, ahead: HeadStart?): List<String> {
        val user = Prompt.context(task, screen, space, turn, maxTurns, ran, feedback, notes, answers, earlier, spoken = spoken)
        feedback.clear()
        val lines = mutableListOf<String>()
        val splitter = LineSplitter()
        val runner = Runner(screen, gate, lines)
        val start = System.nanoTime()
        var aside = 0L // Running the lines, or waiting for the user.
        try {
            val onText = { chunk: String -> timed({ aside += it }) { splitter.feed(chunk).forEach(runner::line) } }
            if (ahead != null) ahead.replay(onText) else planner!!.stream(Prompt.system(space), user, screen.jpegBase64, onText)
        } catch (e: IOException) {
            checkStopped()
            // Cut off after some lines ran: carry on from what the screen shows now. The unfinished line is dropped.
            if (lines.isEmpty()) throw Finished(Outcome(false, e.message ?: "I could not reach the model."))
            return lines
        } finally {
            timing.thinking += (System.nanoTime() - start) / 1_000_000 - aside
        }
        runner.line(splitter.rest())
        if (lines.isEmpty()) {
            feedback += "your last reply had no command lines"
            confused = true
        }
        return lines
    }

    private inner class Runner(var screen: Observation, val gate: SafetyGate, val lines: MutableList<String>) {
        private val said = mutableListOf<String>()
        private var skipRest = false

        /** An action has run since [screen] was read. */
        private var stale = false

        /** [screen] is no longer the one the model was shown, so its numbers and coordinates mean nothing now. */
        private var movedOn = false

        fun line(raw: String) {
            checkStopped()
            if (skipRest || raw.isBlank()) return
            val command = try {
                CommandParser.parse(raw)?.let { space.toPixels(it, screen.width, screen.height) } ?: return
            } catch (e: BadCommand) {
                lines += raw.trim()
                fail(raw.trim(), e.message.orEmpty())
                return
            }
            lines += raw.trim()
            if (movedOn && usesNumbers(command)) {
                skipRest = true
                return
            }
            when (command) {
                is Command.Say -> {
                    said += command.text
                    host.say(command.text)
                }
                is Command.Ask -> {
                    val answer = host.ask(command.question)
                    checkStopped()
                    if (answer.isNullOrBlank()) throw Finished(Outcome(false, "Stopped, because I didn't get an answer.", byUser = true))
                    answers += "You asked: ${command.question} The user answered: $answer"
                    skipRest = true
                }
                is Command.Point, is Command.PointElement -> fail(raw.trim(), "point only works in Guide mode")
                is Command.Look -> {
                    pictureWanted = true
                    skipRest = true
                }
                is Command.Note -> notes += command.text
                is Command.Done -> {
                    if (stale && !worked()) return
                    // Some models put the answer in say and only "answered" in done.
                    val message = (said + command.summary).filter { it.isNotBlank() }.distinct().joinToString("\n")
                    throw Finished(Outcome(true, message.ifEmpty { "Done." }))
                }
                is Command.Wait -> pause(command.ms)
                else -> {
                    // The gate must judge this line against the screen it will act on.
                    if (stale) lookAgain()
                    val step = if (command is Command.PressLabel) find(command) ?: return else command
                    val problem = execute(step, raw.trim(), gate, screen)
                    if (problem != null) {
                        fail(raw.trim(), problem)
                    } else if (!staysPut(step)) {
                        stale = true
                        movedOn = true
                    }
                }
            }
        }

        private fun lookAgain() {
            screen = timed({ timing.looking += it }) { device.observe() }
            stale = false
            checkStopped()
        }

        /**
         * "Done" straight after an action was written before its effect could be seen. Believed only if the screen did
         * change and nothing is asking for an answer. Otherwise the model gets another turn to look for itself.
         */
        private fun worked(): Boolean {
            val old = screen
            lookAgain()
            val changed = screen.elements != old.elements || screen.app != old.app
            if (changed && screen.dialogText == null) return true
            feedback += if (changed) "not done yet: a dialog is open" else "not sure it is done: the last command changed nothing on screen"
            skipRest = true
            return false
        }

        /** Turns a name into the control that has it on this screen. Not finding it is normal: the model was guessing ahead. */
        private fun find(command: Command.PressLabel): Command? {
            var matches = screen.named(command.label)
            // Part of the page may still be loading. Waiting a moment is quicker than another turn.
            for (i in 1..PATIENCE) {
                if (matches.isNotEmpty() || !movedOn) break
                pause(PATIENCE_MS)
                lookAgain()
                matches = screen.named(command.label)
            }
            if (matches.size == 1) return Command.PressElement(matches.single().id)
            if (dryRun) {
                planned += "Tapping \"${command.label.take(40)}\""
                return null
            }
            feedback += "press \"${command.label.take(60)}\" failed: " +
                if (matches.isEmpty()) "nothing on this screen has that name" else "${matches.size} controls have that name; use the number"
            skipRest = true
            return null
        }

        private fun usesNumbers(command: Command) = when (command) {
            is Command.PressElement, is Command.TypeInto, is Command.Click, is Command.DoubleTap, is Command.LongPress,
            is Command.Drag, is Command.Scroll -> true
            else -> false
        }

        private fun fail(line: String, why: String) {
            feedback += "${line.take(80)} failed: $why"
            confused = true
            skipRest = true
        }
    }

    /** What Android does by itself does not show. Filling a field leaves the rest of the screen as it was, so the next line can still run. */
    private fun staysPut(command: Command) = command is Command.TypeInto || command is Command.Type ||
        command is Command.Do || command is Command.Timer || command is Command.Alarm || dryRun

    private fun execute(command: Command, line: String, gate: SafetyGate, screen: Observation): String? {
        when (val verdict = gate.check(command, screen)) {
            is Verdict.Deny -> return verdict.reason
            is Verdict.Confirm -> if (!dryRun && !host.confirm(verdict.question)) {
                checkStopped()
                throw Finished(Outcome(false, "Stopped, because you said no.", byUser = true))
            }
            Verdict.Allow -> secondOpinion(command, gate, screen)
        }
        checkStopped()
        host.status((if (dryRun) "Would do: " else "") + describe(command, screen))
        val problem = if (dryRun) null else timed({ timing.acting += it }) { device.perform(command, screen) }
        if (dryRun) planned += describe(command, screen)
        if (problem == null) {
            gate.ran(command, screen)
            ran += if (dryRun) "$line (dry run, not executed)" else line
        }
        return problem
    }

    private fun secondOpinion(command: Command, gate: SafetyGate, screen: Observation) {
        val target = gate.target(command, screen) ?: return
        if (judge == null || dryRun) return
        host.status("Checking that this is safe…")
        val risky = judge.risky(target.label, screen)
        checkStopped()
        if (risky && !host.confirm("Tap \"${target.label.take(90)}\" in ${screen.app}? The second check thinks it could matter.")) {
            checkStopped()
            throw Finished(Outcome(false, "Stopped, because you said no.", byUser = true))
        }
    }

    private fun pause(ms: Long) {
        val end = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < end) {
            checkStopped()
            Thread.sleep(50)
        }
    }

    private fun checkStopped() {
        if (stopped) throw Finished(Outcome(false, "Stopped.", byUser = true))
    }

    private class Finished(val outcome: Outcome) : RuntimeException(null, null, false, false)

    companion object {
        const val THINKING = "Thinking…"
        private const val PATIENCE = 3
        private const val PATIENCE_MS = 200L

        private fun finished(command: Command) = when (command) {
            is Command.Open -> Links.parse(command.target)?.let(Links::searchWords)?.let { "Here are the results for $it." }
                ?: "Opened ${command.target.replaceFirstChar(Char::uppercase)}."
            is Command.Do -> command.what.done
            is Command.Timer -> "Your timer is set for ${length(command.seconds)}."
            is Command.Alarm -> "Your alarm is set for ${clock(command)}."
            else -> "Done."
        }

        private fun length(seconds: Int): String {
            fun part(count: Int, name: String) = if (count == 0) null else if (count == 1) "1 $name" else "$count ${name}s"
            return listOfNotNull(part(seconds / 3600, "hour"), part(seconds / 60 % 60, "minute"), part(seconds % 60, "second")).joinToString(" ")
        }

        private fun clock(alarm: Command.Alarm) =
            "%d:%02d %s".format(Locale.ROOT, (alarm.hour + 11) % 12 + 1, alarm.minute, if (alarm.hour < 12) "AM" else "PM")

        fun describe(command: Command, screen: Observation? = null): String {
            fun name(id: Int) = screen?.element(id)?.label?.ifBlank { null }?.let { "\"${it.take(40)}\"" } ?: "#$id"
            return when (command) {
                is Command.PressElement -> "Tapping ${name(command.id)}"
                is Command.TypeInto, is Command.Type -> "Typing"
                is Command.Click, is Command.DoubleTap -> "Tapping"
                is Command.LongPress -> "Long-pressing"
                is Command.Drag -> "Dragging"
                is Command.Scroll -> "Scrolling"
                is Command.Open -> Links.parse(command.target)?.let(Links::searchWords)?.let { "Searching for ${it.take(60)}" }
                    ?: "Opening ${command.target.take(60)}"
                is Command.Do -> command.what.done.trimEnd('.')
                is Command.Timer -> "Setting a timer for ${length(command.seconds)}"
                is Command.Alarm -> "Setting an alarm for ${clock(command)}"
                is Command.Press -> "Pressing ${command.key.name.lowercase()}"
                else -> "Working"
            }
        }
    }
}
