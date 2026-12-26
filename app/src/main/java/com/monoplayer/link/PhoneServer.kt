package com.monoplayer.link

import android.content.Context
import android.net.Uri
import com.monoplayer.data.LibraryStore
import com.monoplayer.data.LyricsCache
import com.monoplayer.data.cacheName
import com.monoplayer.domain.Track
import com.monoplayer.domain.TextTools
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Телефон только отдаёт данные ТВ: список песен, файлы, обложки и текст.
 * Все адреса требуют токен из QR-кода. Управления здесь нет.
 */
class PhoneServer(private val context: Context, private val token: String) {

    private var server: EmbeddedServer<*, *>? = null

    fun start() {
        stop()
        server = embeddedServer(CIO, port = PHONE_PORT, host = "0.0.0.0") {
            install(PartialContent)
            routing {
                get("/library") {
                    if (!allowed(call)) return@get call.respond(HttpStatusCode.Forbidden)
                    val array = JSONArray()
                    LibraryStore(context).load().forEach {
                        array.put(
                            JSONObject()
                                .put("key", cacheName(it.id))
                                .put("title", it.title)
                                .put("artist", it.artist)
                                .put("durationMs", it.durationMs)
                        )
                    }
                    call.respondText(array.toString(), ContentType.Application.Json)
                }
                get("/lyrics/{key}") {
                    if (!allowed(call)) return@get call.respond(HttpStatusCode.Forbidden)
                    val track = track(call.parameters["key"].orEmpty())
                        ?: return@get call.respond(HttpStatusCode.NotFound)
                    call.respondText(lyricsJson(track).toString(), ContentType.Application.Json)
                }
                get("/stream/{key}") {
                    if (!allowed(call)) return@get call.respond(HttpStatusCode.Forbidden)
                    val file = file(call.parameters["key"].orEmpty(), cover = false)
                        ?: return@get call.respond(HttpStatusCode.NotFound)
                    call.respondFile(file)
                }
                get("/cover/{key}") {
                    if (!allowed(call)) return@get call.respond(HttpStatusCode.Forbidden)
                    val file = file(call.parameters["key"].orEmpty(), cover = true)
                        ?: return@get call.respond(HttpStatusCode.NotFound)
                    call.respondFile(file)
                }
            }
        }.start(wait = false)
    }

    fun stop() {
        server?.stop(0, 500)
        server = null
    }

    private fun allowed(call: ApplicationCall): Boolean = call.request.queryParameters["t"] == token

    private fun track(key: String): Track? =
        LibraryStore(context).load().firstOrNull { cacheName(it.id) == key }

    private fun file(key: String, cover: Boolean): File? {
        val track = track(key) ?: return null
        val url = (if (cover) track.artworkUrl else track.audioUrl)?.substringBefore('?') ?: return null
        val path = Uri.parse(url).path ?: return null
        return File(path).takeIf { it.isFile }
    }

    private fun lyricsJson(track: Track): JSONObject {
        val found = LyricsCache(context).read(track.id) ?: return JSONObject().put("kind", "none")
        found.synced?.let { source ->
            val lines = TextTools.shift(TextTools.parseLrc(source), found.offsetMs)
            val array = JSONArray()
            lines.forEach { array.put(JSONObject().put("t", it.timeMs).put("x", it.text)) }
            return JSONObject().put("kind", "synced").put("lines", array)
        }
        found.plain?.let { return JSONObject().put("kind", "plain").put("text", it) }
        return JSONObject().put("kind", "none")
    }
}
