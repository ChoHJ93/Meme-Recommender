package com.memerec.hangul

/**
 * Builds Hangul from the keys of the 천지인 keypad: the three vowel strokes ㅣ, ㆍ and ㅡ, and consonant
 * keys that cycle through their letters when pressed again (ㄱ → ㅋ → ㄲ).
 *
 * It has the shape of [HangulComposer]: [input] returns the text that is finished, [composing] is the
 * text still being built. Up to two characters stay in [composing], because cycling a trailing
 * consonant can pull it back into the syllable before it (갈 + ㄱ = 갉).
 *
 * Pressing the same consonant key again always cycles. To type the same consonant twice, the caller
 * ends the composition in between with [clear] (the space bar does this on the keypad).
 */
class CheonjiinComposer {

    /** The keys so far: a consonant, or the strokes of one vowel. */
    private val units = ArrayList<String>()
    private var lastKey = ' '

    var composing = ""
        private set

    /** [key] is ㅣ, ㆍ, ㅡ or the first letter of a consonant key (ㄱ ㄴ ㄷ ㅂ ㅅ ㅈ ㅇ). */
    fun input(key: Char): String {
        val last = units.lastOrNull()
        if (key in STROKES) {
            if (last != null && last[0] in STROKES && (last + key) in VOWELS) units[units.lastIndex] = last + key
            else units.add(key.toString())
        } else {
            val group = GROUPS.first { it[0] == key }
            if (key == lastKey && last != null && last[0] in group) {
                units[units.lastIndex] = group[(group.indexOf(last[0]) + 1) % group.length].toString()
            } else {
                units.add(group[0].toString())
            }
        }
        lastKey = key
        val text = build()
        if (text.length <= KEEP) {
            composing = text
            return ""
        }
        // Everything before the last two characters can no longer change.
        val done = text.dropLast(KEEP)
        units.clear()
        text.takeLast(KEEP).forEach { units.addAll(split(it)) }
        composing = build()
        return done
    }

    /** Takes back the last stroke or consonant. False when there was nothing to take back. */
    fun backspace(): Boolean {
        val last = units.lastOrNull() ?: return false
        if (last.length > 1) units[units.lastIndex] = last.dropLast(1) else units.removeAt(units.lastIndex)
        lastKey = ' '
        composing = build()
        return true
    }

    fun clear() {
        units.clear()
        lastKey = ' '
        composing = ""
    }

    private fun build(): String {
        val composer = HangulComposer()
        val text = StringBuilder()
        for (unit in units) {
            val vowel = VOWELS[unit]
            when {
                vowel == null -> text.append(composer.input(unit[0]))
                // Dots that are not a vowel yet are shown as they are.
                vowel[0] == DOT || vowel[0] == TWO_DOTS -> {
                    text.append(composer.composing).append(vowel)
                    composer.clear()
                }
                else -> vowel.forEach { text.append(composer.input(it)) }
            }
        }
        return text.append(composer.composing).toString()
    }

    /** The keys that give [c] again. */
    private fun split(c: Char): List<String> {
        if (c == DOT) return listOf(DOT.toString())
        if (c == TWO_DOTS) return listOf("$DOT$DOT")
        if (c !in '가'..'힣') return listOf(STROKES_OF[c.toString()] ?: c.toString())
        val index = c - '가'
        val medial = MEDIAL[index / 28 % 21]
        return listOf(INITIAL[index / 28 / 21].toString(), STROKES_OF.getValue(medial)) +
            FINAL[index % 28].filter { it != ' ' }.map { it.toString() }
    }

    private companion object {
        const val KEEP = 2
        const val DOT = 'ㆍ'
        const val TWO_DOTS = 'ᆢ'
        const val STROKES = "ㅣㆍㅡ"
        val GROUPS = listOf("ㄱㅋㄲ", "ㄴㄹ", "ㄷㅌㄸ", "ㅂㅍㅃ", "ㅅㅎㅆ", "ㅈㅊㅉ", "ㅇㅁ")

        /** Strokes to the vowel they draw, written as the two-set keys that type it. */
        val VOWELS = mapOf(
            "ㅣ" to "ㅣ", "ㆍ" to "ㆍ", "ㆍㆍ" to "ᆢ", "ㅡ" to "ㅡ",
            "ㅣㆍ" to "ㅏ", "ㅣㆍㅣ" to "ㅐ", "ㅣㆍㆍ" to "ㅑ", "ㅣㆍㆍㅣ" to "ㅒ",
            "ㆍㅣ" to "ㅓ", "ㆍㅣㅣ" to "ㅔ", "ㆍㆍㅣ" to "ㅕ", "ㆍㆍㅣㅣ" to "ㅖ",
            "ㆍㅡ" to "ㅗ", "ㆍㅡㅣ" to "ㅗㅣ", "ㆍㅡㅣㆍ" to "ㅗㅏ", "ㆍㅡㅣㆍㅣ" to "ㅗㅐ", "ㆍㆍㅡ" to "ㅛ",
            "ㅡㆍ" to "ㅜ", "ㅡㆍㅣ" to "ㅜㅣ", "ㅡㆍㆍ" to "ㅠ", "ㅡㆍㆍㅣ" to "ㅜㅓ", "ㅡㆍㆍㅣㅣ" to "ㅜㅔ",
            "ㅡㅣ" to "ㅡㅣ",
        )

        const val INITIAL = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        val MEDIAL = listOf(
            "ㅏ", "ㅐ", "ㅑ", "ㅒ", "ㅓ", "ㅔ", "ㅕ", "ㅖ", "ㅗ", "ㅗㅏ", "ㅗㅐ", "ㅗㅣ", "ㅛ", "ㅜ", "ㅜㅓ", "ㅜㅔ", "ㅜㅣ", "ㅠ", "ㅡ", "ㅡㅣ", "ㅣ",
        )
        val FINAL = listOf(
            "", "ㄱ", "ㄲ", "ㄱㅅ", "ㄴ", "ㄴㅈ", "ㄴㅎ", "ㄷ", "ㄹ", "ㄹㄱ", "ㄹㅁ", "ㄹㅂ", "ㄹㅅ", "ㄹㅌ", "ㄹㅍ", "ㄹㅎ",
            "ㅁ", "ㅂ", "ㅂㅅ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
        )

        /** The two-set keys of a vowel back to its strokes. Dots alone are left out. */
        val STROKES_OF = VOWELS.filterValues { it[0] != DOT && it[0] != TWO_DOTS }.entries.associate { it.value to it.key }
    }
}
