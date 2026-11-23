package com.memerec.matching

import java.text.Normalizer

/** Character classes used to find word (eojeol) boundaries. */
internal enum class CharClass { HANGUL, JAMO, LATIN, DIGIT, OTHER }

internal fun classify(c: Char): CharClass = when {
    c in '가'..'힣' -> CharClass.HANGUL
    c in 'ㄱ'..'ㆎ' -> CharClass.JAMO
    c in 'a'..'z' -> CharClass.LATIN
    c in '0'..'9' -> CharClass.DIGIT
    else -> CharClass.OTHER
}

/**
 * Normalised text with separators removed, plus where each word starts and ends.
 * A word boundary is whitespace, punctuation, or a change of script
 * (so "웃겨ㅋㅋ" is two words: "웃겨" and "ㅋㅋ").
 */
class CompactText internal constructor(
    val text: String,
    internal val wordStart: BooleanArray,
    internal val wordEnd: BooleanArray,
)

object TextNormalizer {

    /** NFC, lower case, full-width to half-width, ㅜ to ㅠ, runs of 3+ equal characters cut to 2. */
    fun normalize(input: String): String {
        val nfc = Normalizer.normalize(input, Normalizer.Form.NFC)
        val sb = StringBuilder(nfc.length)
        for (raw in nfc) {
            var c = raw
            if (c in '！'..'～') c = (c.code - 0xFEE0).toChar()
            if (c == '　') c = ' '
            c = c.lowercaseChar()
            if (c == 'ㅜ') c = 'ㅠ'
            val n = sb.length
            if (n >= 2 && sb[n - 1] == c && sb[n - 2] == c) continue
            sb.append(c)
        }
        return sb.toString()
    }

    /** Normalised form of a tag or synonym: separators dropped. */
    fun surface(input: String): String =
        normalize(input).filter { classify(it) != CharClass.OTHER }

    fun compact(input: String): CompactText {
        val norm = normalize(input)
        val sb = StringBuilder(norm.length)
        val starts = ArrayList<Boolean>(norm.length)
        var prev: CharClass? = null
        for (c in norm) {
            val cls = classify(c)
            if (cls == CharClass.OTHER) {
                prev = null
                continue
            }
            starts.add(prev == null || prev != cls)
            sb.append(c)
            prev = cls
        }
        val n = sb.length
        val ws = BooleanArray(n) { starts[it] }
        val we = BooleanArray(n) { it == n - 1 || ws[it + 1] }
        return CompactText(sb.toString(), ws, we)
    }
}
