package com.memerec.typing

/** Small typing decisions that need no Android classes, so they can be unit tested. */
object TypingRules {

    const val SPEED_SLOW = 0
    const val SPEED_NORMAL = 1
    const val SPEED_FAST = 2

    private val START_MS = longArrayOf(110, 70, 45)
    private val FLOOR_MS = longArrayOf(55, 25, 12)

    /**
     * How long to wait before the next deletion while backspace is held. [repeat] counts the deletions
     * already made by holding, from 0. Deleting speeds up the longer the key is held.
     */
    fun backspaceIntervalMs(repeat: Int, speed: Int): Long {
        val s = speed.coerceIn(SPEED_SLOW, SPEED_FAST)
        return (START_MS[s] - (repeat / 4) * 6L).coerceAtLeast(FLOOR_MS[s])
    }

    /**
     * True when a space typed right after [before] should turn the space already there into ". ".
     * [before] is the text just before the cursor; two characters are enough.
     */
    fun doubleSpaceMakesPeriod(before: CharSequence): Boolean {
        if (before.length < 2 || before[before.length - 1] != ' ') return false
        val previous = before[before.length - 2]
        return previous.isLetterOrDigit() || previous in ")]}\"'"
    }

    /** The word that ends at the cursor: the text after the last space or line break of [before]. */
    fun lastWord(before: CharSequence): String = before.takeLastWhile { !it.isWhitespace() }.toString()
}
