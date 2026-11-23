package com.memerec.app.data

import android.content.Context
import com.memerec.matching.SituationDictionary
import com.memerec.matching.Surface
import com.memerec.matching.TagMatcher

data class Suggestion(val images: List<ImageRow>, val matchedTags: List<String>)

/** Picks memes for the text before the cursor. Used by the keyboard and by the in-app try-out. */
class Suggestions(private val context: Context, private val db: Db) {

    fun forText(textBeforeCursor: String, limit: Int = 40): Suggestion {
        val tags = db.matchableTags()
        if (tags.isEmpty() || textBeforeCursor.isBlank()) return Suggestion(emptyList(), emptyList())
        val names = tags.toMap()
        val surfaces = ArrayList<Surface>()
        for ((id, name) in tags) {
            SituationDictionary.surfacesFor(name).forEach { surfaces.add(Surface(it, id)) }
        }
        val hits = TagMatcher(surfaces).match(textBeforeCursor)
        val images = LinkedHashMap<Long, ImageRow>()
        val matched = ArrayList<String>()
        // Hits come latest-first, so the tag nearest the cursor fills the list first.
        for (hit in hits) {
            if (images.size >= limit) break
            val found = db.imagesForTag(hit.tagId, limit)
            if (found.isNotEmpty()) names[hit.tagId]?.let { matched.add(it) }
            for (image in found) {
                if (images.size >= limit) break
                images.putIfAbsent(image.id, image)
            }
        }
        return Suggestion(images.values.toList(), matched)
    }

    /** Recently sent memes, including ones the keyboard sent that the app has not merged yet. */
    fun recents(limit: Int = 40): List<ImageRow> {
        val out = LinkedHashMap<Long, ImageRow>()
        for ((id, _) in UsageLog.pending(context).asReversed()) {
            if (out.size >= limit) break
            if (id !in out) db.image(id)?.takeIf { it.state == ImageState.OK }?.let { out[id] = it }
        }
        for (image in db.recentImages(limit)) {
            if (out.size >= limit) break
            out.putIfAbsent(image.id, image)
        }
        return out.values.toList()
    }

    fun favorites(limit: Int = 40): List<ImageRow> = db.favoriteImages(limit)

    fun newest(limit: Int = 40): List<ImageRow> = db.newestImages(limit)
}
