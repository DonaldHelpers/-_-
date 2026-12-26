package com.monoplayer.data

import android.content.Context
import android.net.Uri
import java.io.File

/** Собственные копии треков: не зависят от того, что происходит с исходными файлами. */
class TrackFiles(context: Context) {

    private val resolver = context.contentResolver
    private val folder = File(context.filesDir, "music").apply { mkdirs() }

    /** Адрес копии или null, если файл не читается или не хватило места. */
    fun copy(id: String, source: Uri): String? {
        val target = File(folder, cacheName(id))
        val partial = File(folder, cacheName(id) + ".part")
        return try {
            val input = resolver.openInputStream(source) ?: return null
            input.use { from -> partial.outputStream().use { to -> from.copyTo(to) } }
            if (!partial.renameTo(target)) return null
            Uri.fromFile(target).toString()
        } catch (_: Exception) {
            null
        } finally {
            partial.delete()
        }
    }

    fun isOwn(url: String): Boolean = url.startsWith(Uri.fromFile(folder).toString())

    fun delete(id: String) {
        File(folder, cacheName(id)).delete()
    }
}
