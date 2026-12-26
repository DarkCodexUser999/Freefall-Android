package freefall.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class QuickTest {
    private fun match(text: String) = Instant.match(text, 1000, 2000)

    @Test fun understandsTheUsualWords() {
        for ((text, quick) in listOf(
            "Turn on the flashlight." to Quick.TORCH_ON, "torch on karo" to Quick.TORCH_ON, "Hey Freefall, switch the torch off please" to Quick.TORCH_OFF,
            "torch band kar do" to Quick.TORCH_OFF, "Volume up" to Quick.VOLUME_UP, "can you turn down the volume?" to Quick.VOLUME_DOWN,
            "mute" to Quick.MUTE, "Pause the music" to Quick.PAUSE, "play" to Quick.PLAY, "next song" to Quick.NEXT,
        )) assertEquals(text, Command.Do(quick), match(text))
    }

    @Test fun setsTimersAndAlarms() {
        assertEquals(Command.Timer(300), match("Set a timer for 5 minutes"))
        assertEquals(Command.Timer(600), match("start a ten minute timer"))
        assertEquals(Command.Timer(120), match("2 minute ka timer lagao"))
        assertEquals(Command.Alarm(7, 0), match("Wake me up at 7 a.m."))
        assertEquals(Command.Alarm(18, 30), match("set an alarm for 6:30 PM"))
        assertEquals(Command.Alarm(0, 5), match("set an alarm for 12:05 am"))
    }

    @Test fun leavesTheRestToTheModel() {
        for (text in listOf(
            "play despacito", "set an alarm for 7", "set an alarm for 7:30 pm every day", "set a timer for the eggs", "set a timer for 90 hours",
            "turn on the flashlight and open maps", "volume", "skip this ad", "set an alarm for 13:00 pm", "do",
        )) assertNull(text, match(text))
    }

    @Test fun opensAppsInHindiToo() {
        assertEquals(Command.Open("whatsapp"), match("WhatsApp kholo"))
        assertEquals(Command.Open("YouTube"), match("yt khol do"))
        assertNull(match("whatsapp aur youtube kholo".replace("aur", "and")))
    }

    @Test fun theModelCanWriteThemToo() {
        assertEquals(Command.Do(Quick.TORCH_ON), CommandParser.parse("phone \"torch on\""))
        assertEquals(Command.Timer(90), CommandParser.parse("timer 90"))
        assertEquals(Command.Alarm(7, 30), CommandParser.parse("alarm 07:30"))
        for (bad in listOf("phone \"explode\"", "timer 0", "alarm 25:00")) assertThrows(bad, BadCommand::class.java) { CommandParser.parse(bad) }
    }
}
