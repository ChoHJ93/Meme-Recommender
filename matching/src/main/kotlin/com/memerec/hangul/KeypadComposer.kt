package com.memerec.hangul

/**
 * How one keypad makes Hangul.
 *
 * [groups] are the consonant keys that cycle through their letters when pressed again (ㄱ → ㅋ → ㄲ); a
 * consonant outside them is typed as it is. [vowels] maps the presses of the vowel keys to the vowel
 * they make, written as the two-set keys that type it. In [vowels] and for the composer, `+` is the
 * 획추가 key and `*` the 쌍자음 key of 나랏글; [added] and [doubled] say what they do to a consonant.
 * [spaceBreaks] is true where the space bar first ends the letter being built.
 */
class KeypadRules(
    val groups: List<String>,
    val vowels: Map<String, String>,
    val added: Map<Char, Char> = emptyMap(),
    val doubled: Map<Char, Char> = emptyMap(),
    val spaceBreaks: Boolean = false,
) {
    internal val vowelKeys = vowels.keys.flatMap { it.toList() }.toSet() - ADD

    /** The two-set keys of a vowel back to its presses. Dots alone are left out. */
    internal val pressesOf = vowels.filterValues { it[0] != DOT && it[0] != TWO_DOTS }.entries.associate { it.value to it.key }

    companion object {
        const val ADD = '+'
        const val DOUBLE = '*'
        internal const val DOT = 'ㆍ'
        internal const val TWO_DOTS = 'ᆢ'

        private val STROKES = mapOf(
            "ㅣ" to "ㅣ", "ㆍ" to "ㆍ", "ㆍㆍ" to "ᆢ", "ㅡ" to "ㅡ",
            "ㅣㆍ" to "ㅏ", "ㅣㆍㅣ" to "ㅐ", "ㅣㆍㆍ" to "ㅑ", "ㅣㆍㆍㅣ" to "ㅒ",
            "ㆍㅣ" to "ㅓ", "ㆍㅣㅣ" to "ㅔ", "ㆍㆍㅣ" to "ㅕ", "ㆍㆍㅣㅣ" to "ㅖ",
            "ㆍㅡ" to "ㅗ", "ㆍㅡㅣ" to "ㅗㅣ", "ㆍㅡㅣㆍ" to "ㅗㅏ", "ㆍㅡㅣㆍㅣ" to "ㅗㅐ", "ㆍㆍㅡ" to "ㅛ",
            "ㅡㆍ" to "ㅜ", "ㅡㆍㅣ" to "ㅜㅣ", "ㅡㆍㆍ" to "ㅠ", "ㅡㆍㆍㅣ" to "ㅜㅓ", "ㅡㆍㆍㅣㅣ" to "ㅜㅔ",
            "ㅡㅣ" to "ㅡㅣ",
        )

        /** 천지인: the vowel strokes ㅣ, ㆍ and ㅡ, and seven consonant keys. */
        val CHEONJIIN = KeypadRules(listOf("ㄱㅋㄲ", "ㄴㄹ", "ㄷㅌㄸ", "ㅂㅍㅃ", "ㅅㅎㅆ", "ㅈㅊㅉ", "ㅇㅁ"), STROKES, spaceBreaks = true)

        /** 천지인 플러스 and 모아키: the same strokes, with a key for every consonant. */
        val STROKES_ONLY = KeypadRules(emptyList(), STROKES)

        /** 베가: every key holds two letters. ㅣ after a vowel closes it (ㅏ → ㅐ). */
        val VEGA = KeypadRules(
            listOf("ㄱㅋㄲ", "ㄷㅌㄸ", "ㄴㄹ", "ㅁㅅㅆ", "ㅂㅍㅃ", "ㅈㅊㅉ", "ㅇㅎ"),
            mapOf(
                "ㅣ" to "ㅣ", "ㅣㅣ" to "ㅡ", "ㅣㅣㅣ" to "ㅡㅣ",
                "ㅏ" to "ㅏ", "ㅏㅏ" to "ㅑ", "ㅏㅣ" to "ㅐ", "ㅏㅏㅣ" to "ㅒ",
                "ㅓ" to "ㅓ", "ㅓㅓ" to "ㅕ", "ㅓㅣ" to "ㅔ", "ㅓㅓㅣ" to "ㅖ",
                "ㅗ" to "ㅗ", "ㅗㅗ" to "ㅛ", "ㅜ" to "ㅜ", "ㅜㅜ" to "ㅠ",
            ),
            spaceBreaks = true,
        )

        /** 나랏글: 획추가 adds a stroke (ㄴ → ㄷ → ㅌ, ㅏ → ㅑ) and 쌍자음 doubles a consonant. */
        val NARATGEUL = KeypadRules(
            emptyList(),
            mapOf(
                "ㅏ" to "ㅏ", "ㅏㅏ" to "ㅓ", "ㅏ+" to "ㅑ", "ㅏㅏ+" to "ㅕ",
                "ㅏㅣ" to "ㅐ", "ㅏㅏㅣ" to "ㅔ", "ㅏ+ㅣ" to "ㅒ", "ㅏㅏ+ㅣ" to "ㅖ",
                "ㅗ" to "ㅗ", "ㅗㅗ" to "ㅜ", "ㅗ+" to "ㅛ", "ㅗㅗ+" to "ㅠ",
                "ㅣ" to "ㅣ", "ㅡ" to "ㅡ",
            ),
            added = mapOf('ㄱ' to 'ㅋ', 'ㄴ' to 'ㄷ', 'ㄷ' to 'ㅌ', 'ㅁ' to 'ㅂ', 'ㅂ' to 'ㅍ', 'ㅅ' to 'ㅈ', 'ㅈ' to 'ㅊ', 'ㅇ' to 'ㅎ'),
            doubled = mapOf(
                'ㄱ' to 'ㄲ', 'ㄷ' to 'ㄸ', 'ㅂ' to 'ㅃ', 'ㅅ' to 'ㅆ', 'ㅈ' to 'ㅉ',
                'ㄲ' to 'ㄱ', 'ㄸ' to 'ㄷ', 'ㅃ' to 'ㅂ', 'ㅆ' to 'ㅅ', 'ㅉ' to 'ㅈ',
            ),
        )

        /** 단모음: two-set keys without ㅑ ㅕ ㅛ ㅠ ㅒ ㅖ and without shift; pressing a key twice gives them. */
        val DANMOEUM = KeypadRules(
            listOf("ㄱㄲ", "ㄷㄸ", "ㅂㅃ", "ㅅㅆ", "ㅈㅉ"),
            mapOf(
                "ㅏ" to "ㅏ", "ㅏㅏ" to "ㅑ", "ㅓ" to "ㅓ", "ㅓㅓ" to "ㅕ", "ㅗ" to "ㅗ", "ㅗㅗ" to "ㅛ", "ㅜ" to "ㅜ", "ㅜㅜ" to "ㅠ",
                "ㅐ" to "ㅐ", "ㅐㅐ" to "ㅒ", "ㅔ" to "ㅔ", "ㅔㅔ" to "ㅖ", "ㅡ" to "ㅡ", "ㅣ" to "ㅣ",
            ),
        )
    }
}

/**
 * Builds Hangul from the keys of a keypad, as its [rules] say.
 *
 * It has the shape of [HangulComposer]: [input] returns the text that is finished, [composing] is the
 * text still being built. Up to two characters stay in [composing], because cycling a trailing
 * consonant can pull it back into the syllable before it (갈 + ㄱ = 갉).
 *
 * Pressing the same cycling consonant key again cycles. To type the same consonant twice, the caller
 * calls [pause] in between (after a wait), or ends the composition with [clear].
 */
class KeypadComposer(private val rules: KeypadRules) {

    /** The keys so far: a consonant, or the strokes of one vowel. */
    private val units = ArrayList<String>()
    private var lastKey = ' '

    var composing = ""
        private set

    /**
     * [key] is the first letter of the key pressed, [KeypadRules.ADD] or [KeypadRules.DOUBLE]. A whole
     * vowel (ㅏ) or any consonant is also taken, as what a pop-up or a swipe gives.
     */
    fun input(key: Char): String {
        val last = units.lastOrNull()
        val group = rules.groups.firstOrNull { it[0] == key }
        when {
            key == KeypadRules.ADD -> if (last != null) {
                if (last + key in rules.vowels) units[units.lastIndex] = last + key
                else rules.added[last[0]]?.let { units[units.lastIndex] = it.toString() }
            }
            key == KeypadRules.DOUBLE -> if (last != null) rules.doubled[last[0]]?.let { units[units.lastIndex] = it.toString() }
            key in rules.vowelKeys ->
                if (last != null && last in rules.vowels && (last + key) in rules.vowels) units[units.lastIndex] = last + key
                else units.add(key.toString())
            group != null && key == lastKey && last != null && last.length == 1 && last[0] in group ->
                units[units.lastIndex] = group[(group.indexOf(last[0]) + 1) % group.length].toString()
            else -> units.add(rules.pressesOf[key.toString()] ?: key.toString())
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

    /** Stops the next press of the same key from cycling. */
    fun pause() {
        lastKey = ' '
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
            val vowel = rules.vowels[unit]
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
        if (c !in '가'..'힣') return presses(c.toString())
        val index = c - '가'
        return listOf(INITIAL[index / 28 / 21].toString()) + presses(MEDIAL[index / 28 % 21]) +
            FINAL[index % 28].filter { it != ' ' }.map { it.toString() }
    }

    /** The units of a vowel written in two-set keys; a consonant is its own unit. */
    private fun presses(jamo: String): List<String> =
        rules.pressesOf[jamo]?.let { listOf(it) } ?: jamo.map { rules.pressesOf[it.toString()] ?: it.toString() }

    private companion object {
        const val KEEP = 2
        const val DOT = KeypadRules.DOT
        const val TWO_DOTS = KeypadRules.TWO_DOTS

        const val INITIAL = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        val MEDIAL = listOf(
            "ㅏ", "ㅐ", "ㅑ", "ㅒ", "ㅓ", "ㅔ", "ㅕ", "ㅖ", "ㅗ", "ㅗㅏ", "ㅗㅐ", "ㅗㅣ", "ㅛ", "ㅜ", "ㅜㅓ", "ㅜㅔ", "ㅜㅣ", "ㅠ", "ㅡ", "ㅡㅣ", "ㅣ",
        )
        val FINAL = listOf(
            "", "ㄱ", "ㄲ", "ㄱㅅ", "ㄴ", "ㄴㅈ", "ㄴㅎ", "ㄷ", "ㄹ", "ㄹㄱ", "ㄹㅁ", "ㄹㅂ", "ㄹㅅ", "ㄹㅌ", "ㄹㅍ", "ㄹㅎ",
            "ㅁ", "ㅂ", "ㅂㅅ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
        )
    }
}
