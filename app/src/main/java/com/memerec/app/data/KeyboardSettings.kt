package com.memerec.app.data

/** Every keyboard option, with the value it has until the user changes it. Switches store "1" or "0". */
enum class Pref(val key: String, val default: String) {
    MEME_SUGGEST("meme_suggest", "1"),
    AUTO_CAPITAL("auto_capital", "1"),
    DOUBLE_SPACE_PERIOD("double_space_period", "1"),
    NUMBER_ROW_KO("number_row_ko", "1"),
    NUMBER_ROW_EN("number_row_en", "1"),
    ALT_HINTS("alt_hints", "0"),
    SPACE_COMMA("space_comma", "1"),
    SPACE_PERIOD("space_period", "1"),
    EMAIL_PERIOD("email_period", "1"),
    EMAIL_COM("email_com", "1"),
    URL_PERIOD("url_period", "1"),
    URL_WWW_COM("url_www_com", "0"),
    /** Milliseconds a key must be held before its long-press action. */
    HOLD_MS("hold_ms", "300"),
    /** 0 slow, 1 normal, 2 fast. */
    BACKSPACE_SPEED("backspace_speed", "1"),
    SOUND("sound", "1"),
    VIBRATE("vibrate", "1"),
    /** 0 weak, 1 normal, 2 strong. */
    VIBRATE_STRENGTH("vibrate_strength", "1"),
    PREVIEW("preview", "1"),
    /** 0 moves the cursor, 1 starts voice input, 2 does nothing. */
    SPACE_HOLD("space_hold", "0"),
    /** Rubbing the keys moves the cursor; two fingers undo and redo. */
    GESTURES("gestures", "0"),
    /** Swiping the space bar changes the language. The language key stays either way. */
    LANGUAGE_SWIPE("language_swipe", "0"),
    /** Toolbar buttons after the meme button, in order. The first few are shown, the rest behind "more". */
    TOOLBAR_ORDER("toolbar_order", "emoji,clipboard,edit,settings,voice"),
    /** The skin tone modifier put on emoji that take one; empty for none. */
    SKIN_TONE("skin_tone", ""),
    /** system, light, dark, solid_light or solid_dark. */
    THEME("theme", "system"),
    /** 0 off, 1 to 4 one of the high contrast colour sets. */
    HIGH_CONTRAST("high_contrast", "0"),
    /** Height of the keys in percent of the usual height. Upright screen only, like the three below. */
    HEIGHT("height", "100"),
    /** Empty space left and right of the keyboard and under it, in dp. */
    SIDE_LEFT("side_left", "0"),
    SIDE_RIGHT("side_right", "0"),
    BOTTOM("bottom", "0"),
    /** The row under the keys with the voice input and hide keyboard buttons. Upright screen only. */
    BOTTOM_BUTTONS("bottom_buttons", "1"),
    /** Step of the key letter size, 0 to 6; 2 is the usual size. */
    FONT_SIZE("font_size", "2"),
    /** Upright screen: 0 the usual keyboard, 1 the one-handed keyboard. */
    MODE_PORTRAIT("mode_portrait", "0"),
    /** The side the one-handed keyboard sits on: right or left. */
    ONE_HAND_SIDE("one_hand_side", "right"),
    /** The symbols of the full stop key stay open after the finger lifts. */
    SYMBOLS_STAY("symbols_stay", "1"),
    /** The Korean keys: qwerty, danmoeum, cheonjiin, cheonjiin_plus, naratgeul, naratgeul_center, vega, vega_center, moakey_one or moakey_two. */
    KOREAN_LAYOUT("korean_layout", "qwerty"),
    /** The English keys: qwerty, qwertz, azerty or keypad (3x4). */
    ENGLISH_LAYOUT("english_layout", "qwerty"),
    /** Reads each typed key aloud. */
    READ_ALOUD("read_aloud", "0"),
    /** The voice keyboard the microphone button hands over to: empty for the first one found, "none", or its id. */
    VOICE_IME("voice_ime", ""),
}

/** The stored options, read once. Missing ones have their default. */
class KeyboardSettings(private val stored: Map<String, String> = emptyMap()) {
    operator fun get(pref: Pref): String = stored[pref.key] ?: pref.default
    fun on(pref: Pref) = get(pref) == "1"
    fun int(pref: Pref) = get(pref).toIntOrNull() ?: pref.default.toInt()
    /** How much larger or smaller than usual the key letters are. */
    val fontScale get() = 0.8f + 0.1f * int(Pref.FONT_SIZE).coerceIn(0, 6)
    fun with(pref: Pref, value: String) = KeyboardSettings(stored + (pref.key to value))

    override fun equals(other: Any?) = other is KeyboardSettings && Pref.entries.all { get(it) == other[it] }
    override fun hashCode() = Pref.entries.map { get(it) }.hashCode()
}
