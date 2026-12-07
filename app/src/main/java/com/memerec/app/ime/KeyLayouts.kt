package com.memerec.app.ime

/** What a key does. [TEXT] keys type their label. */
enum class KeyKind { TEXT, SHIFT, BACKSPACE, SPACE, ENTER, SYMBOLS, LETTERS, LANGUAGE, SYMBOL_PAGE }

/**
 * One key. [alt] is typed when the key is held. [width] is in units of an ordinary letter key.
 */
class Key(
    val label: String,
    val kind: KeyKind = KeyKind.TEXT,
    val alt: String? = null,
    val width: Float = 1f,
)

typealias KeyRows = List<List<Key>>

/** The key arrangements, following the Samsung Keyboard QWERTY layout with the number row on. */
object KeyLayouts {

    private const val NUMBERS = "1234567890"
    private val SYMBOLS_1 = listOf("+×÷=/_<>[]", "!@#₩%^&*()", "-'\":;,?")
    private val SYMBOLS_2 = listOf("`~\\|{}€£¥$", "°•○●□■♤♡◇♧", "☆▪¤《》¡¿")

    private val KOREAN = listOf("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
    private val KOREAN_SHIFT = listOf("ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
    private val ENGLISH = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    fun korean(shift: Boolean) = letters(if (shift) KOREAN_SHIFT else KOREAN, "한")

    fun english(shift: Boolean) =
        letters(if (shift) ENGLISH.map { it.uppercase() } else ENGLISH, "En")

    fun symbols(page: Int, letterLabel: String): KeyRows {
        val rows = if (page == 0) SYMBOLS_1 else SYMBOLS_2
        return listOf(
            textRow(NUMBERS),
            textRow(rows[0]),
            textRow(rows[1]),
            listOf(Key("${page + 1}/2", KeyKind.SYMBOL_PAGE, width = 1.5f)) + textRow(rows[2]) +
                Key("⌫", KeyKind.BACKSPACE, width = 1.5f),
            bottomRow(Key(letterLabel, KeyKind.LETTERS, width = 1.5f), language = null),
        )
    }

    fun numberPad(): KeyRows = listOf(
        textRow("123") + Key("⌫", KeyKind.BACKSPACE),
        textRow("456") + Key("-"),
        textRow("789") + Key(","),
        listOf(Key("+"), Key("0"), Key("."), Key("⏎", KeyKind.ENTER)),
    )

    /** Holding a letter key types the symbol at the same place on the first symbol page. */
    private fun letters(rows: List<String>, languageLabel: String): KeyRows = listOf(
        textRow(NUMBERS),
        textRow(rows[0], SYMBOLS_1[0]),
        textRow(rows[1], SYMBOLS_1[1]),
        listOf(Key("⇧", KeyKind.SHIFT, width = 1.5f)) + textRow(rows[2], SYMBOLS_1[2]) +
            Key("⌫", KeyKind.BACKSPACE, width = 1.5f),
        bottomRow(Key("!#1", KeyKind.SYMBOLS, width = 1.5f), Key(languageLabel, KeyKind.LANGUAGE, width = 1.2f)),
    )

    private fun bottomRow(first: Key, language: Key?): List<Key> {
        val spaceWidth = 10f - first.width - (language?.width ?: 0f) - 1f - 1f - 1.5f
        return listOfNotNull(
            first, language, Key(","), Key(" ", KeyKind.SPACE, width = spaceWidth), Key("."),
            Key("⏎", KeyKind.ENTER, width = 1.5f),
        )
    }

    private fun textRow(labels: String, alts: String? = null): List<Key> =
        labels.mapIndexed { i, c -> Key(c.toString(), alt = alts?.getOrNull(i)?.toString()) }
}
