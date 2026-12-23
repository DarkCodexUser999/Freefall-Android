package freefall.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationTest {
    @Test fun aPauseDoesNotEndIt() {
        val d = Dictation(start = 0)
        d.words("open YouTube", 1000)
        d.sessionEnded("Open YouTube", 1800) // The recognizer gave up after 0.8 s of silence.
        assertEquals(1200, d.remaining(1800))
        d.words("and search", 2300)
        assertEquals("Open YouTube and search", d.text)
        d.sessionEnded("and search for cats", 4600)
        assertTrue(d.remaining(4600) <= 0)
        assertEquals("Open YouTube and search for cats", d.text)
    }

    @Test fun silenceFromTheStartRunsOut() {
        val d = Dictation(start = 0)
        d.sessionEnded(null, 5000)
        assertEquals(3000, d.remaining(5000))
        assertEquals("", d.text)
    }

    @Test fun phonesThatOnlyReportTheEndGetTheFullPause() {
        val d = Dictation(start = 0)
        d.voice()
        assertTrue(d.remaining(60_000) > 0)
        d.sessionEnded("go home", 9000)
        assertEquals(2000, d.remaining(9000))
    }

    @Test fun wordsAreKeptWhenASessionFails() {
        val d = Dictation(start = 0)
        d.words("go home", 1000)
        d.sessionEnded(null, 1500)
        assertEquals("go home", d.text)
    }

    @Test fun noiseAfterTheWordsDoesNotKeepItOpen() {
        val d = Dictation(start = 0)
        d.words("go home", 1000)
        d.sessionEnded("go home", 2000)
        d.voice()
        assertEquals(0, d.remaining(3000))
    }

    @Test fun eachPauseIsAskedAboutOnce() {
        val d = Dictation(start = 0)
        assertEquals(null, d.toAskAbout(1000))
        d.words("open YouTube", 1000)
        assertEquals(null, d.toAskAbout(1500))
        assertEquals("open YouTube", d.toAskAbout(1700))
        d.sessionEnded("Open YouTube.", 1800)
        assertEquals(null, d.toAskAbout(1900)) // The same words, only tidied up.
        d.words("and", 2500)
        assertEquals("Open YouTube. and", d.toAskAbout(3200))
    }

    @Test fun anUnfinishedRequestGetsTimeToThink() {
        val d = Dictation(start = 0)
        d.words("send a message to", 1000)
        d.soundsUnfinished()
        assertEquals(6000, d.remaining(2000))
        d.words("send a message to Anna", 5000)
        assertEquals(2000, d.remaining(5000)) // New words, new judgement.
    }
}
