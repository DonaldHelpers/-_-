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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class FoundLyrics(
    val synced: String? = null,
    val plain: String? = null,
    val instrumental: Boolean = false,
    /** Сдвиг таймингов, подобранный пользователем. */
    val offsetMs: Long = 0L,
    /** Тайминги взяты от записи другой длины. */
    val otherVersion: Boolean = false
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
        val (artist, title) = names(track)
        fun fits(item: JSONObject) = seconds > 0 && abs(item.optDouble("duration") - seconds) <= 4

        var plainOnly: FoundLyrics? = null
        if (artist != null && seconds > 0) {
            val exact = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", title)
                .addQueryParameter("artist_name", artist)
                .addQueryParameter("duration", seconds.toString())
                .build()
            get(exact)?.let { body ->
                val found = toLyrics(JSONObject(String(body)), timingFits = true)
                if (found.synced != null || found.instrumental) return@withContext found
                // Есть только слова: поищем ещё вариант с таймингами.
                if (!found.isEmpty) plainOnly = found
            }
        }

        fun search(vararg parameters: Pair<String, String>): List<JSONObject> {
            val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder().apply {
                parameters.forEach { addQueryParameter(it.first, it.second) }
            }.build()
            val array = JSONArray(String(get(url) ?: return emptyList()))
            return List(array.length()) { array.getJSONObject(it) }.filter {
                TextTools.similar(it.optString("trackName"), title) &&
                    if (artist != null) TextTools.similar(it.optString("artistName"), artist) else fits(it)
            }
        }

        var candidates =
            if (artist != null) search("track_name" to title, "artist_name" to artist)
            else search("q" to title)
        if (candidates.isEmpty() && artist != null) candidates = search("q" to "$artist $title")

        val synced = candidates.firstOrNull { fits(it) && it.text("syncedLyrics") != null }
        if (synced != null) return@withContext toLyrics(synced, timingFits = true)
        // Настоящие тайминги другой версии лучше, чем ничего: их можно подвинуть кнопками.
        val closest = candidates.filter { it.text("syncedLyrics") != null }
            .minByOrNull { abs(it.optDouble("duration") - seconds) }
        if (closest != null) return@withContext toLyrics(closest, timingFits = false)
        plainOnly
            ?: candidates.firstOrNull()?.let { toLyrics(it, timingFits = false) }
            ?: FoundLyrics()
    }

    private fun names(track: Track) =
        TextTools.searchNames(track.artist.takeIf { track.hasArtist }, track.title)

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else optString(key).ifBlank { null }

    private fun toLyrics(item: JSONObject, timingFits: Boolean): FoundLyrics {
        val synced = item.text("syncedLyrics")
        val plain = item.text("plainLyrics")
            ?: synced?.let { lrc -> TextTools.parseLrc(lrc).joinToString("\n") { it.text } }
        return FoundLyrics(
            synced = synced,
            otherVersion = synced != null && !timingFits,
            plain = plain,
            instrumental = item.optBoolean("instrumental")
        )
    }

    /**
     * Пробует источники по очереди: если один недоступен в сети пользователя, сработает другой.
     * IOException означает, что ни один не ответил.
     */
    suspend fun cover(track: Track): ByteArray? = withContext(Dispatchers.IO) {
        val (artist, title) = names(track)
        var answered = false
        var failure: IOException? = null
        val sources = listOf<suspend () -> ByteArray?>(
            { deezerCover(track, artist, title) },
            { itunesCover(track, artist, title) },
            { artist?.let { archiveCover(track, it, title) } }
        )
        for (source in sources) {
            try {
                val found = source()
                answered = true
                if (found != null) return@withContext found
            } catch (error: IOException) {
                failure = error
            } catch (_: JSONException) {
                // Неожиданный ответ: пробуем следующий источник.
            }
        }
        if (!answered) failure?.let { throw it }
        null
    }

    private fun matches(
        track: Track, artist: String?, title: String,
        foundArtist: String, foundTitle: String, foundMs: Long
    ): Boolean {
        if (!TextTools.similar(foundTitle, title)) return false
        // Без исполнителя верим только совпавшей длительности.
        return if (artist != null) TextTools.similar(foundArtist, artist)
        else track.durationMs > 0 && abs(foundMs - track.durationMs) <= 2500
    }

    private fun deezerCover(track: Track, artist: String?, title: String): ByteArray? {
        val url = "https://api.deezer.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", listOfNotNull(artist, title).joinToString(" "))
            .addQueryParameter("limit", "15")
            .build()
        val data = JSONObject(String(get(url) ?: return null)).getJSONArray("data")
        for (i in 0 until data.length()) {
            val item = data.getJSONObject(i)
            val name = item.optJSONObject("artist")?.optString("name").orEmpty()
            if (!matches(track, artist, title, name, item.optString("title"), item.optLong("duration") * 1000)) continue
            val image = item.optJSONObject("album")?.optString("cover_big")?.toHttpUrlOrNull() ?: continue
            return get(image)
        }
        return null
    }

    private fun itunesCover(track: Track, artist: String?, title: String): ByteArray? {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", listOfNotNull(artist, title).joinToString(" "))
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("country", "ru")
            .addQueryParameter("limit", "15")
            .build()
        val results = JSONObject(String(get(url) ?: return null)).getJSONArray("results")
        for (i in 0 until results.length()) {
            val item = results.getJSONObject(i)
            if (!matches(track, artist, title, item.optString("artistName"), item.optString("trackName"), item.optLong("trackTimeMillis"))) continue
            val image = item.optString("artworkUrl100").replace("100x100bb", "600x600bb").toHttpUrlOrNull() ?: continue
            return get(image)
        }
        return null
    }

    private suspend fun archiveCover(track: Track, artist: String, title: String): ByteArray? {
        fun quote(value: String) = "\"" + value.replace("\\", " ").replace("\"", " ") + "\""

        val url = "https://musicbrainz.org/ws/2/recording".toHttpUrl().newBuilder()
            .addQueryParameter("query", "recording:${quote(title)} AND artist:${quote(artist)} AND status:official")
            .addQueryParameter("limit", "100")
            .addQueryParameter("fmt", "json")
            .build()
        val body = musicBrainzLock.withLock {
            delay(1100)
            get(url)
        } ?: return null

        val recordings = JSONObject(String(body)).optJSONArray("recordings") ?: return null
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

        return groups.entries.sortedBy { it.value }.take(8).firstNotNullOfOrNull { (id, _) ->
            // Сбой на одной картинке не должен отменять остальные варианты.
            try {
                get("https://coverartarchive.org/release-group/$id/front-500".toHttpUrl())
            } catch (_: IOException) {
                null
            }
        }
    }
}
