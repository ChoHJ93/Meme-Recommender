package com.memerec.hangul

/**
 * Builds Hangul syllables from two-set (두벌식) key presses.
 *
 * Feed it compatibility jamo ('ㄱ'..'ㅣ'). [input] returns the text that just became final;
 * [composing] is the syllable still being built, which the keyboard shows underlined.
 */
class HangulComposer {

    private var cho: Char? = null
    private var jung: Char? = null
    private var jong: Char? = null

    val composing: String
        get() {
            val c = cho
            val v = jung
            return when {
                c != null && v != null ->
                    (0xAC00 + (CHO.indexOf(c) * 21 + JUNG.indexOf(v)) * 28 + (jong?.let { JONG.indexOf(it) } ?: 0))
                        .toChar().toString()
                c != null -> c.toString()
                v != null -> v.toString()
                else -> ""
            }
        }

    /** Adds one jamo. Returns the text that is now final (often empty). */
    fun input(jamo: Char): String {
        require(isJamo(jamo)) { "not a jamo: $jamo" }
        return if (jamo in JUNG) vowel(jamo) else consonant(jamo)
    }

    private fun consonant(c: Char): String {
        val tail = jong
        if (cho != null && jung != null) {
            if (tail == null) {
                // ㄸ, ㅃ, ㅉ cannot close a syllable, so they start the next one.
                if (c in JONG) {
                    jong = c
                    return ""
                }
            } else {
                val pair = JONG_PAIRS["$tail$c"]
                if (pair != null) {
                    jong = pair
                    return ""
                }
            }
        }
        val done = composing
        clear()
        cho = c
        return done
    }

    private fun vowel(v: Char): String {
        val tail = jong
        if (tail != null) {
            // The final consonant moves over to start the next syllable (닭 + ㅣ → 달기).
            val split = JONG_SPLIT[tail]
            jong = split?.get(0)
            val done = composing
            clear()
            cho = split?.get(1) ?: tail
            jung = v
            return done
        }
        val current = jung
        if (current == null) {
            jung = v
            return ""
        }
        val pair = JUNG_PAIRS["$current$v"]
        if (pair != null) {
            jung = pair
            return ""
        }
        val done = composing
        clear()
        jung = v
        return done
    }

    /** Removes the last jamo of the syllable being built. Returns false when there is nothing to remove. */
    fun backspace(): Boolean {
        val tail = jong
        val v = jung
        when {
            tail != null -> jong = JONG_SPLIT[tail]?.get(0)
            v != null -> jung = JUNG_SPLIT[v]?.get(0)
            cho != null -> cho = null
            else -> return false
        }
        return true
    }

    /** Forgets the syllable being built. The caller decides what happens to the text on screen. */
    fun clear() {
        cho = null
        jung = null
        jong = null
    }

    companion object {
        private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        private const val JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
        // Index 0 means "no final consonant".
        private const val JONG = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

        private val JUNG_PAIRS = mapOf(
            "ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ',
        )
        private val JONG_PAIRS = mapOf(
            "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ',
            "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ',
        )
        private val JUNG_SPLIT = JUNG_PAIRS.entries.associate { it.value to it.key }
        private val JONG_SPLIT = JONG_PAIRS.entries.associate { it.value to it.key }

        fun isJamo(c: Char) = c in CHO || c in JUNG
    }
}
