package com.memerec.app.data

import android.content.Context
import java.io.File

/**
 * The keyboard writes only its own settings and kept lists to the database. When a meme is sent it appends "imageId,time" here,
 * and the app folds the lines into the database the next time it starts.
 * Nothing the user typed is ever written.
 */
object UsageLog {

    private fun file(context: Context) = File(context.filesDir, "usage.log")

    fun append(context: Context, imageId: Long) {
        runCatching { file(context).appendText("$imageId,${System.currentTimeMillis()}\n") }
    }

    /** Uses recorded by the keyboard that the app has not merged yet. */
    fun pending(context: Context): List<Pair<Long, Long>> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return runCatching {
            f.readLines().mapNotNull { line ->
                val parts = line.split(',')
                val id = parts.getOrNull(0)?.toLongOrNull()
                val time = parts.getOrNull(1)?.toLongOrNull()
                if (id != null && time != null) id to time else null
            }
        }.getOrDefault(emptyList())
    }

    fun merge(context: Context, db: Db) {
        val f = file(context)
        if (!f.exists()) return
        val staged = File(context.filesDir, "usage.merging")
        if (!f.renameTo(staged)) return
        runCatching {
            staged.readLines().forEach { line ->
                val parts = line.split(',')
                val id = parts.getOrNull(0)?.toLongOrNull() ?: return@forEach
                val time = parts.getOrNull(1)?.toLongOrNull() ?: return@forEach
                db.recordUse(id, time)
            }
        }
        staged.delete()
    }
}
