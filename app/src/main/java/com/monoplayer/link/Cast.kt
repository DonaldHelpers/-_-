package com.monoplayer.link

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Подключение к ТВ: телефон поднимает раздачу и сообщает ТВ свой адрес.
 * После этого телефон молчит: звук играет на ТВ, управление там же.
 */
object Cast {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
    private val main = Handler(Looper.getMainLooper())
    private var player: Player? = null
    private var server: PhoneServer? = null
    private var appContext: Context? = null

    var connected by mutableStateOf(false)
        private set

    fun attach(player: Player) {
        this.player = player
    }

    /** Сервис плеера закрылся. Раздачу для ТВ это не трогает: её держит CastService. */
    fun detach() {
        player = null
    }

    /** Результат приходит в onResult на главном потоке. */
    fun start(context: Context, pairing: TvPairing, onResult: (Boolean) -> Unit) {
        val target = player
        if (target == null) {
            onResult(false)
            return
        }
        stop()
        appContext = context.applicationContext
        val phoneServer = PhoneServer(context.applicationContext, pairing.token)
        Thread {
            val ok = runCatching {
                phoneServer.start()
                val body = JSONObject()
                    .put("token", pairing.token)
                    .put("ip", localAddress() ?: "")
                    .put("port", PHONE_PORT)
                    .put("name", Build.MODEL)
                val request = Request.Builder()
                    .url("http://${pairing.ip}:${pairing.port}/pair")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(request).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            main.post {
                if (ok) {
                    server = phoneServer
                    target.pause()
                    connected = true
                    // Без этого Android заморозит приложение, когда оно свёрнуто, и ТВ перестанет играть.
                    appContext?.let { CastService.start(it) }
                } else {
                    phoneServer.stop()
                }
                onResult(ok)
            }
        }.start()
    }

    fun stop() {
        server?.stop()
        server = null
        appContext?.let { CastService.stop(it) }
        connected = false
    }
}
