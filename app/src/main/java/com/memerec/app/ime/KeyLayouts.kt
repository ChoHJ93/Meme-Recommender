package com.memerec.app.ime

/** What a key does. [TEXT] keys type their label. */
enum class KeyKind { TEXT, SHIFT, BACKSPACE, SPACE, ENTER, SYMBOLS, LETTERS, LANGUAGE, SYMBOL_PAGE }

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

    fun korean(shift: Boolean, numberRow: Boolean, space: SpaceRow) =
        letters(if (shift) KOREAN_SHIFT else KOREAN, numberRow, space)

    fun english(shift: Boolean, numberRow: Boolean, space: SpaceRow) =
        letters(if (shift) ENGLISH.map { it.uppercase() } else ENGLISH, numberRow, space)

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

    /** The consonant keys of the 천지인 keypad, each named by the letters it cycles through. */
    private val KEYPAD_CONSONANTS = listOf("ㄱㅋ", "ㄴㄹ", "ㄷㅌ", "ㅂㅍ", "ㅅㅎ", "ㅈㅊ", "ㅇㅁ")

    /** Every key of the 천지인 keypad that goes to its composer. */
    val KEYPAD_KEYS = KEYPAD_CONSONANTS + listOf("ㅣ", "ㆍ", "ㅡ")

    /** The 천지인 keypad. The arrangement of the keys around the letters is our own until it is checked against a device. */
    fun cheonjiin(space: SpaceRow): KeyRows {
        val c = KEYPAD_CONSONANTS.map { Key(it) }
        val period = Key(".", alts = listOf(listOf(EDIT_SYMBOLS) + space.symbols[0], space.symbols[1]))
        return listOf(
            listOf(Key("ㅣ"), Key("ㆍ"), Key("ㅡ"), Key("⌫", KeyKind.BACKSPACE)),
            listOf(c[0], c[1], c[2], Key("⏎", KeyKind.ENTER)),
            listOf(c[3], c[4], c[5], period),
            listOf(Key("!#1", KeyKind.SYMBOLS, width = 0.5f), Key(LANGUAGE_LABEL, KeyKind.LANGUAGE, width = 0.5f), c[6], Key(" ", KeyKind.SPACE), Key(",")),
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
        listOf(Key("⇧", KeyKind.SHIFT, width = 1.5f)) + textRow(rows[2], SYMBOLS_1[2]) +
            Key("⌫", KeyKind.BACKSPACE, width = 1.5f),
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
