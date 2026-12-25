package com.monoplayer.data

import com.monoplayer.domain.TextTools
import com.monoplayer.domain.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class FoundLyrics(
    val synced: String? = null,
    val plain: String? = null,
    val instrumental: Boolean = false
) {
    val isEmpty get() = synced == null && plain == null && !instrumental
}

/**
 * Тексты: LRCLIB (lrclib.net). Обложки: MusicBrainz + Cover Art Archive.
 * Оба сервиса бесплатны и не требуют ключей.
 * Сетевые сбои бросают IOException, "не найдено" возвращается как пустой результат.
 */
class OnlineLibrary {

    private val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    // MusicBrainz разрешает не более одного запроса в секунду.
    private val musicBrainzLock = Mutex()

    private fun get(url: HttpUrl): ByteArray? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MonoPlayer/1.1 (https://github.com/DonaldHelpers/-_-)")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return response.body.bytes()
        }
    }

    suspend fun lyrics(track: Track): FoundLyrics = withContext(Dispatchers.IO) {
        val seconds = track.durationMs / 1000
        val title = TextTools.cleanTitle(track.title)

        if (track.hasArtist && seconds > 0) {
            val exact = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", title)
                .addQueryParameter("artist_name", track.artist)
                .addQueryParameter("duration", seconds.toString())
                .build()
            get(exact)?.let { body ->
                val found = toLyrics(JSONObject(String(body)), timingFits = true)
                if (!found.isEmpty) return@withContext found
            }
        }

        val search = "https://lrclib.net/api/search".toHttpUrl().newBuilder().apply {
            if (track.hasArtist) {
                addQueryParameter("track_name", title)
                addQueryParameter("artist_name", track.artist)
            } else {
                addQueryParameter("q", title)
            }
        }.build()
        val array = JSONArray(String(get(search) ?: return@withContext FoundLyrics()))

        val candidates = List(array.length()) { array.getJSONObject(it) }.filter {
            TextTools.similar(it.optString("trackName"), title) &&
                (!track.hasArtist || TextTools.similar(it.optString("artistName"), track.artist))
        }
        fun fits(item: JSONObject) = seconds > 0 && abs(item.optDouble("duration") - seconds) <= 3

        // Без исполнителя доверяем только совпадению по длительности.
        val usable = if (track.hasArtist) candidates else candidates.filter(::fits)
        val best = usable.firstOrNull { fits(it) && it.text("syncedLyrics") != null }
            ?: usable.firstOrNull(::fits)
            ?: usable.firstOrNull()
            ?: return@withContext FoundLyrics()

        toLyrics(best, timingFits = fits(best))
    }

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else optString(key).ifBlank { null }

    private fun toLyrics(item: JSONObject, timingFits: Boolean): FoundLyrics {
        val synced = item.text("syncedLyrics")
        // Тайминги от записи другой длины разъехались бы, поэтому берём только слова.
        val plain = item.text("plainLyrics")
            ?: synced?.let { lrc -> TextTools.parseLrc(lrc).joinToString("\n") { it.text } }
        return FoundLyrics(
            synced = synced.takeIf { timingFits },
            plain = plain,
            instrumental = item.optBoolean("instrumental")
        )
    }

    suspend fun cover(track: Track): ByteArray? = withContext(Dispatchers.IO) {
        if (!track.hasArtist) return@withContext null
        fun quote(value: String) = "\"" + value.replace("\\", " ").replace("\"", " ") + "\""
        val title = TextTools.cleanTitle(track.title)

        val url = "https://musicbrainz.org/ws/2/recording".toHttpUrl().newBuilder()
            .addQueryParameter("query", "recording:${quote(title)} AND artist:${quote(track.artist)} AND status:official")
            .addQueryParameter("limit", "100")
            .addQueryParameter("fmt", "json")
            .build()
        val body = musicBrainzLock.withLock {
            delay(1100)
            get(url)
        } ?: return@withContext null

        val recordings = JSONObject(String(body)).optJSONArray("recordings") ?: return@withContext null
        // id релиз-группы -> ключ сортировки "ранг + дата выхода".
        val groups = mutableMapOf<String, String>()
        for (i in 0 until recordings.length()) {
            val recording = recordings.getJSONObject(i)
            if (recording.optInt("score") < 90) continue
            if (!TextTools.similar(recording.optString("title"), title)) continue
            val releases = recording.optJSONArray("releases") ?: continue
            for (j in 0 until releases.length()) {
                val release = releases.getJSONObject(j)
                val group = release.optJSONObject("release-group") ?: continue
                // Сначала оригинальные альбомы и синглы, сборники в конце.
                val rank = when {
                    track.album != null && TextTools.similar(release.optString("title"), track.album) -> 0
                    group.has("secondary-types") -> 3
                    group.optString("primary-type") == "Album" -> 1
                    else -> 2
                }
                val id = group.optString("id")
                val key = "$rank ${release.optString("date").ifEmpty { "9999" }}"
                groups[id] = minOf(key, groups[id] ?: key)
            }
        }

        groups.entries.sortedBy { it.value }.take(8).firstNotNullOfOrNull { (id, _) ->
            // Сбой на одной картинке не должен отменять остальные варианты.
            try {
                get("https://coverartarchive.org/release-group/$id/front-500".toHttpUrl())
            } catch (_: IOException) {
                null
            }
        }
    }
}
