package freefall.core

/** Short requests that need no model. Anything that only resembles one returns null and goes to the model. */
object Instant {
    private val polite = Regex("^(?:please|can you|could you|hey freefall|freefall)[,\\s]+")
    private val scroll = Regex("^scroll (up|down)(?: a (?:little|bit|little bit))?$")
    private val openApp = Regex("^open (?:the )?([\\p{L}\\p{N} .'&+-]{1,40}?)(?: app)?$")
    private val tasky = Regex("\\b(?:and|then|in|into|on|to|with|for|from|settings for)\\b")

    fun match(request: String, width: Int, height: Int): Command? {
        val text = request.trim().trimEnd('.', '!').lowercase().replace(polite, "").removeSuffix(" please").trim()
        when (text) {
            "go back", "back" -> return Command.Press(Key.BACK)
            "go home", "home", "home screen", "go to the home screen" -> return Command.Press(Key.HOME)
            "recent apps", "show recent apps", "recents" -> return Command.Press(Key.RECENTS)
            "show notifications", "open notifications", "notifications" -> return Command.Press(Key.NOTIFICATIONS)
            "page down" -> return page(width, height, 1)
            "page up" -> return page(width, height, -1)
        }
        scroll.matchEntire(text)?.let {
            val distance = if (text.endsWith("down") || text.endsWith("up")) height / 2 else height / 4
            val sign = if (it.groupValues[1] == "down") 1 else -1
            return Command.Scroll(width / 2, height / 2, 0, sign * distance)
        }
        openApp.matchEntire(text)?.let {
            val name = it.groupValues[1].trim()
            val article = name.substringBefore(' ') in setOf("a", "an", "my", "this", "that", "new")
            if (!tasky.containsMatchIn(name) && !article) return Command.Open(name)
        }
        return null
    }

    private fun page(width: Int, height: Int, sign: Int) =
        Command.Scroll(width / 2, height / 2, 0, sign * height * 7 / 10)
}
