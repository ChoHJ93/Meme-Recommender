package com.memerec.typing

/**
 * A key that holds several characters, as on a 3x4 keypad: pressing it again swaps the character just
 * typed for the next one (a → b → c → a). [composing] is the character that can still change.
 */
class MultiTap {
    private var key = ""
    private var at = 0

    var composing = ""
        private set

    /** [characters] is what the pressed key holds. Returns the text that is finished. */
    fun input(characters: String): String {
        if (characters == key && composing.isNotEmpty()) {
            at = (at + 1) % characters.length
            composing = characters[at].toString()
            return ""
        }
        val done = composing
        key = characters
        at = 0
        composing = characters[0].toString()
        return done
    }

    /** Stops the next press of the same key from swapping the character. */
    fun pause() {
        key = ""
    }

    fun clear() {
        key = ""
        composing = ""
    }
}
