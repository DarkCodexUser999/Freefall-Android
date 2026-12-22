package freefall.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationTest {
    @Test fun aPauseDoesNotEndIt() {
        val d = Dictation(start = 0)
        d.words("open YouTube", 1000)
        d.sessionEnded("Open YouTube", 1800) // The recognizer gave up after 0.8 s of silence.
        assertEquals(600, d.remaining(1800)) // Shorter than usual: this could be all of it.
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
        assertEquals(800, d.remaining(9000))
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
        assertTrue(d.remaining(3000) <= 0)
    }

    @Test fun shortCommandsStartSooner() {
        fun pauseAfter(words: String) = Dictation(start = 0).apply { words(words, 1000) }.remaining(1000)
        assertEquals(800, pauseAfter("scroll down"))
        assertEquals(1400, pauseAfter("open Netflix"))
        assertEquals(2000, pauseAfter("open YouTube and"))
        assertEquals(2000, pauseAfter("tell Anna I will be late"))
    }
}
