package freefall.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGateTest {
    private val elements = listOf(
        Element(1, "button", "Send", 0, 0, 100, 100, clickable = true),
        Element(2, "button", "Settings", 0, 100, 100, 200, clickable = true),
        Element(3, "field", "Message", 0, 200, 100, 300, editable = true, focused = true),
        Element(4, "field", "Password", 0, 300, 100, 400, editable = true, password = true),
        Element(5, "button", "", 0, 400, 100, 500, clickable = true),
        Element(6, "field", "Search", 0, 500, 100, 600, editable = true, search = true),
        Element(7, "button", "OK", 0, 600, 100, 700, clickable = true),
        Element(8, "button", "Cancel", 0, 700, 100, 800, clickable = true),
    )
    private val screen = Observation(100, 1000, null, "Chat", elements)
    private val gate = SafetyGate("look at example.com")

    private fun asks(c: Command, on: Observation = screen) = assertTrue("$c", gate.check(c, on) is Verdict.Confirm)
    private fun allows(c: Command, on: Observation = screen) = assertEquals("$c", Verdict.Allow, gate.check(c, on))
    private fun denies(c: Command) = assertTrue("$c", gate.check(c, screen) is Verdict.Deny)

    @Test fun asksBeforeRiskyTaps() {
        asks(Command.PressElement(1))
        asks(Command.Click(50, 50))
        asks(Command.LongPress(50, 50))
        asks(Command.Drag(50, 50, 50, 900))
        allows(Command.PressElement(2))
    }

    @Test fun asksWhenItCannotTellWhatItTaps() {
        asks(Command.PressElement(5))
        asks(Command.Click(50, 950))
    }

    @Test fun neverTypesPasswords() {
        denies(Command.TypeInto(4, "x"))
        allows(Command.TypeInto(3, "x"))
        allows(Command.Type("x"))
        denies(Command.TypeInto(2, "x"))
        denies(Command.PressElement(99))
    }

    @Test fun enterIsFreeOnlyInSearch() {
        asks(Command.Press(Key.ENTER))
        gate.ran(Command.TypeInto(6, "cats"), screen)
        allows(Command.Press(Key.ENTER))
        gate.ran(Command.TypeInto(3, "hello"), screen)
        asks(Command.Press(Key.ENTER))
        allows(Command.Press(Key.BACK))
    }

    @Test fun riskyDialogsAskUnlessBackingOut() {
        val dialog = Observation(100, 1000, null, "Files", elements, "Delete 12 photos? This cannot be undone.")
        asks(Command.PressElement(7), dialog)
        allows(Command.PressElement(8), dialog)
        allows(Command.PressElement(7))
    }

    @Test fun links() {
        allows(Command.Open("Maps"))
        allows(Command.Open("https://www.example.com/a?b=c"))
        asks(Command.Open("https://evil.test/?q=secret"))
        asks(Command.Open("mailto:a@example.org"))
        for (bad in listOf("intent:#Intent;end", "file:///sdcard/x", "tel:123", "http://example.com", "https://a@b.test"))
            denies(Command.Open(bad))
    }

    @Test fun searchingForTheUsersOwnWordsIsFree() {
        val gate = SafetyGate("find Arijit Singh on YouTube")
        fun free(link: String) = gate.check(Command.Open(link), screen) == Verdict.Allow
        assertTrue(free(Links.youtube("arijit singh")))
        assertTrue(free(Links.google("Arijit Singh")))
        for (link in listOf(
            Links.youtube("my otp is 1234"), Links.youtube("arijit singh") + "&note=secret", Links.youtube("arijit singh") + "#secret",
            "https://www.youtube.com.evil.test/results?search_query=arijit+singh", "https://www.youtube.com/watch?search_query=arijit+singh",
        )) assertFalse(link, free(link))
    }

    @Test fun riskWordsSurviveDisguisesAndLanguages() {
        for (t in listOf("Send", "ＳＥＮＤ", "S\u0435nd", "se\u200Bnd", "Eliminar", "löschen", "Удалить", "删除", "Pay £12", "SUBMİT", "envío"))
            assertTrue(t, Risk.risky(t))
        for (t in listOf("Postcard", "Settings", "Sender list", "Paid", "Play", "Описание"))
            assertFalse(t, Risk.risky(t))
    }

    @Test fun asksBeforeGivingPermissionCallingAndInstalling() {
        for (t in listOf("Allow", "Allow only while using the app", "While using the app", "Only this time", "Call Anna", "Video call", "Install",
            "Share", "Confirm", "Subscribe", "Clear data", "Installieren", "Autoriser", "अनुमति दें", "允许"))
            assertTrue(t, Risk.agrees(t))
        for (t in listOf("Don't allow", "Don’t allow", "Calls", "Call history", "Installed apps", "Sharing", "Subscriptions", "Allowed", "Recall", "Cancel",
            "Anna, missed voice call, yesterday at 9:41 in the evening"))
            assertFalse(t, Risk.agrees(t))
    }

    @Test fun aQuestionToAgreeCountsWhateverTheButtonSays() {
        fun dialog(text: String) = Observation(100, 1000, null, "Android", elements, text)
        asks(Command.PressElement(7), dialog("Allow Maps to access this phone's location?"))
        allows(Command.PressElement(8), dialog("Allow Maps to access this phone's location?"))
        allows(Command.PressElement(7), dialog("You can share this later. Which sound do you like?"))
    }
}
