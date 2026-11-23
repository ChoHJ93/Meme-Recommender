package com.memerec.app.tagging

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.memerec.app.data.Db
import com.memerec.app.data.ImageFiles
import com.memerec.app.data.ImageRow
import com.memerec.app.data.TagSource
import com.memerec.matching.KeywordExtractor
import com.memerec.matching.SituationDictionary
import com.memerec.matching.TextNormalizer
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

object TagStatus {
    const val PENDING = 0
    const val DONE = 1
    const val FAILED = 2
}

/**
 * On-device tagging, no network:
 *  1. read the text in the image (Korean + Latin OCR, model bundled in the app);
 *  2. situations from the built-in dictionary found in that text  -> trusted, used for suggestions;
 *  3. remaining keywords from that text                           -> lowest weight;
 *  4. words from the file name                                     -> search only.
 */
class Tagger(private val context: Context, private val db: Db) {

    private val recognizer by lazy { TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()) }

    suspend fun tag(image: ImageRow) {
        try {
            val text = readText(image)
            applyTags(db, image, text)
            db.setOcrResult(image.id, text, TagStatus.DONE)
        } catch (e: Exception) {
            Log.w(TAG, "tagging failed for image ${image.id}", e)
            db.setOcrResult(image.id, "", TagStatus.FAILED)
        }
    }

    private suspend fun readText(image: ImageRow): String {
        var bitmap = ImageFiles.decode(context, image, 1600)
        // Small, low-resolution memes read noticeably better when enlarged first.
        val longer = maxOf(bitmap.width, bitmap.height)
        if (longer < 640) {
            val scaled = Bitmap.createScaledBitmap(bitmap, bitmap.width * 2, bitmap.height * 2, true)
            bitmap.recycle()
            bitmap = scaled
        }
        val input = InputImage.fromBitmap(bitmap, 0)
        return suspendCancellableCoroutine { cont ->
            recognizer.process(input)
                .addOnSuccessListener { result ->
                    bitmap.recycle()
                    cont.resume(result.textBlocks.joinToString("\n") { it.text })
                }
                .addOnFailureListener { e ->
                    bitmap.recycle()
                    Log.w(TAG, "OCR failed", e)
                    cont.resume("")
                }
        }
    }

    companion object {
        private const val TAG = "Tagger"

        fun applyTags(db: Db, image: ImageRow, ocrText: String) {
            val situations = SituationDictionary.findGroups(ocrText)
            situations.forEach { db.addTag(image.id, it, TagSource.DICTIONARY) }
            val taken = situations.map { TextNormalizer.surface(it) }.toHashSet()
            for (keyword in KeywordExtractor.extract(ocrText)) {
                // A keyword the dictionary already covers would only duplicate the situation tag.
                if (SituationDictionary.groupOf(keyword) != null) continue
                if (SituationDictionary.findGroups(keyword).isNotEmpty()) continue
                if (taken.add(keyword)) db.addTag(image.id, keyword, TagSource.OCR)
            }
            val baseName = image.name.substringBeforeLast('.').replace(Regex("[_\\-.()\\[\\]]+"), " ")
            for (keyword in KeywordExtractor.extract(baseName, limit = 4)) {
                if (taken.add(keyword)) db.addTag(image.id, keyword, TagSource.FILE_NAME)
            }
        }
    }
}
