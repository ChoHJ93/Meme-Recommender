package com.memerec.hangul

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CheonjiinComposerTest {

    /** Types [keys]; a space ends the composition, as the space bar does on the keypad. */
    private fun type(keys: String): String {
        val composer = CheonjiinComposer()
        val text = StringBuilder()
        for (key in keys) {
            if (key == ' ') {
                text.append(composer.composing)
                composer.clear()
            } else {
                text.append(composer.input(key))
            }
        }
        return text.append(composer.composing).toString()
    }

    @Test
    fun strokesMakeVowels() {
        assertEquals("아", type("ㅇㅣㆍ"))
        assertEquals("어", type("ㅇㆍㅣ"))
        assertEquals("오", type("ㅇㆍㅡ"))
        assertEquals("우", type("ㅇㅡㆍ"))
        assertEquals("야", type("ㅇㅣㆍㆍ"))
        assertEquals("여", type("ㅇㆍㆍㅣ"))
        assertEquals("애", type("ㅇㅣㆍㅣ"))
        assertEquals("에", type("ㅇㆍㅣㅣ"))
        assertEquals("의", type("ㅇㅡㅣ"))
        assertEquals("와", type("ㅇㆍㅡㅣㆍ"))
        assertEquals("왜", type("ㅇㆍㅡㅣㆍㅣ"))
        assertEquals("워", type("ㅇㅡㆍㆍㅣ"))
        assertEquals("웨", type("ㅇㅡㆍㆍㅣㅣ"))
        assertEquals("위", type("ㅇㅡㆍㅣ"))
    }

    @Test
    fun sameKeyCyclesTheConsonant() {
        assertEquals("ㄱ", type("ㄱ"))
        assertEquals("ㅋ", type("ㄱㄱ"))
        assertEquals("ㄲ", type("ㄱㄱㄱ"))
        assertEquals("ㄱ", type("ㄱㄱㄱㄱ"))
        assertEquals("마", type("ㅇㅇㅣㆍ"))
        assertEquals("갘", type("ㄱㅣㆍㄱㄱ"))
    }

    @Test
    fun wordsAreBuiltSyllableBySyllable() {
        // ㄴ twice in a row would cycle to ㄹ, so the composition is ended in between.
        assertEquals("안녕", type("ㅇㅣㆍㄴ ㄴㆍㆍㅣㅇ"))
        assertEquals("아령", type("ㅇㅣㆍㄴㄴㆍㆍㅣㅇ"))
        assertEquals("퇴근", type("ㄷㄷㆍㅡㅣㄱㅡㄴ"))
        assertEquals("한글", type("ㅅㅅㅣㆍㄴㄱㅡㄴㄴ"))
    }

    @Test
    fun cyclingAFinalConsonantRemakesTheDoubleFinal() {
        // 가 + ㄴ + ㄴ(→ㄹ) is 갈, then ㄱ joins it as ㄺ.
        assertEquals("갉", type("ㄱㅣㆍㄴㄴㄱ"))
        // ㄴ then ㅈ make ㄵ; cycling ㅈ to ㅊ breaks it up again.
        assertEquals("앉", type("ㅇㅣㆍㄴㅈ"))
        assertEquals("안ㅊ", type("ㅇㅣㆍㄴㅈㅈ"))
    }

    @Test
    fun endingTheCompositionAllowsTheSameConsonantTwice() {
        assertEquals("각가", type("ㄱㅣㆍㄱ ㄱㅣㆍ"))
    }

    @Test
    fun backspaceTakesBackOneStroke() {
        val composer = CheonjiinComposer()
        "ㅇㅣㆍ".forEach { composer.input(it) }
        assertEquals("아", composer.composing)
        composer.backspace()
        assertEquals("이", composer.composing)
        composer.backspace()
        assertEquals("ㅇ", composer.composing)
        composer.backspace()
        assertEquals("", composer.composing)
        assertFalse(composer.backspace())
    }

    @Test
    fun physicalKeysMapToJamo() {
        assertEquals('ㄱ', Dubeolsik.jamo('r', false))
        assertEquals('ㄲ', Dubeolsik.jamo('R', true))
        assertEquals('ㅖ', Dubeolsik.jamo('p', true))
        assertEquals('ㅏ', Dubeolsik.jamo('k', true))
        assertNull(Dubeolsik.jamo('1', false))
    }
}
