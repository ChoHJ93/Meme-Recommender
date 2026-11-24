package com.memerec.matching

/** One way of writing a tag: [surface] is already normalised with [TextNormalizer.surface]. */
data class Surface(val surface: String, val tagId: Long)

/** [end] is the position just after the match in the normalised text; [length] is the surface length. */
data class MatchHit(val tagId: Long, val end: Int, val length: Int)

/**
 * Finds tags inside typed text.
 *
 * Rules:
 *  - only the last [WINDOW] characters before the cursor are looked at;
 *  - a surface of 3+ characters matches anywhere;
 *  - a 2 character surface matches only at the start of a word;
 *  - a 1 character surface matches only when it is the whole word;
 *  - a symbol-only surface ("?", "...") matches inside a run of symbols, repeats ignored;
 *  - hits are ordered by where they end (latest first), longer first on ties.
 */
class TagMatcher(surfaces: Collection<Surface>) {

    private val bySurface: Map<String, LongArray>
    private val bySymbols: Map<String, LongArray>
    private val maxLen: Int

    init {
        val grouped = HashMap<String, MutableSet<Long>>()
        for (s in surfaces) {
            if (s.surface.isEmpty()) continue
            grouped.getOrPut(s.surface) { LinkedHashSet() }.add(s.tagId)
        }
        val all = grouped.mapValues { it.value.toLongArray() }
        bySymbols = all.filterKeys { TextNormalizer.isSymbolSurface(it) }
        bySurface = all - bySymbols.keys
        maxLen = bySurface.keys.maxOfOrNull { it.length } ?: 0
    }

    val isEmpty: Boolean get() = bySurface.isEmpty() && bySymbols.isEmpty()

    fun match(textBeforeCursor: String): List<MatchHit> {
        if (isEmpty || textBeforeCursor.isEmpty()) return emptyList()
        val compact = TextNormalizer.compact(textBeforeCursor.takeLast(WINDOW))
        val found = ArrayList<MatchHit>()
        matchWords(compact, found)
        if (bySymbols.isNotEmpty()) matchSymbols(compact.normalized, found)
        found.sortWith(compareByDescending<MatchHit> { it.end }.thenByDescending { it.length })
        val seen = HashSet<Long>()
        return found.filter { seen.add(it.tagId) }
    }

    private fun matchWords(compact: CompactText, out: MutableList<MatchHit>) {
        val text = compact.text
        for (end in text.length downTo 1) {
            for (len in minOf(maxLen, end) downTo 1) {
                val start = end - len
                val ids = bySurface[text.substring(start, end)] ?: continue
                val allowed = when {
                    len >= 3 -> true
                    len == 2 -> compact.wordStart[start]
                    else -> compact.wordStart[start] && compact.wordEnd[start]
                }
                if (allowed) for (id in ids) out.add(MatchHit(id, compact.rawEnd[end - 1], len))
            }
        }
    }

    /** Symbols are compared run by run with repeats cut to one, so the tag "?" matches "???" and "?!". */
    private fun matchSymbols(normalized: String, out: MutableList<MatchHit>) {
        val run = StringBuilder()
        val ends = ArrayList<Int>()
        fun flush() {
            if (run.isEmpty()) return
            for ((symbols, ids) in bySymbols) {
                var at = run.indexOf(symbols)
                while (at >= 0) {
                    val end = ends[at + symbols.length - 1]
                    for (id in ids) out.add(MatchHit(id, end, symbols.length))
                    at = run.indexOf(symbols, at + 1)
                }
            }
            run.setLength(0)
            ends.clear()
        }
        for ((i, c) in normalized.withIndex()) {
            if (classify(c) != CharClass.OTHER || c.isWhitespace()) {
                flush()
            } else if (run.isNotEmpty() && run.last() == c) {
                ends[ends.size - 1] = i + 1
            } else {
                run.append(c)
                ends.add(i + 1)
            }
        }
        flush()
    }

    companion object {
        const val WINDOW = 50
    }
}
