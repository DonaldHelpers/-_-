package com.monoplayer.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLEncoder
import java.security.SecureRandom
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

const val PROTOCOL = 1
const val TV_PORT = 8765

data class PhoneLink(val ip: String, val port: Int, val name: String)

data class NowPlaying(val key: String, val title: String, val artist: String)

data class LyricLine(val timeMs: Long, val text: String)

sealed interface Lyrics {
    data object None : Lyrics
    data class Synced(val lines: List<LyricLine>) : Lyrics
    data class Plain(val text: String) : Lyrics
}

/**
 * Сервер на ТВ и плеер. Звук играет ТВ: он тянет файл с телефона по HTTP.
 * Телефон шлёт название, текст и позицию, пульт отправляет команды обратно.
 */
class TvModel(context: Context) {

    val token: String = ByteArray(16).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }
    val ip: String? = localAddress()
    val pairingText: String = "monoplayer://pair?v=$PROTOCOL&ip=${ip ?: "0.0.0.0"}&port=$TV_PORT&token=$token"

    val player: ExoPlayer = ExoPlayer.Builder(context).build()

    var phone by mutableStateOf<PhoneLink?>(null)
        private set
    var track by mutableStateOf<NowPlaying?>(null)
        private set
    var lyrics by mutableStateOf<Lyrics>(Lyrics.None)
        private set
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set

    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var session: DefaultWebSocketServerSession? = null
    private var server: EmbeddedServer<*, *>? = null
    private var loadedKey: String? = null

    fun start() {
        if (server != null) return
        server = embeddedServer(CIO, port = TV_PORT, host = "0.0.0.0") {
            install(WebSockets) {
                pingPeriod = 10.seconds
                timeout = 30.seconds
            }
            routing {
                webSocket("/ws") { link(this) }
            }
        }.start(wait = false)
        // Позиция для экрана обновляется каждые четверть секунды.
        main.launch {
            while (isActive) {
                if (player.isPlaying) positionMs = player.currentPosition
                delay(250)
            }
        }
    }

    fun stop() {
        server?.stop(0, 500)
        server = null
        player.release()
    }

    fun command(action: String, value: Long? = null) {
        val json = JSONObject().put("type", "cmd").put("action", action)
        if (value != null) json.put("value", value)
        sendToPhone(json)
    }

    private suspend fun link(s: DefaultWebSocketServerSession) {
        try {
            for (frame in s.incoming) {
                if (frame !is Frame.Text) continue
                val message = runCatching { JSONObject(frame.readText()) }.getOrNull() ?: continue
                main.launch { handle(message, s) }
            }
        } finally {
            main.launch {
                if (session === s) {
                    session = null
                    phone = null
                    track = null
                    lyrics = Lyrics.None
                    loadedKey = null
                    player.pause()
                    playing = false
                }
            }
        }
    }

    private fun handle(message: JSONObject, s: DefaultWebSocketServerSession) {
        when (message.optString("type")) {
            "hello" -> {
                if (message.optString("token") != token) {
                    main.launch {
                        s.outgoing.send(Frame.Text("""{"type":"rejected"}"""))
                        s.outgoing.close()
                    }
                    return
                }
                session = s
                phone = PhoneLink(
                    message.optString("ip"),
                    message.optInt("port", 8766),
                    message.optString("name")
                )
                sendToPhone(JSONObject().put("type", "welcome").put("name", Build.MODEL))
            }
            "state" -> if (s === session) applyState(message)
            "tick" -> if (s === session) applyTick(message)
        }
    }

    private fun applyState(json: JSONObject) {
        val link = phone ?: return
        val key = json.optString("key")
        track = NowPlaying(key, json.optString("title"), json.optString("artist"))
        durationMs = json.optLong("durationMs")
        lyrics = parseLyrics(json.optJSONObject("lyrics"))
        if (key != loadedKey) {
            loadedKey = key
            player.setMediaItem(MediaItem.fromUri(url(link, "stream", key)))
            player.prepare()
            player.seekTo(json.optLong("positionMs"))
        } else {
            syncPosition(json.optLong("positionMs"))
        }
        setPlaying(json.optBoolean("playing"))
    }

    private fun applyTick(json: JSONObject) {
        if (json.optString("key") != loadedKey) return
        durationMs = json.optLong("durationMs", durationMs)
        syncPosition(json.optLong("positionMs"))
        setPlaying(json.optBoolean("playing"))
    }

    /** Если ТВ отстал от телефона больше чем на полторы секунды, перематываем. */
    private fun syncPosition(position: Long) {
        if (abs(player.currentPosition - position) > 1500) player.seekTo(position)
        positionMs = position
    }

    private fun setPlaying(value: Boolean) {
        if (value && !player.isPlaying) player.play()
        if (!value && player.isPlaying) player.pause()
        playing = value
    }

    private fun sendToPhone(json: JSONObject) {
        val target = session ?: return
        main.launch { target.outgoing.send(Frame.Text(json.toString())) }
    }

    private fun url(link: PhoneLink, kind: String, key: String): String =
        "http://${link.ip}:${link.port}/$kind/${URLEncoder.encode(key, "UTF-8")}?t=$token"

    private fun parseLyrics(json: JSONObject?): Lyrics {
        if (json == null) return Lyrics.None
        return when (json.optString("kind")) {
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
            else -> Lyrics.None
        }
    }
}

/** QR-код с белым фоном для экрана подключения. */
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
