package com.memerec.app.ime

import android.graphics.Color
import com.memerec.app.data.KeyboardSettings
import com.memerec.app.data.Pref

/** Every colour the keyboard draws with. Chosen by the theme, or by the high contrast option when it is on. */
class KeyboardColors(
    val background: Int,
    /** Icons and text drawn straight on [background]. */
    val onBackground: Int,
    val key: Int,
    val action: Int,
    val pressed: Int,
    /** Text on [key], [action] and [float]. */
    val text: Int,
    val hint: Int,
    val accent: Int,
    val onAccent: Int,
    /** The pop-up and the enlarged letter. */
    val float: Int,
) {
    companion object {
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        const val THEME_SOLID_LIGHT = "solid_light"
        const val THEME_SOLID_DARK = "solid_dark"

        private fun rgb(r: Int, g: Int, b: Int) = Color.rgb(r, g, b)
        private val YELLOW = rgb(255, 235, 0)

        private val LIGHT = KeyboardColors(
            rgb(236, 239, 241), rgb(32, 33, 36), Color.WHITE, rgb(204, 208, 214), rgb(176, 182, 190),
            rgb(32, 33, 36), rgb(128, 134, 139), rgb(26, 86, 219), Color.WHITE, rgb(250, 250, 250),
        )
        private val DARK = KeyboardColors(
            rgb(32, 33, 36), rgb(232, 234, 237), rgb(60, 64, 67), rgb(44, 46, 50), rgb(95, 99, 104),
            rgb(232, 234, 237), rgb(154, 160, 166), rgb(138, 180, 248), rgb(32, 33, 36), rgb(80, 84, 88),
        )

        /** The same colours with keys that do not stand out from the background. */
        private fun solid(base: KeyboardColors) = KeyboardColors(
            base.background, base.onBackground, base.background, base.background, base.pressed,
            base.text, base.hint, base.accent, base.onAccent, base.float,
        )

        private val HIGH_CONTRAST = listOf(
            // Yellow keys on black.
            KeyboardColors(Color.BLACK, YELLOW, YELLOW, rgb(200, 180, 0), Color.WHITE, Color.BLACK, rgb(60, 60, 60), Color.WHITE, Color.BLACK, Color.WHITE),
            // White on black.
            KeyboardColors(Color.BLACK, Color.WHITE, rgb(40, 40, 40), rgb(70, 70, 70), rgb(120, 120, 120), Color.WHITE, rgb(200, 200, 200), YELLOW, Color.BLACK, rgb(70, 70, 70)),
            // Yellow on black.
            KeyboardColors(Color.BLACK, YELLOW, rgb(40, 40, 40), rgb(70, 70, 70), rgb(120, 120, 120), YELLOW, rgb(200, 190, 100), Color.WHITE, Color.BLACK, rgb(70, 70, 70)),
            // White on blue.
            KeyboardColors(rgb(0, 32, 96), Color.WHITE, rgb(0, 70, 180), rgb(0, 50, 130), rgb(80, 140, 255), Color.WHITE, rgb(200, 220, 255), YELLOW, Color.BLACK, rgb(0, 90, 220)),
        )

        fun of(settings: KeyboardSettings, systemDark: Boolean): KeyboardColors {
            HIGH_CONTRAST.getOrNull(settings.int(Pref.HIGH_CONTRAST) - 1)?.let { return it }
            return when (settings[Pref.THEME]) {
                THEME_LIGHT -> LIGHT
                THEME_DARK -> DARK
                THEME_SOLID_LIGHT -> solid(LIGHT)
                THEME_SOLID_DARK -> solid(DARK)
                else -> if (systemDark) DARK else LIGHT
            }
        }
    }
}
