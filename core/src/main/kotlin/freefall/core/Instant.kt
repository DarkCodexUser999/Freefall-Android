package freefall.core

/** Short requests that need no model. Anything that only resembles one returns null and goes to the model. */
object Instant {
    private val polite = Regex("^(?:(?:please|can you|could you|would you|will you|hey|hi|ok|okay|freefall|now)\\b[,\\s]*)+(?=\\S)")
    private val scroll = Regex("^scroll (up|down)(?: a (?:little|bit|little bit))?$")
    private val openApp = Regex("^open (?:the )?([\\p{L}\\p{N} .'&+-]{1,40}?)(?: app)?$")
    private val openInHindi = Regex("^([\\p{L}\\p{N} .'&+-]{1,40}?)(?: app)? (?:kholo|khol do|kholna|open karo|open kar do)$")
    private val openThenSearch = Regex("^open (?:the )?(youtube|yt|google)(?: app)?(?:,| and| then| and then)? search (?:for )?(.+)$")
    private val searchSite = Regex("^search (?:on |in )?(youtube|yt|google) for (.+)$")
    private val searchOn = Regex("^search (?:for )?(.+) (?:on|in) (youtube|yt|google)$")
    private val nicknames = mapOf("yt" to "YouTube", "insta" to "Instagram", "fb" to "Facebook", "playstore" to "Play Store")
    private val tasky = Regex("\\b(?:and|then|in|into|on|to|with|for|from|settings for)\\b")
    private val furtherStep = Regex("\\b(?:and|then)\\b|,")

    fun match(request: String, width: Int, height: Int): Command? {
        val text = request.trim().trimEnd('.', '!').lowercase().replace(polite, "").removeSuffix(" please").trimEnd('?', ',').trim()
        when (text) {
            "go back", "back", "wapas jao", "piche jao", "peeche jao" -> return Command.Press(Key.BACK)
            "go home", "home", "home screen", "go to the home screen", "home jao" -> return Command.Press(Key.HOME)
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
        QuickWords.match(text)?.let { return it }
        search(text)?.let { return it }
        (openApp.matchEntire(text) ?: openInHindi.matchEntire(text))?.let {
            val name = it.groupValues[1].trim()
            val article = name.substringBefore(' ') in setOf("a", "an", "my", "this", "that", "new")
            if (!tasky.containsMatchIn(name) && !article) return Command.Open(nicknames[name] ?: name)
        }
        return null
    }

    /** Straight to the results. "Search for this and play the first one" has a second step, so it goes to the model. */
    private fun search(text: String): Command? {
        val (site, words) = openThenSearch.matchEntire(text)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: searchSite.matchEntire(text)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: searchOn.matchEntire(text)?.let { it.groupValues[2] to it.groupValues[1] }
            ?: return null
        if (furtherStep.containsMatchIn(words)) return null
        return Command.Open(if (site == "google") Links.google(words) else Links.youtube(words))
    }

    private fun page(width: Int, height: Int, sign: Int) =
        Command.Scroll(width / 2, height / 2, 0, sign * height * 7 / 10)
}
