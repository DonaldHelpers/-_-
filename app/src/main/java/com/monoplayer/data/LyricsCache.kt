package com.monoplayer.data

import android.content.Context
import org.json.JSONObject
import java.io.File

class LyricsCache(context: Context) {

    private val folder = File(context.filesDir, "lyrics4").apply { mkdirs() }

    private fun file(trackId: String) = File(folder, cacheName(trackId) + ".json")

    // Из прошлой версии переносим только то, что пользователь добавил сам:
    // автоматически найденные тексты могли быть от другой песни.
    private val previous = File(context.filesDir, "lyrics3")

    fun read(trackId: String): FoundLyrics? =
        parse(file(trackId))
            ?: parse(File(previous, cacheName(trackId) + ".json"))
                ?.takeIf { it.synced != null && it.plain == null }

    private fun parse(source: File): FoundLyrics? = runCatching {
        val json = JSONObject(source.readText())
        FoundLyrics(
            synced = json.optString("synced").ifEmpty { null },
            plain = json.optString("plain").ifEmpty { null },
            instrumental = json.optBoolean("instrumental"),
            offsetMs = json.optLong("offset"),
            otherVersion = json.optBoolean("other")
        )
    }.getOrNull()

    fun write(trackId: String, lyrics: FoundLyrics) {
        runCatching {
            file(trackId).writeText(
                JSONObject()
                    .put("synced", lyrics.synced)
                    .put("plain", lyrics.plain)
                    .put("instrumental", lyrics.instrumental)
                    .put("offset", lyrics.offsetMs)
                    .put("other", lyrics.otherVersion)
                    .toString()
            )
        }
    }

    fun delete(trackId: String) {
        file(trackId).delete()
        File(previous, cacheName(trackId) + ".json").delete()
    }
}
