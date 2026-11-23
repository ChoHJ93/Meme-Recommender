package com.memerec.app.ime

import android.content.Context
import android.provider.Settings
import java.io.File

/**
 * Remembers which keyboard the user normally types with, so the meme keyboard can return to it
 * even when the system has no "previous keyboard" on record.
 */
object HomeKeyboard {

    private fun file(context: Context) = File(context.filesDir, "home_keyboard")

    /** Called by the app: saves the current default keyboard unless it is the meme keyboard itself. */
    fun remember(context: Context) {
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?: return
        if (current.startsWith(context.packageName + "/")) return
        runCatching { file(context).writeText(current) }
    }

    fun read(context: Context): String? =
        runCatching { file(context).readText().trim().ifEmpty { null } }.getOrNull()
}
