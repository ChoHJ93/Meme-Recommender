package com.memerec.app.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyLayoutsTest {

    private fun bottom(rows: KeyRows) = rows.last().map { it.label }

    @Test
    fun everyRowIsTenKeysWide() {
        val spaces = listOf(
            SpaceRow(), SpaceRow(first = false, second = false),
            SpaceRow(FieldKind.EMAIL), SpaceRow(FieldKind.URL), SpaceRow(FieldKind.URL, second = false),
        )
        for (space in spaces) {
            val layouts = listOf(
                KeyLayouts.korean(false, true, space), KeyLayouts.english(true, false, space),
                KeyLayouts.symbols(0, "가", space), KeyLayouts.symbols(1, "abc", space),
            )
            for (rows in layouts) for (row in rows) {
                assert(row.sumOf { it.width.toDouble() } <= 10.001) { row.map { it.label } }
            }
            for (rows in layouts) assertEquals(10.0, rows.last().sumOf { it.width.toDouble() }, 0.001)
        }
    }

    @Test
    fun everyRowOfAKeypadIsAsWideAsTheOthers() {
        val korean = listOf("danmoeum", "cheonjiin", "cheonjiin_plus", "naratgeul", "naratgeul_center", "vega", "vega_center", "moakey_one", "moakey_two")
        val layouts = korean.map { KeyLayouts.korean(false, true, SpaceRow(), it) } +
            listOf("qwertz", "azerty", "keypad").map { KeyLayouts.english(false, true, SpaceRow(), it) }
        for (rows in layouts) {
            val widths = rows.drop(1).map { row -> row.sumOf { it.width.toDouble() } }
            // The row of nine letters (ㅁㄴㅇㄹ, asdf) is the only short one.
            assert(widths.all { it == 9.0 || Math.abs(it - widths.last()) < 0.001 }) { rows.map { row -> row.map { it.label } } }
        }
    }

    @Test
    fun keypadKeysGoToTheComposer() {
        assertEquals('ㄱ', KeyLayouts.keypadKey("ㄱㅋ"))
        assertEquals('ㆍ', KeyLayouts.keypadKey("ㆍ"))
        assertEquals('+', KeyLayouts.keypadKey("획추가"))
        assertEquals(null, KeyLayouts.keypadKey("4"))
        assertEquals(null, KeyLayouts.keypadKey(".,?!"))
        assert(KeyLayouts.swaps("ABC") && KeyLayouts.swaps(".,?!") && !KeyLayouts.swaps(".com"))
    }

    @Test
    fun spaceRowFollowsTheField() {
        assertEquals(listOf("!#1", "한/영", ",", " ", ".", "⏎"), bottom(KeyLayouts.korean(false, true, SpaceRow())))
        assertEquals(listOf("!#1", "한/영", " ", "⏎"), bottom(KeyLayouts.korean(false, true, SpaceRow(first = false, second = false))))
        assertEquals(listOf("!#1", "한/영", "@", " ", ".", ".com", "⏎"), bottom(KeyLayouts.english(false, true, SpaceRow(FieldKind.EMAIL))))
        assertEquals(listOf("!#1", "한/영", "/", " ", ".", ".com", "⏎"), bottom(KeyLayouts.english(false, true, SpaceRow(FieldKind.URL))))
        assertEquals(listOf("가", "한/영", ",", " ", ".", "⏎"), bottom(KeyLayouts.symbols(0, "가", SpaceRow())))
    }

    @Test
    fun withoutNumberRowTheTopRowHoldsTheDigits() {
        val rows = KeyLayouts.korean(false, false, SpaceRow())
        assertEquals(4, rows.size)
        assertEquals("1234567890", rows[0].joinToString("") { it.alt!! })
        assertEquals(5, KeyLayouts.korean(false, true, SpaceRow()).size)
    }
}
