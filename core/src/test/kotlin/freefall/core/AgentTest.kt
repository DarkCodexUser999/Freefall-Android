package freefall.core

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTest {
    private val screen = Observation(
        100, 1000, "img", "Chat",
        listOf(
            Element(1, "button", "Send", 0, 0, 100, 100, clickable = true),
            Element(2, "button", "Next", 0, 100, 100, 200, clickable = true),
            Element(3, "field", "Search", 0, 200, 100, 300, editable = true, search = true),
        ),
    )
    private val performed = mutableListOf<Command>()
    private val said = mutableListOf<String>()
    private val questions = mutableListOf<String>()
    private val prompts = mutableListOf<String>()
    private var answer = true
    private var failure: String? = null

    private val device = object : Device {
        override fun observe() = screen
        override fun perform(command: Command, screen: Observation) = failure.also { if (it == null) performed += command }
    }
    private val host = object : Host {
        override fun status(text: String) = Unit
        override fun say(text: String) { said += text }
        override fun confirm(question: String): Boolean { questions += question; return answer }
    }

    private fun planner(vararg replies: String) = object : Planner {
        var turn = 0
        override fun stream(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit) {
            prompts += user
            // In small pieces, as a network would deliver it.
            replies[turn++.coerceAtMost(replies.size - 1)].chunked(3).forEach(onText)
        }
        override fun cancel() = Unit
    }

    private fun agent(planner: Planner?, dryRun: Boolean = false) = Agent(device, host, planner, Space.PIXELS, dryRun)

    @Test fun runsLinesAndFinishes() {
        val out = agent(planner("type #3 \"cats\"\npress enter\n", "say \"Here\"\ndone \"Found cats\"")).run("find cats for me")
        assertEquals(Outcome(true, "Found cats"), out)
        assertEquals(listOf(Command.TypeInto(3, "cats"), Command.Press(Key.ENTER)), performed)
        assertEquals(listOf("Here"), said)
        assertTrue(questions.isEmpty())
        assertTrue(prompts[1].contains("press enter"))
    }

    @Test fun looksAgainAfterTheScreenChanges() {
        agent(planner("press #2\npress #2\n", "done \"ok\"")).run("go through the wizard")
        assertEquals(1, performed.size)
    }

    @Test fun aNoStopsTheTask() {
        answer = false
        val out = agent(planner("press #1\n")).run("write to Anna for me")
        assertFalse(out.finished)
        assertEquals(1, questions.size)
        assertTrue(performed.isEmpty())
    }

    @Test fun dryRunTouchesNothing() {
        val out = agent(planner("press #1\ndone \"planned\""), dryRun = true).run("write to Anna for me")
        assertTrue(out.finished)
        assertTrue(performed.isEmpty() && questions.isEmpty())
    }

    @Test fun failuresReachTheModel() {
        agent(planner("nonsense here\n", "done \"ok\"")).run("do a thing for me")
        assertTrue(prompts[1].contains("unknown command"))
    }

    @Test fun stopsWhenStuck() {
        failure = "the screen changed"
        val out = agent(planner("press #2\n")).run("go through the wizard")
        assertFalse(out.finished)
        assertEquals(3, prompts.size)
    }

    @Test fun stopEndsTheRunBeforeTheNextLine() {
        lateinit var a: Agent
        val p = object : Planner {
            override fun stream(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit) {
                a.stop()
                onText("press #2\n")
            }
            override fun cancel() = Unit
        }
        a = agent(p)
        assertEquals(Outcome(false, "Stopped."), a.run("go through the wizard"))
        assertTrue(performed.isEmpty())
    }

    @Test fun networkErrorsAreReported() {
        val p = object : Planner {
            override fun stream(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit) = throw IOException("no route")
            override fun cancel() = Unit
        }
        assertEquals(Outcome(false, "no route"), agent(p).run("go through the wizard"))
    }

    @Test fun instantCommandsNeedNoModel() {
        assertTrue(agent(null).run("Scroll down").finished)
        assertTrue(agent(null).run("open Maps").finished)
        assertEquals(listOf(Command.Scroll(50, 500, 0, 500), Command.Open("maps")), performed)
        assertFalse(agent(null).run("open Maps and find a cafe").finished)
    }
}
