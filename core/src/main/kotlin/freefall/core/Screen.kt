package freefall.core

/** A control read from the accessibility tree. Bounds are in screenshot pixels. */
data class Element(
    val id: Int,
    val role: String,
    val label: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val editable: Boolean = false,
    val password: Boolean = false,
    val clickable: Boolean = false,
    val search: Boolean = false,
    val focused: Boolean = false,
    val checked: Boolean? = null,
) {
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    val area get() = (right - left).toLong() * (bottom - top)

    fun contains(x: Int, y: Int) = x in left until right && y in top until bottom
}

/** What the phone looked like at one moment. */
class Observation(
    val width: Int,
    val height: Int,
    val jpegBase64: String?,
    val app: String,
    val elements: List<Element>,
    /** The text of the dialog in front, if there is one: its buttons mean what it says. */
    val dialogText: String? = null,
) {
    fun element(id: Int): Element? = elements.firstOrNull { it.id == id }

    /**
     * The controls called [name]: exactly, or else as the first line of a row, or else as the start of a longer name.
     * More than one means it is unclear which is meant.
     */
    fun named(name: String): List<Element> {
        val wanted = name.trim()
        val controls = elements.filter { it.clickable || it.editable }
        return listOf<(String) -> Boolean>(
            { it.equals(wanted, true) },
            { it.startsWith("$wanted,", true) },
            { it.startsWith("$wanted ", true) },
        ).firstNotNullOfOrNull { test -> controls.filter { test(it.label.trim()) }.ifEmpty { null } }.orEmpty()
    }

    /** The smallest control under a pixel. */
    fun at(x: Int, y: Int): Element? =
        elements.filter { it.contains(x, y) && (it.clickable || it.editable) }.minByOrNull { it.area }
            ?: elements.filter { it.contains(x, y) }.minByOrNull { it.area }

    /** Too little to go on without a picture: a game, a map, a web page or a row of unnamed icons. */
    val needsPicture: Boolean
        get() {
            val controls = elements.filter { it.clickable || it.editable }
            val unnamed = controls.count { it.label.isBlank() }
            return controls.size - unnamed < 5 || unnamed * 3 > controls.size
        }

    fun with(picture: String?) = Observation(width, height, picture, app, elements, dialogText)

    fun focused(): Element? = elements.firstOrNull { it.focused && it.editable }
}

/** The grid a model writes its coordinates on. */
enum class Space {
    PIXELS,
    NORM1000;

    fun toPixels(c: Command, width: Int, height: Int): Command {
        fun x(v: Int) = if (this == NORM1000) v * width / 1000 else v
        fun y(v: Int) = if (this == NORM1000) v * height / 1000 else v
        fun px(v: Int) = inside(x(v), width)
        fun py(v: Int) = inside(y(v), height)
        return when (c) {
            is Command.Click -> Command.Click(px(c.x), py(c.y))
            is Command.DoubleTap -> Command.DoubleTap(px(c.x), py(c.y))
            is Command.LongPress -> Command.LongPress(px(c.x), py(c.y))
            is Command.Point -> c.copy(x = px(c.x), y = py(c.y))
            is Command.Drag -> Command.Drag(px(c.x1), py(c.y1), px(c.x2), py(c.y2))
            is Command.Scroll -> Command.Scroll(px(c.x), py(c.y), x(c.dx), y(c.dy))
            else -> c
        }
    }

    private fun inside(v: Int, size: Int): Int {
        if (v < 0 || v > size) throw BadCommand("coordinates are outside the screenshot")
        return v.coerceAtMost(size - 1)
    }

    companion object {
        private val grid = Regex("^(?:qwen3-vl|qwen3\\.5|holo-?3(?:\\.\\d+)?)(?:$|[:-]).*")

        fun of(model: String): Space {
            val name = model.lowercase()
            return if ("gemini" in name || grid.matches(name.substringAfterLast('/'))) NORM1000 else PIXELS
        }
    }
}
