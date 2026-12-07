package com.memerec.hangul

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HangulComposerTest {

    /** Types [keys] and returns everything on screen: final text plus the syllable being built. */
    private fun type(keys: String, composer: HangulComposer = HangulComposer()): String {
        val out = StringBuilder()
        keys.forEach { out.append(composer.input(it)) }
        return out.toString() + composer.composing
    }

    @Test fun plainSyllables() {
        assertEquals("안녕하세요", type("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ"))
    }

    @Test fun finalConsonantMovesToNextSyllable() {
        assertEquals("가나", type("ㄱㅏㄴㅏ"))
        assertEquals("달기", type("ㄷㅏㄹㄱㅣ"))
    }

    @Test fun compoundVowelsAndFinals() {
        assertEquals("과", type("ㄱㅗㅏ"))
        assertEquals("의", type("ㅇㅡㅣ"))
        assertEquals("닭", type("ㄷㅏㄹㄱ"))
        assertEquals("값", type("ㄱㅏㅂㅅ"))
        assertEquals("없다", type("ㅇㅓㅂㅅㄷㅏ"))
    }

    @Test fun vowelsThatDoNotCombineStartNewText() {
        assertEquals("ㅏㅏ", type("ㅏㅏ"))
        assertEquals("고ㅓ", type("ㄱㅗㅓ"))
    }

    @Test fun consonantsDoNotDoubleByRepeating() {
        assertEquals("ㄱㄱ", type("ㄱㄱ"))
        assertEquals("악ㄱ", type("ㅇㅏㄱㄱ"))
    }

    @Test fun doubleConsonantsThatCannotBeFinals() {
        assertEquals("아ㄸ", type("ㅇㅏㄸ"))
        assertEquals("있다", type("ㅇㅣㅆㄷㅏ"))
        assertEquals("아빠", type("ㅇㅏㅃㅏ"))
    }

    @Test fun laughterAndLoneJamo() {
        assertEquals("ㅋㅋㅋ", type("ㅋㅋㅋ"))
        assertEquals("ㅠㅠ", type("ㅠㅠ"))
        assertEquals("ㅏ가", type("ㅏㄱㅏ"))
    }

    @Test fun backspaceRemovesOneJamoAtATime() {
        val composer = HangulComposer()
        type("ㄷㅏㄹㄱ", composer)
        val steps = ArrayList<String>()
        while (composer.backspace()) steps.add(composer.composing)
        assertEquals(listOf("달", "다", "ㄷ", ""), steps)
    }

    @Test fun backspaceSplitsCompoundVowel() {
        val composer = HangulComposer()
        type("ㄱㅗㅏ", composer)
        composer.backspace()
        assertEquals("고", composer.composing)
    }

    @Test fun backspaceOnEmptyDoesNothing() {
        assertFalse(HangulComposer().backspace())
    }

    @Test fun clearForgetsTheSyllable() {
        val composer = HangulComposer()
        type("ㄱㅏ", composer)
        composer.clear()
        assertEquals("", composer.composing)
        assertEquals("나", type("ㄴㅏ", composer))
    }
}
