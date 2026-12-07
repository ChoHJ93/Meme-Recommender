package com.memerec.hangul

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class KeypadComposerTest {

    /** Types [keys]; a space ends the composition, as the space bar does on the keypad. */
    private fun type(keys: String, rules: KeypadRules = KeypadRules.CHEONJIIN): String {
        val composer = KeypadComposer(rules)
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
        val composer = KeypadComposer(KeypadRules.CHEONJIIN)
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
    fun aPauseAllowsTheSameConsonantTwice() {
        val composer = KeypadComposer(KeypadRules.CHEONJIIN)
        val text = StringBuilder()
        "ㅇㅣㆍㄴ".forEach { text.append(composer.input(it)) }
        composer.pause()
        "ㄴㆍㆍㅣㅇ".forEach { text.append(composer.input(it)) }
        assertEquals("안녕", text.append(composer.composing).toString())
    }

    @Test
    fun aKeyForEveryConsonantNeedsNoCycling() {
        val rules = KeypadRules.STROKES_ONLY
        assertEquals("안녕", type("ㅇㅣㆍㄴㄴㆍㆍㅣㅇ", rules))
        assertEquals("까치", type("ㄲㅣㆍㅊㅣ", rules))
        // A swipe on a 모아키 consonant gives a whole vowel, and strokes go on from it.
        assertEquals("가", type("ㄱㅏ", rules))
        assertEquals("개", type("ㄱㅏㅣ", rules))
        assertEquals("과", type("ㄱㅗㅣㆍ", rules))
    }

    @Test
    fun vegaKeysHoldTwoLetters() {
        val rules = KeypadRules.VEGA
        assertEquals("한글", type("ㅇㅇㅏㄴㄱㅣㅣㄴㄴ", rules))
        assertEquals("퇴근", type("ㄷㄷㅗㅣㄱㅣㅣㄴ", rules))
        assertEquals("얘", type("ㅇㅏㅏㅣ", rules))
        assertEquals("의", type("ㅇㅣㅣㅣ", rules))
        assertEquals("왜", type("ㅇㅗㅏㅣ", rules))
        assertEquals("웨", type("ㅇㅜㅓㅣ", rules))
        assertEquals("쌀", type("ㅁㅁㅁㅏㄴㄴ", rules))
    }

    @Test
    fun naratgeulAddsStrokesAndDoubles() {
        val rules = KeypadRules.NARATGEUL
        assertEquals("한글", type("ㅇ+ㅏㄴㄱㅡㄹ", rules))
        assertEquals("퇴근", type("ㄴ++ㅗㅣㄱㅡㄴ", rules))
        assertEquals("짜장면", type("ㅅ+*ㅏㅅ+ㅏㅇㅁㅏㅏ+ㄴ", rules))
        assertEquals("우유", type("ㅇㅗㅗㅇㅗㅗ+", rules))
        assertEquals("예", type("ㅇㅏㅏ+ㅣ", rules))
        assertEquals("워", type("ㅇㅗㅗㅏㅏ", rules))
        assertEquals("각가", type("ㄱㅏㄱㄱㅏ", rules))
        // Taking back the stroke of ㅑ leaves ㅏ.
        val composer = KeypadComposer(rules)
        "ㅇㅏ+".forEach { composer.input(it) }
        assertEquals("야", composer.composing)
        composer.backspace()
        assertEquals("아", composer.composing)
    }

    @Test
    fun danmoeumDoublesByPressingTwice() {
        val rules = KeypadRules.DANMOEUM
        assertEquals("야구", type("ㅇㅏㅏㄱㅜ", rules))
        assertEquals("예", type("ㅇㅔㅔ", rules))
        assertEquals("있어요", type("ㅇㅣㅅㅅㅇㅓㅇㅗㅗ", rules))
        assertEquals("과", type("ㄱㅗㅏ", rules))
        assertEquals("퇴근", type("ㅌㅗㅣㄱㅡㄴ", rules))
        assertEquals("안녕", type("ㅇㅏㄴㄴㅓㅓㅇ", rules))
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
