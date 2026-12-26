package freefall.core

/** Things Android lets an app do directly, without opening anything or tapping. [words] is how the model writes them. */
enum class Quick(val words: String, val done: String) {
    TORCH_ON("torch on", "The flashlight is on."),
    TORCH_OFF("torch off", "The flashlight is off."),
    VOLUME_UP("volume up", "Turned the volume up."),
    VOLUME_DOWN("volume down", "Turned the volume down."),
    MUTE("mute", "Muted."),
    UNMUTE("unmute", "The sound is on again."),
    PLAY("play", "Playing."),
    PAUSE("pause", "Paused."),
    NEXT("next", "Skipped to the next one."),
    PREVIOUS("previous", "Went back to the one before."),
}

/** Understands the usual ways of asking for them, in English and in Hindi as it is often written and spoken. */
internal object QuickWords {
    private const val LIGHT = "(?:flash ?light|torch(?: ?light)?)"
    private const val MUSIC = "(?:music|song|songs|video|playback|track|gaana|gana)"

    private val phrases = listOf(
        "(?:(?:turn|switch) on (?:the |my )?$LIGHT|(?:turn|switch) (?:the |my )?$LIGHT on|$LIGHT (?:on(?: karo| kar do)?|jala(?:o| do)))" to Quick.TORCH_ON,
        "(?:(?:turn|switch) off (?:the |my )?$LIGHT|(?:turn|switch) (?:the |my )?$LIGHT off|$LIGHT (?:off(?: karo| kar do)?|band (?:karo|kar do)))" to Quick.TORCH_OFF,
        "(?:(?:turn (?:the )?)?volume up|(?:turn up|increase|raise) the volume|(?:increase|raise) volume|louder|volume badha(?:o| do))" to Quick.VOLUME_UP,
        "(?:(?:turn (?:the )?)?volume down|(?:turn down|decrease|lower|reduce) the volume|(?:decrease|lower|reduce) volume|quieter|volume (?:kam|ghata) ?(?:o|karo|kar do|do))" to Quick.VOLUME_DOWN,
        "(?:mute|mute (?:the )?(?:sound|volume|phone))" to Quick.MUTE,
        "(?:unmute|unmute (?:the )?(?:sound|volume|phone))" to Quick.UNMUTE,
        "(?:play|resume)(?: (?:the |my )?$MUSIC)?" to Quick.PLAY,
        "(?:pause|(?:pause|stop) (?:the |my )?$MUSIC|$MUSIC (?:band|pause) (?:karo|kar do))" to Quick.PAUSE,
        "(?:(?:play )?(?:the )?next (?:song|track|video)|skip(?: (?:this |the )?(?:song|track))?|agla gaana)" to Quick.NEXT,
        "(?:play )?(?:the )?previous (?:song|track|video)" to Quick.PREVIOUS,
    ).map { (words, quick) -> Regex("^$words$") to quick }

    private val timer = Regex("^(?:(?:set|start) (?:a |the )?timer (?:for|of) (.+?)|(?:set|start) (?:a |an )?(.+?) timer|(.+?) (?:ka )?timer(?: laga(?:o| do))?)$")
    private val length = Regex("^(\\w+)[ -](seconds?|secs?|minutes?|mins?|hours?)$")
    private val alarm = Regex("^(?:set (?:an |the |my )?alarm (?:for|at)|wake me(?: up)? at) (\\d{1,2})(?:[:. ](\\d{2}))? ?([ap])\\.? ?m\\.?$")
    private val numbers = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten").mapIndexed { i, n -> n to i + 1 }.toMap() +
        mapOf("a" to 1, "an" to 1, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "ek" to 1, "do" to 2, "paanch" to 5, "das" to 10)

    fun match(text: String): Command? {
        phrases.firstOrNull { it.first.matches(text) }?.let { return Command.Do(it.second) }
        timer.matchEntire(text)?.let { found ->
            val (count, unit) = length.matchEntire(found.groupValues.drop(1).first { it.isNotEmpty() })?.destructured ?: return null
            val number = count.toIntOrNull() ?: numbers[count] ?: return null
            val seconds = number * when (unit.first()) { 's' -> 1; 'm' -> 60; else -> 3600 }
            return if (seconds in 1..CommandParser.DAY) Command.Timer(seconds) else null
        }
        alarm.matchEntire(text)?.let {
            val hour = it.groupValues[1].toInt()
            val minute = it.groupValues[2].ifEmpty { "0" }.toInt()
            if (hour !in 1..12 || minute > 59) return null
            return Command.Alarm(hour % 12 + if (it.groupValues[3] == "p") 12 else 0, minute)
        }
        return null
    }
}
