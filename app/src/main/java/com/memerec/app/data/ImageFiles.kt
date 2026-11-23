package com.memerec.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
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

    fun writeThumb(context: Context, image: ImageRow): String {
        val bitmap = decode(context, image, 320)
        val file = File(thumbsDir(context), "${image.id}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
        return file.absolutePath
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
