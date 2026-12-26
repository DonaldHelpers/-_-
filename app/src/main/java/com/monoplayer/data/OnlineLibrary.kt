package com.monoplayer.data

import com.monoplayer.domain.TextTools
import com.monoplayer.domain.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
 * Тексты: LRCLIB (lrclib.net) и NetEase (music.163.com). Обложки: MusicBrainz + Cover Art Archive.
 * Оба сервиса бесплатны и не требуют ключей.
 * Сетевые сбои бросают IOException, "не найдено" возвращается как пустой результат.
 */
class OnlineLibrary {

    private val client = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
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

    private class Candidate(
        val artist: String,
        val title: String,
        val seconds: Double,
        val lyrics: FoundLyrics
    )

    /**
     * Ищет в LRCLIB и NetEase. Берёт только песню с тем же названием и исполнителем.
     * IOException, если ничего не нашлось и при этом какой-то источник не ответил.
     */
    suspend fun lyrics(track: Track): FoundLyrics = withContext(Dispatchers.IO) {
        val seconds = track.durationMs / 1000
        val (artist, title) = names(track)
        // Имена файлов бывают вида "Название - Исполнитель".
        val variants = buildList {
            add(artist to title)
            if (!track.hasArtist && artist != null) add(title to artist)
        }
        var failure: IOException? = null
        var fallback: FoundLyrics? = null

        for ((who, song) in variants) {
            fun gap(item: Candidate) = abs(item.seconds - seconds)
            fun matching(items: List<Candidate>) = items.filter {
                TextTools.sameTitle(it.title, song) &&
                    if (who != null) TextTools.similar(it.artist, who) else seconds > 0 && gap(it) <= 2
            }
            fun timed(items: List<Candidate>) = items
                .filter { it.lyrics.synced != null && seconds > 0 && gap(it) <= 4 }
                .minByOrNull(::gap)

            // Два запроса LRCLIB идут одновременно.
            val lrclib = coroutineScope {
                val byFields = async {
                    attempt {
                        if (who == null) emptyList()
                        else lrclib("track_name" to song, "artist_name" to who)
                    }
                }
                val byText = async { attempt { lrclib("q" to listOfNotNull(who, song).joinToString(" ")) } }
                listOf(byFields.await(), byText.await())
            }
            lrclib.forEach { result -> result.exceptionOrNull()?.let { failure = it as IOException } }
            val first = matching(lrclib.flatMap { it.getOrDefault(emptyList()) })
            timed(first)?.let { return@withContext it.lyrics }

            val netease = attempt { netease(who, song, seconds) }
            netease.exceptionOrNull()?.let { failure = it as IOException }
            val second = matching(netease.getOrDefault(emptyList()))
            timed(second)?.let { return@withContext it.lyrics }

            val all = first + second
            // Тайминги другой версии годятся, только если длина отличается немного.
            val near = all.filter { it.lyrics.synced != null && gap(it) <= 20 }.minByOrNull(::gap)
            val plain = all.firstOrNull { it.lyrics.plain != null }
            val instrumental = all.firstOrNull { it.lyrics.instrumental && gap(it) <= 4 }
            val best = near?.lyrics?.copy(otherVersion = true)
                ?: plain?.lyrics?.copy(synced = null)
                ?: instrumental?.lyrics
            if (best != null) {
                fallback = best
                break
            }
        }

        fallback ?: failure?.let { throw it } ?: FoundLyrics()
    }

    /** Один повтор при сетевом сбое. */
    private suspend fun <T> attempt(block: () -> T): Result<T> {
        repeat(2) { number ->
            try {
                return Result.success(block())
            } catch (error: IOException) {
                if (number == 1) return Result.failure(error)
                delay(600)
            } catch (_: JSONException) {
                return Result.failure(IOException("Неожиданный ответ"))
            }
        }
        error("unreachable")
    }

    private fun lrclib(vararg parameters: Pair<String, String>): List<Candidate> {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder().apply {
            parameters.forEach { addQueryParameter(it.first, it.second) }
        }.build()
        val array = JSONArray(String(get(url) ?: return emptyList()))
        return List(array.length()) { array.getJSONObject(it) }.map { item ->
            val synced = item.text("syncedLyrics")
            val plain = item.text("plainLyrics")
                ?: synced?.let { lrc -> TextTools.parseLrc(lrc).joinToString("\n") { it.text } }
            Candidate(
                item.optString("artistName"),
                item.optString("trackName"),
                item.optDouble("duration", 0.0),
                FoundLyrics(synced, plain, item.optBoolean("instrumental"))
            )
        }
    }

    /** Второй источник таймингов. */
    private fun netease(artist: String?, title: String, seconds: Long): List<Candidate> {
        val url = "https://music.163.com/api/search/get".toHttpUrl().newBuilder()
            .addQueryParameter("s", listOfNotNull(artist, title).joinToString(" "))
            .addQueryParameter("type", "1")
            .addQueryParameter("limit", "10")
            .build()
        val songs = JSONObject(String(get(url) ?: return emptyList()))
            .optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()

        return List(songs.length()) { songs.getJSONObject(it) }
            .filter { song ->
                TextTools.sameTitle(song.optString("name"), title) &&
                    (artist != null || abs(song.optLong("duration") / 1000 - seconds) <= 2)
            }
            .sortedBy { abs(it.optLong("duration") / 1000 - seconds) }
            .take(3)
            .mapNotNull { song ->
                val artists = song.optJSONArray("artists") ?: return@mapNotNull null
                val name = List(artists.length()) { artists.getJSONObject(it).optString("name") }
                    .joinToString(" & ")
                if (artist != null && !TextTools.similar(name, artist)) return@mapNotNull null
                val lyricUrl = "https://music.163.com/api/song/lyric".toHttpUrl().newBuilder()
                    .addQueryParameter("id", song.optLong("id").toString())
                    .addQueryParameter("lv", "1")
                    .build()
                val lrc = JSONObject(String(get(lyricUrl) ?: return@mapNotNull null))
                    .optJSONObject("lrc")?.optString("lyric").orEmpty()
                val cleaned = TextTools.stripCredits(lrc)
                val lines = TextTools.parseLrc(cleaned).filter { it.text.isNotBlank() }
                val text = if (lines.isNotEmpty()) lines.joinToString("\n") { it.text }
                else cleaned.trim().takeIf { it.isNotEmpty() && !it.startsWith("[") }
                Candidate(
                    name,
                    song.optString("name"),
                    song.optLong("duration") / 1000.0,
                    FoundLyrics(synced = cleaned.takeIf { lines.size > 3 }, plain = text)
                )
            }
    }

    private fun names(track: Track) =
        TextTools.searchNames(track.artist.takeIf { track.hasArtist }, track.title)

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else optString(key).ifBlank { null }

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
