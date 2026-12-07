package com.memerec.typing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingRulesTest {

    @Test fun backspaceSpeedsUpAndStopsAtAFloor() {
        val normal = (0..200).map { TypingRules.backspaceIntervalMs(it, TypingRules.SPEED_NORMAL) }
        assertEquals(70L, normal.first())
        assertEquals(25L, normal.last())
        assertTrue(normal.zipWithNext().all { (a, b) -> b <= a })
    }

    @Test fun fasterSettingIsNeverSlower() {
        for (repeat in 0..100) {
            val slow = TypingRules.backspaceIntervalMs(repeat, TypingRules.SPEED_SLOW)
            val normal = TypingRules.backspaceIntervalMs(repeat, TypingRules.SPEED_NORMAL)
            val fast = TypingRules.backspaceIntervalMs(repeat, TypingRules.SPEED_FAST)
            assertTrue(slow >= normal && normal >= fast)
        }
    }

    @Test fun doubleSpaceAfterAWord() {
        assertTrue(TypingRules.doubleSpaceMakesPeriod("안녕 "))
        assertTrue(TypingRules.doubleSpaceMakesPeriod("ok "))
        assertTrue(TypingRules.doubleSpaceMakesPeriod("(끝) "))
    }

    @Test fun noPeriodAfterPunctuationOrAtTheStart() {
        assertFalse(TypingRules.doubleSpaceMakesPeriod("끝. "))
        assertFalse(TypingRules.doubleSpaceMakesPeriod("  "))
        assertFalse(TypingRules.doubleSpaceMakesPeriod(" "))
        assertFalse(TypingRules.doubleSpaceMakesPeriod(""))
        assertFalse(TypingRules.doubleSpaceMakesPeriod("안녕"))
        assertFalse(TypingRules.doubleSpaceMakesPeriod("ㅋㅋ, "))
    }
}
