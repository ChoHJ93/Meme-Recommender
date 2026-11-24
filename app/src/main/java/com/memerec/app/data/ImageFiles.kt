package com.memerec.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import com.memerec.matching.ImageHash
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

object ImageFiles {

    val supportedMimes = setOf("image/jpeg", "image/png", "image/webp", "image/gif")

    fun extensionFor(mime: String) = when (mime) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "jpg"
    }

    fun imagesDir(context: Context) = File(context.filesDir, "images").apply { mkdirs() }
    fun thumbsDir(context: Context) = File(context.filesDir, "thumbs").apply { mkdirs() }
    fun sendDir(context: Context) = File(context.cacheDir, "send").apply { mkdirs() }

    /** Opens the original: the app's own copy when there is one, the user's file otherwise. */
    fun open(context: Context, image: ImageRow): InputStream {
        image.localPath?.let { return File(it).inputStream() }
        return context.contentResolver.openInputStream(Uri.parse(image.uri))
            ?: throw java.io.FileNotFoundException(image.uri)
    }

    /** Decodes a still frame no larger than [maxSide] on its longer side (first frame for GIF / animated WebP). */
    fun decode(context: Context, image: ImageRow, maxSide: Int): Bitmap {
        val source = image.localPath?.let { ImageDecoder.createSource(File(it)) }
            ?: ImageDecoder.createSource(context.contentResolver, Uri.parse(image.uri))
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longer = maxOf(info.size.width, info.size.height)
            if (longer > maxSide) {
                val scale = maxSide.toFloat() / longer
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
        }
    }

    /** Width and height of the original in pixels, read from the file header only. Null if it cannot be read. */
    fun dimensions(context: Context, image: ImageRow): Pair<Int, Int>? = runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(context, image).use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
    }.getOrNull()

    fun writeThumb(context: Context, image: ImageRow): String {
        val bitmap = decode(context, image, 320)
        val file = File(thumbsDir(context), "${image.id}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
        return file.absolutePath
    }

    /** Fingerprint for finding look-alike images, taken from the thumbnail. Null if it cannot be read. */
    fun perceptualHash(thumbPath: String): String? {
        val thumb = BitmapFactory.decodeFile(thumbPath) ?: return null
        val w = thumb.width
        val h = thumb.height
        val pixels = IntArray(w * h)
        thumb.getPixels(pixels, 0, w, 0, 0, w, h)
        thumb.recycle()
        // Average the brightness of each cell of a WIDTH x HEIGHT grid. Averaging whole cells (rather than
        // sampling a few pixels) keeps the result stable across resolutions and re-compression.
        val sums = LongArray(ImageHash.WIDTH * ImageHash.HEIGHT)
        val counts = IntArray(sums.size)
        for (y in 0 until h) {
            val cy = y * ImageHash.HEIGHT / h
            for (x in 0 until w) {
                val p = pixels[y * w + x]
                val cell = cy * ImageHash.WIDTH + x * ImageHash.WIDTH / w
                sums[cell] += (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                counts[cell]++
            }
        }
        val gray = IntArray(sums.size) { if (counts[it] == 0) 0 else (sums[it] / counts[it]).toInt() }
        return ImageHash.differenceHash(gray)
    }

    /** Copies [input] to [target] (when given) and returns the SHA-256 of the content. */
    fun copyAndHash(input: InputStream, target: File?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        val out = target?.let { FileOutputStream(it) }
        try {
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                out?.write(buffer, 0, n)
            }
        } finally {
            out?.close()
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
