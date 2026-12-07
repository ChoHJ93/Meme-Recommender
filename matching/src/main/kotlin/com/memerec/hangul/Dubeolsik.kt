package com.memerec.hangul

/** The two-set (두벌식) layout of a physical keyboard: which jamo each letter key types. */
object Dubeolsik {
    private const val LETTERS = "qwertyuiopasdfghjklzxcvbnm"
    private const val JAMO = "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡ"
    private val SHIFTED = mapOf('ㅂ' to 'ㅃ', 'ㅈ' to 'ㅉ', 'ㄷ' to 'ㄸ', 'ㄱ' to 'ㄲ', 'ㅅ' to 'ㅆ', 'ㅐ' to 'ㅒ', 'ㅔ' to 'ㅖ')

    /** The jamo for the key labelled [letter] (a to z, either case), or null for any other key. */
    fun jamo(letter: Char, shift: Boolean): Char? {
        val plain = JAMO.getOrNull(LETTERS.indexOf(letter.lowercaseChar())) ?: return null
        return if (shift) SHIFTED[plain] ?: plain else plain
    }
}
