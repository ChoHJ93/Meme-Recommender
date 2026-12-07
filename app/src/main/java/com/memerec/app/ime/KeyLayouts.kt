package com.memerec.app.ime

import com.memerec.hangul.HangulComposer
import com.memerec.hangul.KeypadRules

/** What a key does. [TEXT] keys type their label. [GAP] is empty room in a row. */
enum class KeyKind { TEXT, SHIFT, BACKSPACE, SPACE, ENTER, SYMBOLS, LETTERS, LANGUAGE, SYMBOL_PAGE, GAP }

/**
 * One key. [alts] is what holding the key offers, as rows of a pop-up; a single choice is typed without
 * a pop-up. [width] is in units of an ordinary letter key.
 */
class Key(
    val label: String,
    val kind: KeyKind = KeyKind.TEXT,
    val alts: List<List<String>> = emptyList(),
    val width: Float = 1f,
) {
    /** The one long-press choice, when there is exactly one. */
    val alt: String? get() = alts.singleOrNull()?.singleOrNull()
}

typealias KeyRows = List<List<Key>>

/** The kind of field being typed in, which decides the keys beside the space bar. */
enum class FieldKind { GENERAL, EMAIL, URL }

/**
 * The keys beside the space bar. [first] and [second] are the two "space key style" switches of [field]:
 * `,` and `.` in general fields, `.` and `.com` in e-mail fields, `.` and `www.`/`.com` in web address fields.
 */
data class SpaceRow(
    val field: FieldKind = FieldKind.GENERAL,
    val first: Boolean = true,
    val second: Boolean = true,
    /** What holding the full stop key offers: the user's "symbol favourites", in two rows. */
    val symbols: List<List<String>> = KeyLayouts.PERIOD_SYMBOLS,
)

/** The key arrangements, following the Samsung Keyboard QWERTY layout. */
object KeyLayouts {

    private const val NUMBERS = "1234567890"
    private val SYMBOLS_1 = listOf("+×÷=/_<>[]", "!@#₩%^&*()", "-'\":;,?")
    private val SYMBOLS_2 = listOf("`~\\|{}€£¥$", "°•○●□■♤♡◇♧", "☆▪¤《》¡¿")

    private val KOREAN = listOf("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
    private val KOREAN_SHIFT = listOf("ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
    private val ENGLISH = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    /** The default "symbol favourites" of the Samsung Keyboard. */
    val PERIOD_SYMBOLS = listOf(listOf("&", "^", "%", "$", "#"), listOf("…", "@", "'", "!", "?", ","))

    /** The first choice of the full stop key's pop-up. It opens the screen that changes the symbols. */
    const val EDIT_SYMBOLS = "✎"

    const val LANGUAGE_LABEL = "한/영"

    /** Splits eleven stored symbols into the two rows of the pop-up; anything else gives the default. */
    fun symbolRows(stored: String?): List<List<String>> {
        val symbols = stored?.split(" ")?.filter { it.isNotEmpty() }
        return if (symbols?.size == 11) listOf(symbols.take(5), symbols.drop(5)) else PERIOD_SYMBOLS
    }

    /** [layout] is one of the KOREAN_LAYOUT values. */
    fun korean(shift: Boolean, numberRow: Boolean, space: SpaceRow, layout: String = "qwerty"): KeyRows = when (layout) {
        "danmoeum" -> danmoeum(numberRow, space)
        "cheonjiin" -> cheonjiin()
        "cheonjiin_plus" -> cheonjiinPlus()
        "naratgeul" -> naratgeul()
        "naratgeul_center" -> centred(naratgeulLetters(), space)
        "vega" -> vega()
        "vega_center" -> centred(vegaLetters(), space)
        "moakey_one" -> moakeyOne()
        "moakey_two" -> moakeyTwo()
        else -> letters(if (shift) KOREAN_SHIFT else KOREAN, numberRow, space)
    }

    /** [layout] is one of the ENGLISH_LAYOUT values. */
    fun english(shift: Boolean, numberRow: Boolean, space: SpaceRow, layout: String = "qwerty"): KeyRows {
        fun cased(text: String) = if (shift) text.uppercase() else text
        return when (layout) {
            "qwertz" -> letters(QWERTZ.map(::cased), numberRow, space)
            "azerty" -> letters(AZERTY.map(::cased), numberRow, space)
            "keypad" -> listOf(
                listOf(pad(".,?!", "1"), pad(cased("abc"), "2"), pad(cased("def"), "3"), Key("⌫", KeyKind.BACKSPACE)),
                listOf(pad(cased("ghi"), "4"), pad(cased("jkl"), "5"), pad(cased("mno"), "6"), Key("⏎", KeyKind.ENTER)),
                listOf(pad(cased("pqrs"), "7"), pad(cased("tuv"), "8"), pad(cased("wxyz"), "9"), Key("⇧", KeyKind.SHIFT)),
                padBottom(Key("0")),
            )
            else -> letters(ENGLISH.map(::cased), numberRow, space)
        }
    }

    /** How the Korean [layout] makes Hangul, or null for the two-set keys. */
    fun rules(layout: String): KeypadRules? = when (layout) {
        "danmoeum" -> KeypadRules.DANMOEUM
        "cheonjiin" -> KeypadRules.CHEONJIIN
        "cheonjiin_plus", "moakey_one", "moakey_two" -> KeypadRules.STROKES_ONLY
        "naratgeul", "naratgeul_center" -> KeypadRules.NARATGEUL
        "vega", "vega_center" -> KeypadRules.VEGA
        else -> null
    }

    /** On 모아키 a swipe from a consonant key adds a vowel. */
    fun swipesVowels(layout: String) = layout.startsWith("moakey")

    /** What [text] from a keypad key means to its composer, or null when it is not for the composer. */
    fun keypadKey(text: String): Char? = when {
        text == ADD_STROKE -> KeypadRules.ADD
        text == DOUBLE -> KeypadRules.DOUBLE
        text.isNotEmpty() && text.all { HangulComposer.isJamo(it) || it == 'ㆍ' } -> text[0]
        else -> null
    }

    /** True for a key that holds several characters and swaps them when pressed again. */
    fun swaps(text: String) = text.lowercase() in SWAP_KEYS

    fun symbols(page: Int, letterLabel: String, space: SpaceRow): KeyRows {
        val rows = if (page == 0) SYMBOLS_1 else SYMBOLS_2
        return listOf(
            textRow(NUMBERS),
            textRow(rows[0]),
            textRow(rows[1]),
            listOf(Key("${page + 1}/2", KeyKind.SYMBOL_PAGE, width = 1.5f)) + textRow(rows[2]) +
                Key("⌫", KeyKind.BACKSPACE, width = 1.5f),
            bottomRow(Key(letterLabel, KeyKind.LETTERS, width = 1.5f), space),
        )
    }

    private const val ADD_STROKE = "획추가"
    private const val DOUBLE = "쌍자음"
    private val SWAP_KEYS = setOf(".,?!", ".,", "?!", "?'.!", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz")

    private val QWERTZ = listOf("qwertzuiop", "asdfghjkl", "yxcvbnm")
    private val AZERTY = listOf("azertyuiop", "qsdfghjklm", "wxcvbn")

    /** A keypad key; holding it types [hint], which is drawn in its corner. */
    private fun pad(label: String, hint: String? = null, width: Float = 1f) =
        Key(label, alts = if (hint == null) emptyList() else listOf(listOf(hint)), width = width)

    private fun backspace(width: Float = 1f) = Key("⌫", KeyKind.BACKSPACE, width = width)
    private fun enter(width: Float = 1f) = Key("⏎", KeyKind.ENTER, width = width)
    private fun space(width: Float = 1f) = Key(" ", KeyKind.SPACE, width = width)
    private fun symbolsKey(width: Float = 1f) = Key("!#1", KeyKind.SYMBOLS, width = width)
    private fun language(width: Float = 1f) = Key(LANGUAGE_LABEL, KeyKind.LANGUAGE, width = width)

    /** The last row of the 천지인 kind of keypad, around its [zero] key or keys. */
    private fun padBottom(vararg zero: Key) = listOf(symbolsKey(0.5f), language(0.5f)) + zero + space() + Key(",")

    private fun cheonjiin(): KeyRows = listOf(
        listOf(pad("ㅣ", "1"), pad("ㆍ", "2"), pad("ㅡ", "3"), backspace()),
        listOf(pad("ㄱㅋ", "4"), pad("ㄴㄹ", "5"), pad("ㄷㅌ", "6"), enter()),
        listOf(pad("ㅂㅍ", "7"), pad("ㅅㅎ", "8"), pad("ㅈㅊ", "9"), Key(".,?!")),
        padBottom(pad("ㅇㅁ", "0")),
    )

    private fun cheonjiinPlus(): KeyRows {
        fun half(label: String, hint: String? = null) = pad(label, hint, 0.5f)
        return listOf(
            listOf(pad("ㅣ", "1"), pad("ㆍ", "2"), pad("ㅡ", "3"), backspace()),
            listOf(half("ㄱ", "4"), half("ㅋ", "ㄲ"), half("ㄴ", "5"), half("ㄹ"), half("ㄷ", "6"), half("ㅌ", "ㄸ"), enter()),
            listOf(half("ㅂ", "7"), half("ㅍ", "ㅃ"), half("ㅅ", "8"), half("ㅎ", "ㅆ"), half("ㅈ", "9"), half("ㅊ", "ㅉ"), half(".,"), half("?!")),
            padBottom(half("ㅇ", "0"), half("ㅁ")),
        )
    }

    private fun vegaLetters() = listOf(
        listOf(pad("ㄱㅋ", "1"), pad("ㅣㅡ", "2"), pad("ㅏㅑ", "3")),
        listOf(pad("ㄷㅌ", "4"), pad("ㄴㄹ", "5"), pad("ㅓㅕ", "6")),
        listOf(pad("ㅁㅅ", "7"), pad("ㅂㅍ", "8"), pad("ㅗㅛ", "9")),
        listOf(pad("ㅈㅊ"), pad("ㅇㅎ", "0"), pad("ㅜㅠ")),
    )

    private fun naratgeulLetters() = listOf(
        listOf(pad("ㄱ", "1"), pad("ㄴ", "2"), pad("ㅏㅓ", "3")),
        listOf(pad("ㄹ", "4"), pad("ㅁ", "5"), pad("ㅗㅜ", "6")),
        listOf(pad("ㅅ", "7"), pad("ㅇ", "8"), pad("ㅣ", "9")),
        listOf(Key(ADD_STROKE), pad("ㅡ", "0"), Key(DOUBLE)),
    )

    /** The 베가 and 나랏글 keypads keep their other keys in one column on the right. */
    private fun rightColumn(letters: List<List<Key>>): KeyRows = listOf(
        letters[0] + backspace(),
        letters[1] + space(),
        letters[2] + Key(",", width = 0.5f) + enter(0.5f),
        letters[3] + symbolsKey(0.5f) + language(0.5f),
    )

    private fun vega() = rightColumn(vegaLetters())
    private fun naratgeul() = rightColumn(naratgeulLetters())

    /** The "중앙" keypads: the letters in the middle, the other keys in a narrower column on each side. */
    private fun centred(letters: List<List<Key>>, row: SpaceRow): KeyRows {
        val side = 0.75f
        val period = Key(".", alts = listOf(listOf(EDIT_SYMBOLS) + row.symbols[0], row.symbols[1]), width = side)
        return listOf(
            listOf(Key("?!", width = side)) + letters[0] + backspace(side),
            listOf(Key(",", width = side)) + letters[1] + space(side),
            listOf(language(side)) + letters[2] + enter(side),
            listOf(symbolsKey(side)) + letters[3] + period,
        )
    }

    private const val MOAKEY_SIDE = 0.6f

    /** The consonant rows both 모아키 keypads share, each after its symbol key on the left. */
    private fun moakeyRows(): List<List<Key>> {
        fun row(symbol: String, letters: String, hints: String = "") =
            listOf(Key(symbol, width = MOAKEY_SIDE)) + letters.mapIndexed { i, c -> pad(c.toString(), hints.getOrNull(i)?.toString()) }
        return listOf(row("~", "ㅃㅉㄸㄲㅆ"), row("^", "ㅂㅈㄷㄱㅅ", "12345"), row(";", "ㅁㄴㅇㄹㅎ", "67890"), row("*", "ㅋㅌㅊㅍ"))
    }

    private fun moakeyBottom(total: Float, extra: Key): List<Key> {
        val fixed = listOf(symbolsKey(0.8f), language(0.6f), Key(",", width = 0.6f), extra, enter(0.9f))
        return fixed.take(3) + space(total - fixed.sumOf { it.width.toDouble() }.toFloat()) + fixed.drop(3)
    }

    /** 한손 모아키. What the vowel key does on a device is not known; here it types ㅣ, and holding it offers ㅣ ㆍ ㅡ. */
    private fun moakeyOne(): KeyRows {
        val rows = moakeyRows()
        val vowels = Key("ㅣㆍㅡ", alts = listOf(listOf("ㅣ", "ㆍ", "ㅡ")), width = 0.8f)
        return listOf(
            rows[0] + Key("!", width = MOAKEY_SIDE),
            rows[1] + Key("?", width = MOAKEY_SIDE),
            rows[2] + Key(".", width = MOAKEY_SIDE),
            rows[3] + backspace(1f + MOAKEY_SIDE),
            moakeyBottom(5f + 2 * MOAKEY_SIDE, vowels),
        )
    }

    private fun moakeyTwo(): KeyRows {
        val rows = moakeyRows()
        return listOf(
            rows[0] + Key("#"),
            rows[1] + backspace(),
            rows[2] + Key("ㅣ"),
            rows[3] + Key("ㅡ") + Key("ㆍ"),
            moakeyBottom(6f + MOAKEY_SIDE, Key("?'.!", width = 0.6f)),
        )
    }

    /** 단모음: holding a consonant gives its double. */
    private fun danmoeum(numberRow: Boolean, row: SpaceRow): KeyRows {
        val doubles = mapOf('ㅂ' to "ㅃ", 'ㅈ' to "ㅉ", 'ㄷ' to "ㄸ", 'ㄱ' to "ㄲ", 'ㅅ' to "ㅆ")
        fun keys(letters: String) = letters.map { pad(it.toString(), doubles[it], 1.25f) }
        return listOfNotNull(
            if (numberRow) textRow(NUMBERS) else null,
            keys("ㅂㅈㄷㄱㅅㅗㅐㅔ"),
            keys("ㅁㄴㅇㄹㅎㅓㅏㅣ"),
            listOf(Key("", KeyKind.GAP)) + keys("ㅋㅌㅊㅍㅜㅡ") + backspace(1.5f),
            bottomRow(symbolsKey(1.5f), row),
        )
    }

    fun numberPad(): KeyRows = listOf(
        textRow("123") + Key("⌫", KeyKind.BACKSPACE),
        textRow("456") + Key("-"),
        textRow("789") + Key(","),
        listOf(Key("+"), Key("0"), Key("."), Key("⏎", KeyKind.ENTER)),
    )

    /**
     * Holding a letter key types the symbol at the same place on the first symbol page. Without the
     * number row, holding a key of the top row types its digit instead.
     */
    private fun letters(rows: List<String>, numberRow: Boolean, space: SpaceRow): KeyRows = listOfNotNull(
        if (numberRow) textRow(NUMBERS) else null,
        textRow(rows[0], if (numberRow) SYMBOLS_1[0] else NUMBERS),
        textRow(rows[1], SYMBOLS_1[1]),
        // A short third row (AZERTY) keeps shift and backspace at the edges.
        (10f - 3f - rows[2].length).let { spare ->
            val gap = if (spare > 0f) listOf(Key("", KeyKind.GAP, width = spare / 2)) else emptyList()
            listOf(Key("⇧", KeyKind.SHIFT, width = 1.5f)) + gap + textRow(rows[2], SYMBOLS_1[2]) + gap +
                Key("⌫", KeyKind.BACKSPACE, width = 1.5f)
        },
        bottomRow(Key("!#1", KeyKind.SYMBOLS, width = 1.5f), space),
    )

    private fun bottomRow(first: Key, space: SpaceRow): List<Key> {
        val period = Key(".", alts = listOf(listOf(EDIT_SYMBOLS) + space.symbols[0], space.symbols[1]))
        val left: Key?
        val right: List<Key>
        when (space.field) {
            FieldKind.GENERAL -> {
                left = if (space.first) Key(",") else null
                right = listOfNotNull(if (space.second) period else null)
            }
            FieldKind.EMAIL -> {
                left = Key("@")
                right = listOfNotNull(if (space.first) period else null, if (space.second) Key(".com", width = 1.3f) else null)
            }
            FieldKind.URL -> {
                left = Key("/")
                // One key for both: tap for ".com", hold for "www.".
                val com = Key(".com", alts = listOf(listOf("www.")), width = 1.3f)
                right = listOfNotNull(if (space.first) period else null, if (space.second) com else null)
            }
        }
        val language = Key(LANGUAGE_LABEL, KeyKind.LANGUAGE, width = 1.2f)
        val enter = Key("⏎", KeyKind.ENTER, width = 1.5f)
        val fixed = listOfNotNull(first, language, left) + right + enter
        val spaceKey = Key(" ", KeyKind.SPACE, width = 10f - fixed.sumOf { it.width.toDouble() }.toFloat())
        return listOfNotNull(first, language, left, spaceKey) + right + enter
    }

    private fun textRow(labels: String, alts: String? = null): List<Key> =
        labels.mapIndexed { i, c ->
            Key(c.toString(), alts = alts?.getOrNull(i)?.let { listOf(listOf(it.toString())) } ?: emptyList())
        }
}
