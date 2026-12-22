package freefall.core

import java.io.IOException

/** The phone, as the agent sees it. Implementations throw [DeviceException] with a reason the user can read. */
interface Device {
    /** Waits for the screen to settle, then reads it. */
    fun observe(): Observation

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

data class Outcome(val finished: Boolean, val message: String)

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
) {
    @Volatile var stopped = false
        private set

    private val ran = mutableListOf<String>()
    private val feedback = mutableListOf<String>()
    private val notes = mutableListOf<String>()
    private val answers = mutableListOf<String>()
    private val dryRun get() = mode == Mode.DRY_RUN

    fun stop() {
        stopped = true
        planner?.cancel()
        judge?.cancel()
    }

    fun run(task: String): Outcome = try {
        work(task)
    } catch (e: Finished) {
        e.outcome
    } catch (e: DeviceException) {
        Outcome(false, e.message.orEmpty())
    }

    private fun work(task: String): Outcome {
        val gate = SafetyGate(task)
        var screen = device.observe()
        if (mode == Mode.GUIDE) return explain(task, screen)
        Instant.match(task, screen.width, screen.height)?.let { command ->
            val problem = execute(command, describe(command), gate, screen)
            return if (problem == null) Outcome(true, if (dryRun) "Dry run: ${describe(command)}" else "Done.")
            else Outcome(false, problem)
        }
        if (planner == null) return Outcome(false, "Choose a model in Settings first.")

        var lastTurn: Any? = null
        var repeats = 0
        for (turn in 1..maxTurns) {
            checkStopped()
            host.status("Thinking…")
            val lines = turn(task, screen, gate, turn)
            // Scrolling a long list repeats a line too, but then the screen moves.
            val now = lines to screen.elements
            repeats = if (now == lastTurn) repeats + 1 else 0
            if (repeats >= 2) return Outcome(false, "I kept trying the same thing, so I stopped.")
            lastTurn = now
            screen = device.observe()
        }
        return Outcome(false, "I ran out of steps before finishing.")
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
    private fun turn(task: String, screen: Observation, gate: SafetyGate, turn: Int): List<String> {
        val user = Prompt.context(task, screen, space, turn, maxTurns, ran, feedback, notes, answers, earlier)
        feedback.clear()
        val lines = mutableListOf<String>()
        val splitter = LineSplitter()
        val runner = Runner(screen, gate, lines)
        try {
            planner!!.stream(Prompt.system(space), user, screen.jpegBase64) { chunk ->
                splitter.feed(chunk).forEach(runner::line)
            }
        } catch (e: IOException) {
            checkStopped()
            // A reply can be cut off while a line waits for the user. If the turn was over anyway, nothing is lost.
            if (!runner.skipRest) throw Finished(Outcome(false, e.message ?: "I could not reach the model."))
        }
        runner.line(splitter.rest())
        if (lines.isEmpty()) feedback += "your last reply had no command lines"
        return lines
    }

    private inner class Runner(val screen: Observation, val gate: SafetyGate, val lines: MutableList<String>) {
        var skipRest = false
            private set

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
            when (command) {
                is Command.Say -> host.say(command.text)
                is Command.Ask -> {
                    val answer = host.ask(command.question)
                    checkStopped()
                    if (answer.isNullOrBlank()) throw Finished(Outcome(false, "Stopped, because I didn't get an answer."))
                    answers += "You asked: ${command.question} The user answered: $answer"
                    skipRest = true
                }
                is Command.Point, is Command.PointElement -> fail(raw.trim(), "point only works in Guide mode")
                is Command.Note -> notes += command.text
                is Command.Done -> throw Finished(Outcome(true, command.summary.ifBlank { "Done." }))
                is Command.Wait -> pause(command.ms)
                else -> {
                    val problem = execute(command, raw.trim(), gate, screen)
                    if (problem != null) fail(raw.trim(), problem)
                    // The gate judged later lines against a screen that is now gone.
                    else if (!staysPut(command)) skipRest = true
                }
            }
        }

        private fun fail(line: String, why: String) {
            feedback += "${line.take(80)} failed: $why"
            skipRest = true
        }
    }

    /** Filling a field leaves the rest of the screen as it was, so the next line can still run. */
    private fun staysPut(command: Command) = command is Command.TypeInto || command is Command.Type || dryRun

    private fun execute(command: Command, line: String, gate: SafetyGate, screen: Observation): String? {
        when (val verdict = gate.check(command, screen)) {
            is Verdict.Deny -> return verdict.reason
            is Verdict.Confirm -> if (!dryRun && !host.confirm(verdict.question)) {
                checkStopped()
                throw Finished(Outcome(false, "Stopped, because you said no."))
            }
            Verdict.Allow -> secondOpinion(command, gate, screen)
        }
        checkStopped()
        host.status((if (dryRun) "Would do: " else "") + describe(command, screen))
        val problem = if (dryRun) null else device.perform(command, screen)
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
            throw Finished(Outcome(false, "Stopped, because you said no."))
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
        if (stopped) throw Finished(Outcome(false, "Stopped."))
    }

    private class Finished(val outcome: Outcome) : RuntimeException(null, null, false, false)

    companion object {
        fun describe(command: Command, screen: Observation? = null): String {
            fun name(id: Int) = screen?.element(id)?.label?.ifBlank { null }?.let { "\"${it.take(40)}\"" } ?: "#$id"
            return when (command) {
                is Command.PressElement -> "Tapping ${name(command.id)}"
                is Command.TypeInto, is Command.Type -> "Typing"
                is Command.Click, is Command.DoubleTap -> "Tapping"
                is Command.LongPress -> "Long-pressing"
                is Command.Drag -> "Dragging"
                is Command.Scroll -> "Scrolling"
                is Command.Open -> "Opening ${command.target.take(60)}"
                is Command.Press -> "Pressing ${command.key.name.lowercase()}"
                else -> "Working"
            }
        }
    }
}
