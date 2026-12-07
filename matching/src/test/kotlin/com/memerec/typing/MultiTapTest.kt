package com.memerec.typing

import org.junit.Assert.assertEquals
import org.junit.Test

class MultiTapTest {

    @Test
    fun theSameKeySwapsTheCharacter() {
        val taps = MultiTap()
        assertEquals("", taps.input("abc"))
        assertEquals("a", taps.composing)
        taps.input("abc")
        assertEquals("b", taps.composing)
        taps.input("abc")
        taps.input("abc")
        assertEquals("a", taps.composing)
    }

    @Test
    fun anotherKeyFinishesTheCharacter() {
        val taps = MultiTap()
        taps.input("abc")
        taps.input("abc")
        assertEquals("b", taps.input("def"))
        assertEquals("d", taps.composing)
    }

    @Test
    fun afterAPauseTheSameKeyStartsAgain() {
        val taps = MultiTap()
        taps.input("abc")
        taps.pause()
        assertEquals("a", taps.input("abc"))
        assertEquals("a", taps.composing)
    }
}
