package freefall.core

/** Finds an app by the name somebody said, typed or guessed. */
object AppNames {
    /** The names in [installed] that fit [wanted] best: usually one, several when it is unclear, none when nothing fits. */
    fun match(wanted: String, installed: Collection<String>): List<String> {
        val name = bare(wanted)
        if (name.isEmpty()) return emptyList()
        val tests = listOf<(String) -> Boolean>(
            { it.equals(wanted.trim(), true) },
            { bare(it) == name },
            { bare(it).startsWith(name) },
            { name in bare(it) },
            // Speech recognition writes "Swiggi" or "Netflex". One wrong letter, or two in a long name.
            { name.length >= 5 && distance(name, bare(it)) <= if (name.length >= 8) 2 else 1 },
        )
        return tests.firstNotNullOfOrNull { test -> installed.filter(test).distinct().ifEmpty { null } }.orEmpty()
    }

    /** "What's App" and "WhatsApp" are the same name. */
    private fun bare(name: String) = name.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), "")

    /** How many letters have to be added, removed or changed to get from one to the other. */
    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
            row = next
        }
        return row.last()
    }
}
