package com.monoplayer.data

import android.content.Context
import android.util.AtomicFile
import com.monoplayer.domain.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Список треков и настройки, переживающие перезапуск приложения. */
class LibraryStore(context: Context) {

    private val file = AtomicFile(File(context.filesDir, "library.json"))
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var onlineSearch: Boolean
        get() = prefs.getBoolean("online", true)
        set(value) = prefs.edit().putBoolean("online", value).apply()

    fun load(): List<Track> = runCatching {
        val array = JSONArray(String(file.readFully()))
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            Track(
                id = item.getString("id"),
                title = item.getString("title"),
                artist = item.getString("artist"),
                audioUrl = item.getString("audioUrl"),
                album = item.optString("album").ifEmpty { null },
                durationMs = item.optLong("durationMs"),
                artworkUrl = item.optString("artworkUrl").ifEmpty { null },
                accent = if (item.has("accent")) item.getInt("accent") else null,
                isFavorite = item.optBoolean("favorite")
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun save(tracks: List<Track>) {
        val array = JSONArray()
        tracks.forEach {
            array.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("artist", it.artist)
                    .put("audioUrl", it.audioUrl)
                    .put("album", it.album)
                    .put("durationMs", it.durationMs)
                    .put("artworkUrl", it.artworkUrl)
                    .put("accent", it.accent)
                    .put("favorite", it.isFavorite)
            )
        }
        val stream = file.startWrite()
        try {
            stream.write(array.toString().toByteArray())
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
        }
    }
}
