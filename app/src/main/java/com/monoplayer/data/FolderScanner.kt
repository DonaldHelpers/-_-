package com.monoplayer.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

data class FoundAudio(val uri: Uri, val lrc: Uri?)

/** Обходит выбранную папку с подпапками; рядом с музыкой ищет одноимённые .lrc. */
class FolderScanner(private val context: Context) {

    fun scan(tree: Uri): List<FoundAudio> {
        val audio = mutableListOf<Triple<Uri, String, String>>()
        val lyrics = mutableMapOf<Pair<String, String>, Uri>()
        val byName = mutableMapOf<String, Uri>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE
        )

        while (folders.isNotEmpty()) {
            val folder = folders.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder)
            runCatching {
                context.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val name = cursor.getString(1) ?: continue
                        val type = cursor.getString(2).orEmpty()
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        val base = name.substringBeforeLast('.').lowercase()
                        when {
                            type == Document.MIME_TYPE_DIR -> folders.add(id)
                            name.endsWith(".lrc", ignoreCase = true) -> {
                                lyrics[folder to base] = uri
                                byName[base] = uri
                            }
                            type.startsWith("audio/") -> audio.add(Triple(uri, folder, base))
                        }
                    }
                }
            }
        }

        return audio.map { (uri, folder, base) -> FoundAudio(uri, lyrics[folder to base] ?: byName[base]) }
    }
}
