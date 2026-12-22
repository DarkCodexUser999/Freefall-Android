package freefall.core

import java.io.IOException

/** The phone, as the agent sees it. Implementations throw [DeviceException] with a reason the user can read. */
interface Device {
    /** Waits for the screen to settle, then reads it. */
    fun observe(): Observation

    /** Runs one command. Returns null on success, or why it did not happen. */
    fun perform(command: Command, screen: Observation): String?
}

class DeviceException(message: String) : Exception(message)

interface Host {
    fun status(text: String)
    fun say(text: String)

    /** Blocks until the user answers. No answer is a no. */
    fun confirm(question: String): Boolean
}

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
    private val dryRun: Boolean = false,
    private val maxTurns: Int = 30,
) {
    @Volatile var stopped = false
        private set

    private val ran = mutableListOf<String>()
    private val feedback = mutableListOf<String>()
    private val notes = mutableListOf<String>()

    fun stop() {
        stopped = true
        planner?.cancel()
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
        Instant.match(task, screen.width, screen.height)?.let { command ->
            val problem = execute(command, describe(command), gate, screen)
            return if (problem == null) Outcome(true, if (dryRun) "Dry run: ${describe(command)}" else "Done.")
            else Outcome(false, problem)
        }
        if (planner == null) return Outcome(false, "Choose a model in Settings first.")

        var lastTurn = emptyList<String>()
        var repeats = 0
        for (turn in 1..maxTurns) {
            checkStopped()
            host.status("Thinking…")
            val lines = turn(task, screen, gate, turn)
            repeats = if (lines == lastTurn) repeats + 1 else 0
            if (repeats >= 2) return Outcome(false, "I kept trying the same thing, so I stopped.")
            lastTurn = lines
            screen = device.observe()
        }
        return Outcome(false, "I ran out of steps before finishing.")
    }

    /** One model reply. Returns the lines it wrote. */
    private fun turn(task: String, screen: Observation, gate: SafetyGate, turn: Int): List<String> {
        val user = Prompt.context(task, screen, space, turn, maxTurns, ran, feedback, notes)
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
            throw Finished(Outcome(false, e.message ?: "I could not reach the model."))
        }
        runner.line(splitter.rest())
        if (lines.isEmpty()) feedback += "your last reply had no command lines"
        return lines
    }

    private inner class Runner(val screen: Observation, val gate: SafetyGate, val lines: MutableList<String>) {
        private var skipRest = false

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
            Verdict.Allow -> Unit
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
