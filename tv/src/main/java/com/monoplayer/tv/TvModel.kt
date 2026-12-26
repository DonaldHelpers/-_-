package com.monoplayer.tv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import kotlin.math.max

const val PROTOCOL = 1
const val TV_PORT = 8765
const val PHONE_PORT = 8766

enum class Tab(val title: String) { Songs("Песни"), Player("Плеер"), Lyrics("Текст") }

data class PhoneLink(val ip: String, val port: Int, val name: String)

data class Song(val key: String, val title: String, val artist: String, val durationMs: Long)

data class LyricLine(val timeMs: Long, val text: String)

sealed interface Lyrics {
    data object None : Lyrics
    data object Loading : Lyrics
    data class Synced(val lines: List<LyricLine>) : Lyrics
    data class Plain(val text: String) : Lyrics
}

/**
 * ТВ — самостоятельный плеер. Телефон даёт только список песен, файлы, обложки и текст.
 * Токен и адрес телефона сохраняются, поэтому после перезапуска ТВ подключается сам.
 * Фоновое воспроизведение выключено: когда приложение свёрнуто, звук останавливается.
 */
class TvModel(context: Application) : AndroidViewModel(context) {

    private val prefs = context.getSharedPreferences("tv", Application.MODE_PRIVATE)

    val token: String = prefs.getString("token", null) ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }
        .also { prefs.edit().putString("token", it).apply() }
    val ip: String? = localAddress()
    val pairingText: String = "monoplayer://pair?v=$PROTOCOL&ip=${ip ?: "0.0.0.0"}&port=$TV_PORT&token=$token"

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        // Слабому ТВ не нужно держать в памяти много музыки впереди.
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(3_000, 10_000, 1_000, 2_000)
                .build()
        )
        .build()

    var phone by mutableStateOf<PhoneLink?>(null)
        private set
    var songs by mutableStateOf<List<Song>>(emptyList())
        private set
    var status by mutableStateOf("Открой Mono Player на телефоне и подключи ТВ")
        private set
    var current by mutableIntStateOf(-1)
        private set
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var lyrics by mutableStateOf<Lyrics>(Lyrics.None)
        private set
    var tab by mutableStateOf(Tab.Songs)
        private set
    /** Версия на GitHub новее установленной. */
    var update by mutableStateOf<Update?>(null)
        private set
    var updateText by mutableStateOf("")
        private set
    /** Подпись последнего действия с пульта, видна несколько секунд. */
    var lastAction by mutableStateOf("")
        private set
    var actionCount by mutableIntStateOf(0)
        private set

    private val updater = Updater(context)
    private var downloading = false
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lyricCache = mutableMapOf<String, Lyrics>()
    private var server: EmbeddedServer<*, *>? = null
    private var started = false
    private var clock: kotlinx.coroutines.Job? = null

    init {
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                positionMs = newPosition.positionMs
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                current = player.currentMediaItemIndex
                positionMs = 0L
                durationMs = songs.getOrNull(current)?.durationMs ?: 0L
                loadLyrics(songs.getOrNull(current)?.key)
            }
        })
    }

    /** Сервер поднимается в фоне, чтобы первый экран показывался сразу. */
    fun start() {
        if (started) return
        started = true
        main.launch {
            // Порт может ещё освобождаться после прошлого запуска: пробуем несколько раз.
            for (attempt in 1..10) {
                server = withContext(Dispatchers.IO) { runCatching { startServer() }.getOrNull() }
                if (server != null) break
                delay(500)
            }
            if (server == null) status = "Не удалось открыть порт $TV_PORT. Перезапустите приложение."
            reconnectSaved()
        }
    }

    private fun startServer(): EmbeddedServer<*, *> =
        embeddedServer(CIO, port = TV_PORT, host = "0.0.0.0") {
            routing {
                post("/pair") {
                    val body = runCatching { JSONObject(call.receiveText()) }.getOrNull()
                    if (body == null || body.optString("token") != token) {
                        call.respond(HttpStatusCode.Forbidden)
                        return@post
                    }
                    val link = PhoneLink(body.optString("ip"), body.optInt("port", PHONE_PORT), body.optString("name"))
                    call.respond(HttpStatusCode.OK)
                    main.launch { onPaired(link) }
                }
            }
        }.also { it.start(wait = false) }

    /** Звук останавливается, когда приложение свёрнуто. */
    fun pauseForBackground() {
        if (player.isPlaying) player.pause()
    }

    override fun onCleared() {
        main.cancel()
        clock?.cancel()
        server?.stop(0, 200)
        server = null
        player.release()
    }

    fun coverUrl(key: String?): String? {
        val link = phone ?: return null
        return key?.let { phoneUrl(link, "cover/${encode(it)}") }
    }

    fun playFrom(index: Int) {
        val link = phone ?: return
        val list = songs
        if (index !in list.indices) return
        player.setMediaItems(list.map { mediaItem(link, it) }, index, 0L)
        player.prepare()
        player.play()
        tab = Tab.Player
        flash("Играет: ${list[index].title}")
    }

    fun togglePlay() {
        if (player.mediaItemCount == 0) return playFrom(0)
        if (player.isPlaying) {
            player.pause()
            flash("Пауза")
        } else {
            player.play()
            flash("Играть")
        }
    }

    fun next() {
        player.seekToNext()
        flash("Следующий трек")
    }

    fun previous() {
        if (player.currentPosition > 3000) player.seekTo(0) else player.seekToPrevious()
        flash("Предыдущий трек")
    }

    fun seekBy(deltaMs: Long) {
        val target = (player.currentPosition + deltaMs).coerceIn(0L, max(0L, player.duration))
        player.seekTo(target)
        flash(if (deltaMs > 0) "Вперёд ${deltaMs / 1000} с" else "Назад ${-deltaMs / 1000} с")
    }

    fun open(target: Tab) {
        tab = target
    }

    fun checkUpdate() {
        main.launch {
            val found = withContext(Dispatchers.IO) { runCatching { updater.check() }.getOrNull() }
            if (found != null) update = found
        }
    }

    fun installUpdate() {
        val target = update ?: return
        if (downloading) return
        if (!updater.canInstall()) {
            updateText = "Разрешите установку и нажмите ещё раз"
            if (!updater.askPermission()) updateText = "Разрешите установку из этого приложения в настройках ТВ"
            return
        }
        downloading = true
        updateText = "Скачиваем…"
        main.launch {
            val apk = withContext(Dispatchers.IO) {
                runCatching {
                    updater.download(target) { percent -> main.launch { updateText = "Скачиваем $percent%" } }
                }.getOrNull()
            }
            downloading = false
            updateText = if (apk != null && runCatching { updater.install(apk) }.isSuccess) "" else "Не получилось, попробуйте ещё раз"
        }
    }

    private fun flash(text: String) {
        lastAction = text
        actionCount += 1
    }

    private suspend fun reconnectSaved() {
        val ip = prefs.getString("ip", null) ?: return
        val link = PhoneLink(ip, prefs.getInt("port", PHONE_PORT), prefs.getString("name", "") ?: "")
        status = "Подключаем ${link.name.ifEmpty { "телефон" }}…"
        onPaired(link, remember = false)
    }

    private suspend fun onPaired(link: PhoneLink, remember: Boolean = true) {
        status = "Загружаем список песен…"
        val list = withContext(Dispatchers.IO) { runCatching { fetchLibrary(link) }.getOrNull() }
        if (list == null) {
            status = "Не удалось получить песни с телефона. Проверь Wi-Fi и подключи ТВ снова."
            return
        }
        if (remember) {
            prefs.edit().putString("ip", link.ip).putInt("port", link.port).putString("name", link.name).apply()
        }
        phone = link
        songs = list
        status = "Подключено: ${link.name.ifEmpty { "телефон" }} · ${list.size} песен"
    }

    private fun loadLyrics(key: String?) {
        val link = phone ?: return
        if (key == null) return
        lyricCache[key]?.let {
            lyrics = it
            return
        }
        lyrics = Lyrics.Loading
        main.launch {
            // Телефону может понадобиться время, чтобы найти текст онлайн.
            val result = withContext(Dispatchers.IO) {
                runCatching { parseLyrics(JSONObject(read(phoneUrl(link, "lyrics/${encode(key)}"), 40_000))) }
            }
            // Ошибку сети не запоминаем: при следующем открытии трека попробуем снова.
            result.onSuccess { lyricCache[key] = it }
            if (songs.getOrNull(current)?.key == key) lyrics = result.getOrDefault(Lyrics.None)
        }
    }

    /** Позицию обновляем четыре раза в секунду, чтобы строка текста не отставала. */
    fun startClock() {
        if (clock != null) return
        clock = main.launch {
            while (isActive) {
                if (player.isPlaying) positionMs = player.currentPosition
                if (player.duration > 0) durationMs = player.duration
                delay(250)
            }
        }
    }

    private fun mediaItem(link: PhoneLink, song: Song): MediaItem = MediaItem.Builder()
        .setMediaId(song.key)
        .setUri(phoneUrl(link, "stream/${encode(song.key)}"))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).build())
        .build()

    private fun phoneUrl(link: PhoneLink, path: String): String =
        "http://${link.ip}:${link.port}/$path?t=$token"

    private fun fetchLibrary(link: PhoneLink): List<Song> {
        val array = JSONArray(read(phoneUrl(link, "library")))
        return List(array.length()) { i ->
            val item = array.getJSONObject(i)
            Song(item.optString("key"), item.optString("title"), item.optString("artist"), item.optLong("durationMs"))
        }
    }

    private fun parseLyrics(json: JSONObject): Lyrics = when (json.optString("kind")) {
        "synced" -> {
            val lines = mutableListOf<LyricLine>()
            val array = json.optJSONArray("lines")
            for (i in 0 until (array?.length() ?: 0)) {
                val line = array?.optJSONObject(i) ?: continue
                lines += LyricLine(line.optLong("t"), line.optString("x"))
            }
            Lyrics.Synced(lines)
        }
        "plain" -> Lyrics.Plain(json.optString("text"))
        "instrumental" -> Lyrics.Plain("Инструментал")
        else -> Lyrics.None
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

private fun read(address: String, readTimeoutMs: Int = 8000): String {
    val connection = URL(address).openConnection() as HttpURLConnection
    connection.connectTimeout = 5000
    connection.readTimeout = readTimeoutMs
    return connection.inputStream.bufferedReader().use { it.readText() }
}

/** QR-код с белым фоном; строится в фоне, потому что на слабом ТВ это заметно. */
fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { i ->
        if (matrix.get(i % size, i / size)) Color.BLACK else Color.WHITE
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/** IPv4-адрес ТВ в локальной сети. */
fun localAddress(): String? =
    NetworkInterface.getNetworkInterfaces()?.let { java.util.Collections.list(it) }.orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { java.util.Collections.list(it.inetAddresses) }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }
        ?.hostAddress
