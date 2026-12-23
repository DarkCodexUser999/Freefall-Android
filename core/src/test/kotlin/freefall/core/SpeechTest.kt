package freefall.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTest {
    @Test fun noticesWhenSomethingMustFollow() {
        for (text in listOf("open YouTube and", "send a message to", "search for", "um", "YouTube kholo aur")) assertTrue(text, Speech.cutOff(text))
        for (text in listOf("open YouTube", "go home", "call Anna", "scroll down", "turn the light on", "read my last message", "scroll down please")) assertFalse(text, Speech.cutOff(text))
    }

    @Test fun goodbyes() {
        for (text in listOf("no", "No thanks.", "no, that's all", "nothing else", "okay bye", "stop", "bas", "that’s it")) assertTrue(text, Speech.goodbye(text))
        for (text in listOf("", "no open the other one", "stop the music", "thanks now open maps", "cancel my alarm", "okay open maps")) assertFalse(text, Speech.goodbye(text))
    }

    @Test fun onlyAClearYesIsAYes() {
        for (text in listOf("yes", "Yeah.", "go ahead", "haan", "yes please")) assertEquals(text, true, Speech.yesOrNo(text))
        for (text in listOf("no", "don't", "cancel", "nahi")) assertEquals(text, false, Speech.yesOrNo(text))
        for (text in listOf("yes but to Anna", "what", "", "yesterday")) assertEquals(text, null, Speech.yesOrNo(text))
    }
}
