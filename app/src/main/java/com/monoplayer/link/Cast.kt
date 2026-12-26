package com.monoplayer.link

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import com.monoplayer.data.LibraryStore
import com.monoplayer.data.LyricsCache
import com.monoplayer.data.cacheName
import com.monoplayer.domain.TextTools
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Связь с ТВ: телефон подключается к WebSocket ТВ, раздаёт файлы и шлёт состояние. */
object Cast {
    private var player: Player? = null
    private var controller: CastController? = null

    var connected by mutableStateOf(false)
        private set

    /** Вызывается сервисом плеера, когда плеер создан. */
    fun attach(player: Player) {
        this.player = player
    }

    fun detach() {
        stop()
        player = null
    }

    /** Возвращает false, если подключиться не получилось. */
    fun start(context: Context, pairing: TvPairing): Boolean {
        val target = player ?: return false
        stop()
        val started = runCatching {
            CastController(context.applicationContext, target, pairing) { stop() }.also { it.start() }
        }.getOrNull() ?: return false
        controller = started
        connected = true
        return true
    }

    fun stop() {
        val current = controller ?: return
        controller = null
        connected = false
        current.stop()
    }

    fun onPlayerEvents() {
        controller?.onPlayerEvents()
    }
}

private class CastController(
    private val context: Context,
    private val player: Player,
    private val pairing: TvPairing,
    private val onEnded: () -> Unit
) : WebSocketListener() {

    private val main = Handler(Looper.getMainLooper())
    private val server = PhoneServer(context, pairing.token)
    private var socket: WebSocket? = null
    private var ready = false

    private val ticker = object : Runnable {
        override fun run() {
            if (ready) send(tick())
            main.postDelayed(this, 1000)
        }
    }

    fun start() {
        server.start()
        // Звук идёт с ТВ, телефон молчит.
        player.volume = 0f
        val client = OkHttpClient.Builder().pingInterval(10, TimeUnit.SECONDS).build()
        val request = Request.Builder().url("ws://${pairing.ip}:${pairing.port}/ws").build()
        socket = client.newWebSocket(request, this)
        main.post(ticker)
    }

    fun stop() {
        main.removeCallbacks(ticker)
        ready = false
        socket?.close(1000, "bye")
        socket = null
        server.stop()
        player.volume = 1f
    }

    fun onPlayerEvents() {
        if (ready) send(state())
    }

    override fun onOpen(webSocket: WebSocket, response: Response) {
        val hello = JSONObject()
            .put("type", "hello")
            .put("token", pairing.token)
            .put("protocol", PROTOCOL)
            .put("ip", localAddress() ?: "")
            .put("port", PHONE_PORT)
            .put("name", Build.MODEL)
        webSocket.send(hello.toString())
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        main.post {
            when (json.optString("type")) {
                "welcome" -> {
                    ready = true
                    send(state())
                }
                "rejected" -> onEnded()
                "cmd" -> command(json.optString("action"), json.optLong("value", -1L))
            }
        }
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        main.post { onEnded() }
    }

    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
        main.post { onEnded() }
    }

    private fun send(json: JSONObject) {
        socket?.send(json.toString())
    }

    private fun key(): String = cacheName(player.currentMediaItem?.mediaId.orEmpty())

    private fun state(): JSONObject {
        val item = player.currentMediaItem
        val metadata = item?.mediaMetadata
        val id = item?.mediaId.orEmpty()
        return JSONObject()
            .put("type", "state")
            .put("key", key())
            .put("title", metadata?.title?.toString().orEmpty())
            .put("artist", metadata?.artist?.toString().orEmpty())
            .put("durationMs", maxOf(0L, player.duration))
            .put("positionMs", player.currentPosition)
            .put("playing", player.isPlaying)
            .put("lyrics", lyrics(id))
    }

    private fun tick(): JSONObject = JSONObject()
        .put("type", "tick")
        .put("key", key())
        .put("durationMs", maxOf(0L, player.duration))
        .put("positionMs", player.currentPosition)
        .put("playing", player.isPlaying)

    private fun lyrics(id: String): JSONObject {
        val found = LyricsCache(context).read(id) ?: return JSONObject().put("kind", "none")
        found.synced?.let { source ->
            val lines = TextTools.shift(TextTools.parseLrc(source), found.offsetMs)
            val array = JSONArray()
            lines.forEach { array.put(JSONObject().put("t", it.timeMs).put("x", it.text)) }
            return JSONObject().put("kind", "synced").put("lines", array)
        }
        found.plain?.let { return JSONObject().put("kind", "plain").put("text", it) }
        return JSONObject().put("kind", "none")
    }

    private fun command(action: String, value: Long) {
        when (action) {
            "play" -> player.play()
            "pause" -> player.pause()
            "next" -> player.seekToNext()
            "prev" -> player.seekToPrevious()
            "seek" -> if (value >= 0) player.seekTo(value)
        }
    }
}
