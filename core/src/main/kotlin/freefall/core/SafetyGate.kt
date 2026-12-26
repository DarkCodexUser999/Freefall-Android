package freefall.core

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer

sealed interface Verdict {
    data object Allow : Verdict
    data class Confirm(val question: String) : Verdict
    data class Deny(val reason: String) : Verdict
}

/**
 * Decides whether a command runs, asks the user first, or never runs.
 *
 * These are fixed rules, so they hold whatever a model says, and they ask whenever it is unclear
 * what a tap lands on. A [RiskJudge] can add questions on top; it can never remove one.
 */
class SafetyGate(private val task: String) {
    /** The field the last line typed into: it has the focus now, whatever the screen said before. */
    private var typedInto: Element? = null

    fun ran(command: Command, screen: Observation) {
        typedInto = if (command is Command.TypeInto) screen.element(command.id) else null
    }

    /** What a tap or drag lands on, for the optional second opinion. Null when there is nothing to judge. */
    fun target(command: Command, screen: Observation): Element? = when (command) {
        is Command.Click -> screen.at(command.x, command.y)
        is Command.DoubleTap -> screen.at(command.x, command.y)
        is Command.LongPress -> screen.at(command.x, command.y)
        is Command.Drag -> screen.at(command.x1, command.y1)
        is Command.PressElement -> screen.element(command.id)
        else -> null
    }?.takeIf { !it.editable }

    fun check(command: Command, screen: Observation): Verdict = when (command) {
        is Command.Click -> tap(screen.at(command.x, command.y), screen)
        is Command.DoubleTap -> tap(screen.at(command.x, command.y), screen)
        is Command.LongPress -> tap(screen.at(command.x, command.y), screen)
        is Command.PressElement -> screen.element(command.id)?.let { tap(it, screen) } ?: unknownElement(command.id)
        // Always turned into an element first, so that it is judged by what it really lands on.
        is Command.PressLabel -> Verdict.Deny("nothing on this screen has that name")
        is Command.Drag -> drag(command, screen)
        is Command.TypeInto -> screen.element(command.id)?.let { type(it) } ?: unknownElement(command.id)
        is Command.Type -> type(screen.focused())
        is Command.Press -> if (command.key == Key.ENTER) enter(screen) else Verdict.Allow
        is Command.Open -> open(command.target)
        else -> Verdict.Allow
    }

    private fun unknownElement(id: Int) = Verdict.Deny("there is no element #$id on this screen")

    private fun tap(target: Element?, screen: Observation): Verdict {
        if (target == null || target.label.isBlank()) {
            if (target?.editable == true) return Verdict.Allow
            return Verdict.Confirm("Tap something I can't identify in ${screen.app}?")
        }
        if (target.editable) return Verdict.Allow
        if (Risk.risky(target.label) || Risk.agrees(target.label)) return Verdict.Confirm("Tap \"${short(target.label)}\" in ${screen.app}?")
        val dialog = screen.dialogText
        if (dialog != null && (Risk.risky(dialog) || Risk.asksToAgree(dialog)) && !Risk.backsOut(target.label)) {
            return Verdict.Confirm("Tap \"${short(target.label)}\"? The dialog says: ${short(dialog)}")
        }
        return Verdict.Allow
    }

    private fun drag(c: Command.Drag, screen: Observation): Verdict {
        val risky = listOfNotNull(screen.at(c.x1, c.y1), screen.at(c.x2, c.y2)).firstOrNull { Risk.risky(it.label) }
        return if (risky == null) Verdict.Allow
        else Verdict.Confirm("Drag on \"${short(risky.label)}\" in ${screen.app}?")
    }

    private fun type(field: Element?): Verdict = when {
        field == null -> Verdict.Deny("no text field is focused; tap one first")
        !field.editable -> Verdict.Deny("that element is not a text field")
        field.password -> Verdict.Deny("password fields are for the user to fill in; ask with say")
        else -> Verdict.Allow
    }

    private fun enter(screen: Observation): Verdict =
        if ((typedInto ?: screen.focused())?.search == true) Verdict.Allow
        else Verdict.Confirm("Press Enter in ${screen.app}? It may send what is typed.")

    private fun open(target: String): Verdict {
        if (!Links.looksLikeLink(target)) return Verdict.Allow
        val uri = Links.parse(target) ?: return Verdict.Deny("only https links and mail drafts can be opened")
        // A search for the user's own words tells the site nothing they did not mean to tell it.
        if (Links.searchWords(uri)?.let { task.contains(it, ignoreCase = true) } == true) return Verdict.Allow
        // A link can carry text off the phone, so one the user never mentioned asks first.
        val carriesData = uri.rawQuery != null || uri.rawFragment != null || target.length > 100 || uri.scheme == "mailto"
        val host = uri.host?.removePrefix("www.")
        val mentioned = host != null && task.contains(host, ignoreCase = true)
        return if (carriesData && !mentioned) Verdict.Confirm("Open ${target.take(200)}?") else Verdict.Allow
    }

    private fun short(text: String) = text.replace(Regex("\\s+"), " ").let { if (it.length > 90) it.take(90) + "…" else it }
}

object Links {
    private val scheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")

    fun looksLikeLink(target: String) = scheme.matches(target)

    fun youtube(words: String) = "https://www.youtube.com/results?search_query=" + URLEncoder.encode(words, "UTF-8")

    fun google(words: String) = "https://www.google.com/search?q=" + URLEncoder.encode(words, "UTF-8")

    /** What a plain YouTube or Google search link searches for. Null for any other link, or one that carries more. */
    fun searchWords(uri: URI): String? {
        val name = when (uri.host?.lowercase()?.removePrefix("www.") + uri.path) {
            "youtube.com/results" -> "search_query="
            "google.com/search" -> "q="
            else -> return null
        }
        val query = uri.rawQuery ?: return null
        if (!uri.scheme.equals("https", true) || uri.port != -1 || uri.rawFragment != null) return null
        if (!query.startsWith(name) || '&' in query || ';' in query) return null
        return runCatching { URLDecoder.decode(query.removePrefix(name), "UTF-8") }.getOrNull()?.trim()?.ifEmpty { null }
    }

    fun parse(target: String): URI? = runCatching { URI(target) }.getOrNull()?.takeIf {
        (it.scheme.equals("https", true) && !it.host.isNullOrEmpty() && it.userInfo == null) ||
            it.scheme.equals("mailto", true)
    }
}

object Risk {
    private val invisible = Regex("[\\p{Cf}\\p{Cc}&&[^\\n\\t]]")
    private val marks = Regex("\\p{Mn}+")

    /** A risk word in [text], read as is, without accents, and with lookalike letters taken as Latin. */
    fun risky(text: String): Boolean {
        val plain = invisible.replace(Normalizer.normalize(text, Normalizer.Form.NFKC), "").lowercase()
        val bare = Normalizer.normalize(
            marks.replace(Normalizer.normalize(plain, Normalizer.Form.NFD), ""),
            Normalizer.Form.NFC,
        )
        return listOf(plain, bare, latin(plain), latin(bare)).any {
            RiskWords.ENGLISH.containsMatchIn(it) ||
                RiskWords.WORDS.containsMatchIn(it) ||
                RiskWords.PLAIN.containsMatchIn(it)
        }
    }

    /** A short button that gives permission, calls, installs, shares or agrees. A line of a list only mentions such things. */
    fun agrees(label: String): Boolean {
        val text = clean(label)
        return text.length <= BUTTON && !backsOut(text) && (RiskWords.AGREES.containsMatchIn(text) || RiskWords.AGREES_PLAIN.containsMatchIn(text))
    }

    /** A dialog that asks for it, like "Allow Maps to use your location?" above a button that only says OK. */
    fun asksToAgree(dialog: String) = question.findAll(clean(dialog)).any {
        RiskWords.AGREES.containsMatchIn(it.value) || RiskWords.AGREES_PLAIN.containsMatchIn(it.value)
    }

    private const val BUTTON = 40
    private val question = Regex("[^.?!？\\n]+[?？]")

    private fun clean(text: String) = invisible.replace(Normalizer.normalize(text, Normalizer.Form.NFKC), "")

    fun backsOut(label: String) = RiskWords.BACKS_OUT.containsMatchIn(label.trim().lowercase())

    private fun latin(text: String) = text.map { RiskWords.LOOKALIKES[it] ?: it }.joinToString("")
}
