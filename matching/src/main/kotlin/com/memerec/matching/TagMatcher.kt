package com.memerec.matching

/** One way of writing a tag: [surface] is already normalised with [TextNormalizer.surface]. */
data class Surface(val surface: String, val tagId: Long)

data class MatchHit(val tagId: Long, val start: Int, val end: Int)

/**
 * Finds tags inside typed text.
 *
 * Rules:
 *  - only the last [WINDOW] characters before the cursor are looked at;
 *  - a surface of 3+ characters matches anywhere;
 *  - a 2 character surface matches only at the start of a word;
 *  - a 1 character surface matches only when it is the whole word;
 *  - hits are ordered by where they end (latest first), longer first on ties.
 */
class TagMatcher(surfaces: Collection<Surface>) {

    private val bySurface: Map<String, LongArray>
    private val maxLen: Int

    init {
        val grouped = HashMap<String, MutableSet<Long>>()
        for (s in surfaces) {
            if (s.surface.isEmpty()) continue
            grouped.getOrPut(s.surface) { LinkedHashSet() }.add(s.tagId)
        }
        bySurface = grouped.mapValues { it.value.toLongArray() }
        maxLen = bySurface.keys.maxOfOrNull { it.length } ?: 0
    }

    val isEmpty: Boolean get() = bySurface.isEmpty()

    fun match(textBeforeCursor: String): List<MatchHit> {
        if (maxLen == 0 || textBeforeCursor.isEmpty()) return emptyList()
        val compact = TextNormalizer.compact(textBeforeCursor.takeLast(WINDOW))
        val text = compact.text
        val hits = ArrayList<MatchHit>()
        val seen = HashSet<Long>()
        for (end in text.length downTo 1) {
            val longest = minOf(maxLen, end)
            for (len in longest downTo 1) {
                val start = end - len
                val ids = bySurface[text.substring(start, end)] ?: continue
                val allowed = when {
                    len >= 3 -> true
                    len == 2 -> compact.wordStart[start]
                    else -> compact.wordStart[start] && compact.wordEnd[start]
                }
                if (!allowed) continue
                for (id in ids) if (seen.add(id)) hits.add(MatchHit(id, start, end))
            }
        }
        return hits
    }

    companion object {
        const val WINDOW = 50
    }
}
