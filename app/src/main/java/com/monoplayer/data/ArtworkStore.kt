package com.monoplayer.data

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import java.io.File
import java.security.MessageDigest

fun cacheName(id: String): String =
    MessageDigest.getInstance("SHA-1").digest(id.toByteArray())
        .joinToString("") { "%02x".format(it) }

data class Artwork(val url: String, val accent: Int)

class ArtworkStore(context: Context) {

    private val folder = File(context.filesDir, "artwork").apply { mkdirs() }

    /** Сохраняет картинку; null, если байты не являются изображением. */
    fun save(trackId: String, bytes: ByteArray): Artwork? {
        val options = BitmapFactory.Options().apply { inSampleSize = 16 }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null

        // Средний цвет, где насыщенные пиксели весят больше серых.
        var red = 0f
        var green = 0f
        var blue = 0f
        var total = 0f
        val hsv = FloatArray(3)
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                val pixel = bitmap.getPixel(x, y)
                Color.colorToHSV(pixel, hsv)
                val weight = 0.05f + hsv[1] * hsv[2]
                red += Color.red(pixel) * weight
                green += Color.green(pixel) * weight
                blue += Color.blue(pixel) * weight
                total += weight
            }
        }
        bitmap.recycle()

        val file = File(folder, cacheName(trackId))
        file.writeBytes(bytes)
        return Artwork(
            url = Uri.fromFile(file).toString(),
            accent = Color.rgb((red / total).toInt(), (green / total).toInt(), (blue / total).toInt())
        )
    }

    fun delete(trackId: String) {
        File(folder, cacheName(trackId)).delete()
    }
}
