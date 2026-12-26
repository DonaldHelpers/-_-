package com.monoplayer.link

import android.net.Uri
import java.net.Inet4Address
import java.net.NetworkInterface

const val PROTOCOL = 1
/** Порт ТВ: на нём телефон подключается к WebSocket. */
const val TV_PORT = 8765
/** Порт телефона: с него ТВ берёт аудио и обложки. */
const val PHONE_PORT = 8766

/** Данные из QR-кода, который показывает ТВ. */
data class TvPairing(val ip: String, val port: Int, val token: String) {
    companion object {
        /** Ожидается вид: monoplayer://pair?v=1&ip=192.168.1.20&port=8765&token=... */
        fun parse(text: String): TvPairing? {
            val uri = runCatching { Uri.parse(text) }.getOrNull() ?: return null
            if (uri.scheme != "monoplayer" || uri.host != "pair") return null
            if (uri.getQueryParameter("v") != PROTOCOL.toString()) return null
            val ip = uri.getQueryParameter("ip")?.takeIf { it != "0.0.0.0" } ?: return null
            val port = uri.getQueryParameter("port")?.toIntOrNull() ?: return null
            val token = uri.getQueryParameter("token")?.takeIf { it.length >= 16 } ?: return null
            return TvPairing(ip, port, token)
        }
    }
}

/** IPv4-адрес телефона в локальной сети Wi-Fi. */
fun localAddress(): String? =
    NetworkInterface.getNetworkInterfaces()?.let { java.util.Collections.list(it) }.orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { java.util.Collections.list(it.inetAddresses) }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }
        ?.hostAddress
