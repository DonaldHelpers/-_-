package com.monoplayer.link

import android.content.Context
import android.net.Uri
import com.monoplayer.data.LibraryStore
import com.monoplayer.data.cacheName
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.io.File

/**
 * Отдаёт ТВ файлы треков и обложки. Ключ трека — короткий хэш (cacheName),
 * токен из QR-кода не даёт посторонним скачивать библиотеку.
 */
class PhoneServer(private val context: Context, private val token: String) {

    private var server: EmbeddedServer<*, *>? = null

    fun start() {
        server = embeddedServer(CIO, port = PHONE_PORT, host = "0.0.0.0") {
            install(PartialContent)
            routing {
                get("/stream/{key}") {
                    if (call.request.queryParameters["t"] != token) return@get call.respond(HttpStatusCode.Forbidden)
                    val file = trackFile(call.parameters["key"].orEmpty(), cover = false)
                        ?: return@get call.respond(HttpStatusCode.NotFound)
                    call.respondFile(file)
                }
                get("/cover/{key}") {
                    if (call.request.queryParameters["t"] != token) return@get call.respond(HttpStatusCode.Forbidden)
                    val file = trackFile(call.parameters["key"].orEmpty(), cover = true)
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

    private fun trackFile(key: String, cover: Boolean): File? {
        val track = LibraryStore(context).load().firstOrNull { cacheName(it.id) == key } ?: return null
        val url = (if (cover) track.artworkUrl else track.audioUrl)?.substringBefore('?') ?: return null
        val path = Uri.parse(url).path ?: return null
        return File(path).takeIf { it.isFile }
    }
}
