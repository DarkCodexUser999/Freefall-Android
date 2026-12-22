package freefall.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CommandsTest {
    @Test fun parsesEachForm() {
        assertEquals(Command.Click(10, 20), CommandParser.parse("click 10 20"))
        assertEquals(Command.PressElement(4), CommandParser.parse("press #4"))
        assertEquals(Command.TypeInto(3, "a \"b\"\nc"), CommandParser.parse("type #3 \"a \\\"b\\\"\\nc\""))
        assertEquals(Command.Type("hi"), CommandParser.parse("type \"hi\""))
        assertEquals(Command.Press(Key.ENTER), CommandParser.parse("press return"))
        assertEquals(Command.Scroll(1, 2, 0, -300), CommandParser.parse("scroll 1 2 0 -300"))
        assertEquals(Command.Done("ok"), CommandParser.parse("  done \"ok\" "))
        assertEquals(Command.PointElement(2, "a b"), CommandParser.parse("point #2 \"a b\""))
        assertEquals(Command.Point(1, 2, ""), CommandParser.parse("point 1 2"))
        assertEquals(Command.Wait(10_000), CommandParser.parse("wait 999999"))
    }

    @Test fun ignoresBlankLinesAndFences() {
        assertNull(CommandParser.parse(" "))
        assertNull(CommandParser.parse("```text"))
    }

    @Test fun refusesWhatItDoesNotUnderstand() {
        for (bad in listOf("I will tap it", "click 1", "click a b", "type hello", "type \"open", "open \"\"", "press #x", "say \"a\" b"))
            assertThrows(bad, BadCommand::class.java) { CommandParser.parse(bad) }
    }

    @Test fun splitsStreamedText() {
        val s = LineSplitter()
        assertEquals(emptyList<String>(), s.feed("click 1"))
        assertEquals(listOf("click 10 5", "wait 5"), s.feed("0 5\nwait 5\ndo"))
        assertEquals("do", s.rest())
    }

    @Test fun mapsTheGridToPixels() {
        assertEquals(Space.NORM1000, Space.of("gemini-3.1-flash-lite"))
        assertEquals(Space.PIXELS, Space.of("gpt-6-luna"))
        assertEquals(Command.Click(270, 1200), Space.NORM1000.toPixels(Command.Click(500, 1000 / 2), 540, 2400))
        assertEquals(Command.Click(539, 0), Space.NORM1000.toPixels(Command.Click(1000, 0), 540, 2400))
        assertThrows(BadCommand::class.java) { Space.PIXELS.toPixels(Command.Click(541, 0), 540, 2400) }
    }
}
