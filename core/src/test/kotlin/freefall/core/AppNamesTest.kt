package freefall.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AppNamesTest {
    private val apps = listOf("WhatsApp", "WhatsApp Business", "YouTube", "YouTube Music", "Netflix", "Swiggy", "Google Maps", "Maps", "Phone", "Photos")

    private fun match(name: String) = AppNames.match(name, apps)

    @Test fun findsWhatWasMeant() {
        for ((said, app) in listOf(
            "whatsapp" to "WhatsApp", "What's App" to "WhatsApp", "you tube" to "YouTube", "Swiggi" to "Swiggy", "net flix" to "Netflix",
            "Netflex" to "Netflix", "maps" to "Maps", "youtube music" to "YouTube Music",
        )) assertEquals(said, listOf(app), match(said))
    }

    @Test fun doesNotGuessWildly() {
        assertEquals(listOf("WhatsApp", "WhatsApp Business"), match("what"))
        assertEquals(emptyList<String>(), match("Phxxx"))
        assertEquals(emptyList<String>(), match("Spotify"))
        assertEquals(emptyList<String>(), match("!"))
    }
}
