package freefall.core

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTest {
    private val screen = Observation(
        100, 1000, null, "Chat",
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
    private val points = mutableListOf<String>()
    private var reply: String? = "the blue one"
    private var answer = true
    private var failure: String? = null
    private var pictures = 0

    private val device = object : Device {
        override fun glance() = screen
        override fun observe() = screen
        override fun picture() = "img".also { pictures++ }
        override fun perform(command: Command, screen: Observation) = failure.also { if (it == null) performed += command }
        override fun point(x: Int, y: Int, label: String) { points += "$x $y $label" }
    }
    private val host = object : Host {
        override fun status(text: String) = Unit
        override fun say(text: String) { said += text }
        override fun ask(question: String): String? { questions += question; return reply }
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

    private fun agent(planner: Planner?, mode: Mode = Mode.DO, judge: RiskJudge? = null) = Agent(device, host, planner, Space.PIXELS, mode, judge)

    @Test fun runsLinesAndFinishes() {
        val out = agent(planner("type #3 \"cats\"\npress enter\n", "say \"Here\"\ndone \"Found cats\"")).run("find cats for me")
        assertEquals(Outcome(true, "Here\nFound cats"), out)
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
        val out = agent(planner("press #1\ndone \"planned\""), mode = Mode.DRY_RUN).run("write to Anna for me")
        assertEquals(Outcome(true, "Dry run. I would do this:\n1. Tapping \"Send\"\nplanned"), out)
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
        assertEquals(Outcome(false, "Stopped.", byUser = true), a.run("go through the wizard"))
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

    @Test fun anAnswerFromTheUserReachesTheModel() {
        val out = agent(planner("ask \"Which one?\"\npress #2\n", "done \"ok\"")).run("pick a shirt for me")
        assertTrue(out.finished)
        assertTrue(performed.isEmpty()) // Lines written before the answer are not run.
        assertTrue(prompts[1].contains("The user answered: the blue one"))
    }

    @Test fun noAnswerStopsTheTask() {
        reply = null
        assertFalse(agent(planner("ask \"Which one?\"\n")).run("pick a shirt for me").finished)
    }

    @Test fun guideNeverTouchesThePhone() {
        val out = agent(planner("press #2\nsay \"Tap Next.\"\npoint #2 \"here\"\npoint 5 900 \"then here\"\npoint 5 9000 \"nowhere\""), Mode.GUIDE)
            .run("scroll down")
        assertEquals(Outcome(true, "Tap Next."), out)
        assertEquals(listOf("50 150 here", "5 900 then here"), points)
        assertTrue(performed.isEmpty())
    }

    @Test fun theSecondCheckAsksUnlessItHearsNo() {
        answer = false
        for ((verdict, asked) in listOf("No." to 0, "yes" to 1, "no idea" to 1, "" to 1)) {
            questions.clear()
            agent(planner("press #2\n", "done \"ok\""), judge = RiskJudge(planner(verdict))).run("go through the wizard")
            assertEquals(verdict, asked, questions.size)
        }
    }

    @Test fun aReplyCutOffAfterACommandRanCarriesOn() {
        var turn = 0
        val p = object : Planner {
            override fun stream(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit) {
                if (turn++ > 0) return onText("done \"ok\"")
                onText("type #3 \"cats\"\npress ente")
                throw IOException("cut off")
            }
            override fun cancel() = Unit
        }
        assertTrue(agent(p).run("go through the wizard").finished)
        assertEquals(listOf<Command>(Command.TypeInto(3, "cats")), performed)
    }

    @Test fun aFailedInstantCommandGoesToTheModel() {
        failure = "no app called that"
        assertEquals(Outcome(true, "ok"), agent(planner("done \"ok\"")).run("open mapz"))
        assertTrue(prompts[0].contains("no app called that"))
        assertEquals(Outcome(false, "no app called that"), agent(null).run("open mapz"))
    }

    @Test fun searchesGoStraightToTheResults() {
        val youtube = Command.Open("https://www.youtube.com/results?search_query=arijit+singh")
        for (request in listOf("Open YT and search for Arijit Singh", "search youtube for arijit singh", "search arijit singh on YouTube", "open youtube search arijit singh"))
            assertEquals(request, youtube, Instant.match(request, 100, 100))
        assertEquals(Command.Open("YouTube"), Instant.match("open yt", 100, 100))
        assertEquals(null, Instant.match("open youtube and search for arijit singh and play the first one", 100, 100))
        assertEquals(Outcome(true, "Here are the results for arijit singh."), agent(null).run("Search YouTube for Arijit Singh"))
        assertTrue(questions.isEmpty())
    }

    @Test fun picturesOnlyWhenNeeded() {
        val rich = Observation(100, 1000, null, "Chat", (1..6).map { Element(it, "button", "Row $it", 0, it * 100, 100, it * 100 + 99, clickable = true) })
        val seen = mutableListOf<String?>()
        val d = object : Device by device {
            override fun observe() = rich
        }
        val replies = listOf("press #1\n", "look\n", "press #2\n", "nonsense\n", "done")
        val p = object : Planner {
            override fun stream(system: String, user: String, jpegBase64: String?, onText: (String) -> Unit) {
                seen += jpegBase64
                onText(replies[seen.size - 1])
            }
            override fun cancel() = Unit
        }
        assertTrue(Agent(d, host, p, Space.PIXELS).run("go through the wizard").finished)
        assertEquals(listOf(null, null, "img", null, "img"), seen) // After look, and after a mistake.
    }

    @Test fun earlierRequestsAreInThePrompt() {
        Agent(device, host, planner("done \"ok\""), Space.PIXELS, earlier = listOf(Exchange("call Anna", "Done."))).run("and message her too")
        assertTrue(prompts[0].contains("\"call Anna\" -> Done."))
    }

    /** A phone where every tap opens the next of [screens]. */
    private fun walking(vararg screens: Observation) = object : Device by device {
        var at = 0
        override fun observe() = screens[at]
        override fun perform(command: Command, screen: Observation): String? {
            performed += command
            if (at < screens.size - 1) at++
            return null
        }
    }

    private fun page(vararg rows: String, dialog: String? = null) = Observation(
        100, 1000, null, "Settings", rows.mapIndexed { i, row -> Element(i + 1, "item", row, 0, i * 100, 100, i * 100 + 99, clickable = true) }, dialog,
    )

    @Test fun oneReplyCanCrossSeveralScreens() {
        val phone = walking(page("Network, Wi-Fi and data", "Display"), page("Internet", "Hotspot"), page("Wi-Fi on"))
        val out = Agent(phone, host, planner("press #1\npress \"internet\"\ndone \"Here is Wi-Fi.\"\n"), Space.PIXELS).run("show me the wifi page")
        assertEquals(Outcome(true, "Here is Wi-Fi."), out)
        assertEquals(listOf<Command>(Command.PressElement(1), Command.PressElement(1)), performed)
        assertEquals(1, prompts.size)
    }

    @Test fun aWrongGuessAboutTheNextScreenTouchesNothing() {
        val phone = walking(page("Network"), page("Hotspot", "Data", "Data"))
        Agent(phone, host, planner("press \"Network\"\npress \"Internet\"\ndone", "press \"Data\"\n", "done"), Space.PIXELS).run("show me the wifi page")
        assertEquals(1, performed.size)
        assertTrue(prompts[1].contains("nothing on this screen has that name"))
        assertTrue(prompts[2].contains("2 controls have that name"))
    }

    @Test fun numbersDoNotCarryOverToAnotherScreen() {
        val phone = walking(page("Network"), page("Delete everything"), page("x"))
        Agent(phone, host, planner("press #1\nwait 0\npress #1\n", "done"), Space.PIXELS).run("show me the wifi page")
        assertEquals(1, performed.size)
    }

    @Test fun namesOnTheNextScreenAreCheckedForRiskToo() {
        answer = false
        val phone = walking(page("Photo"), page("Delete", "Share"), page("Gone"))
        val out = Agent(phone, host, planner("press \"Photo\"\npress \"Delete\"\ndone"), Space.PIXELS).run("tidy up my photos")
        assertTrue(out.byUser)
        assertEquals(1, questions.size)
        assertEquals(1, performed.size)
    }

    @Test fun doneTooEarlyIsNotBelieved() {
        for ((after, why) in listOf(page("Bluetooth") to "changed nothing", page("Allow", dialog = "Turn it on?") to "a dialog is open")) {
            prompts.clear()
            val phone = walking(page("Bluetooth"), after)
            assertEquals(Outcome(true, "ok"), Agent(phone, host, planner("press #1\ndone \"It is on.\"", "done \"ok\""), Space.PIXELS).run("switch bluetooth on"))
            assertTrue(prompts[1].contains(why))
        }
    }

    @Test fun aSlowPageGetsAMoment() {
        val phone = object : Device by device {
            var looks = 0
            override fun observe() = if (performed.isEmpty()) page("Network") else if (looks++ < 2) page("Loading") else page("Internet")
        }
        Agent(phone, host, planner("press \"Network\"\npress \"Internet\"\n", "done"), Space.PIXELS).run("show me the wifi page")
        assertEquals(2, performed.size)
    }

    @Test fun aHeadStartIsUsedOnlyOnceItIsWanted() {
        val a = agent(planner("press #2\n", "done \"ok\""))
        assertEquals(Pause.COMPLETE, a.prepare("go through the wizard"))
        assertTrue(performed.isEmpty())
        assertTrue(prompts[0].contains("has just paused"))
        assertEquals(Outcome(true, "ok"), a.run("Go through the wizard."))
        assertEquals(1, performed.size)
        assertEquals(2, prompts.size) // The first reply was not asked for again.
    }

    @Test fun pausesAreUnderstood() {
        assertEquals(Pause.CUT_OFF, agent(planner("more\n")).prepare("remind me about Anna's"))
        assertEquals(Pause.CUT_OFF, agent(null).prepare("open YouTube and"))
        assertEquals(1, prompts.size) // The second needed no model.
        assertEquals(Pause.COMPLETE, agent(null).prepare("scroll down"))
        assertEquals(Pause.UNKNOWN, agent(null).prepare("go through the wizard"))
        assertEquals(Pause.UNKNOWN, agent(planner("")).prepare("go through the wizard"))
    }

    @Test fun afterALongSilenceAnUnfinishedRequestIsTriedAnyway() {
        val a = agent(planner("more", "done \"ok\""))
        a.prepare("remind me about Anna's")
        assertEquals(Outcome(true, "ok"), a.run("remind me about Anna's"))
        assertFalse(prompts[1].contains("has just paused"))
    }
}
