package freefall.core

/** Small judgements about spoken words that need no model, in English and in Hindi as it is often written. */
object Speech {
    private val openEnd = Regex(
        "\\b(?:and|then|or|but|to|for|the|a|an|my|of|with|from|if|because|saying|called|named|um+|uh+|hmm+|er+m?|" +
            "aur|phir|ki|ke|ka|ko|mein|se|par|matlab)$",
        RegexOption.IGNORE_CASE,
    )
    private val goodbye = Regex(
        "^(?:(?:ok(?:ay)?|no|nah|nope|nahi+n?|bas),? ?)*" +
            "(?:no|nah|nope|nahi+n?|bas|nothing(?: else)?|thanks?(?: you)?|that'?s (?:all|it)|that is all|stop(?: listening)?|bye|goodbye|cancel|kuch nahi+n?)?" +
            "(?:,? (?:thanks?(?: you)?|bye|nothing(?: else)?|that'?s (?:all|it)|i'?m (?:good|done)))*$",
        RegexOption.IGNORE_CASE,
    )
    private val yes = Regex("^(?:(?:yes|yeah|yep|yup|haa?n|sure|ok(?:ay)?)(?: please)?|go ahead|do it|yes,? (?:go ahead|do it))$", RegexOption.IGNORE_CASE)
    private val no = Regex("^(?:no|nah|nope|nahi+n?|no thanks?|no thank you|don'?t|do not|stop|cancel|no,? (?:don'?t|stop|cancel))$", RegexOption.IGNORE_CASE)

    private fun bare(text: String) = text.trim().trimEnd('.', '!', '?', ',').trim().replace('’', '\'')

    /** Ends on a word that something must follow, like "open YouTube and". */
    fun cutOff(text: String) = openEnd.containsMatchIn(bare(text))

    /** An answer to "Anything else?" that means no. */
    fun goodbye(text: String) = bare(text).let { it.isNotEmpty() && goodbye.matches(it) }

    /** Yes, no, or null for anything that is not clearly one of them. */
    fun yesOrNo(text: String): Boolean? = bare(text).let { if (yes.matches(it)) true else if (no.matches(it)) false else null }

    /** The same request, whatever the recognizer did to its capitals and commas on second thought. */
    fun same(a: String, b: String) = plain(a) == plain(b)

    fun words(text: String) = plain(text).split(' ').count { it.isNotEmpty() }

    private fun plain(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()
}
