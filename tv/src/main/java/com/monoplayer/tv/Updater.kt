package com.monoplayer.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Update(val version: Int, val apkUrl: String)

/** Берёт APK для ТВ из последнего релиза и запускает установку. Методы check и download сетевые. */
class Updater(private val context: Context) {

    private val folder = File(context.cacheDir, "updates")

    fun check(): Update? {
        val json = JSONObject(open(BuildConfig.UPDATE_URL).inputStream.bufferedReader().use { it.readText() })
        val version = json.getString("tag_name").removePrefix("v").toIntOrNull() ?: return null
        if (version <= BuildConfig.VERSION_CODE) return null
        val assets = json.getJSONArray("assets")
        return (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .firstOrNull { it.getString("name") == APK_NAME }
            ?.let { Update(version, it.getString("browser_download_url")) }
    }

    fun download(update: Update, onPercent: (Int) -> Unit): File {
        folder.mkdirs()
        val target = File(folder, "MonoPlayerTV-${update.version}.apk")
        if (target.exists()) return target
        folder.listFiles()?.forEach { it.delete() }
        val partial = File(folder, "download.part")
        val connection = open(update.apkUrl)
        val total = connection.contentLengthLong
        var done = 0L
        var shown = 0
        connection.inputStream.use { input ->
            partial.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    done += count
                    val percent = if (total > 0) (done * 100 / total).toInt() else 0
                    if (percent != shown) {
                        shown = percent
                        onPercent(percent)
                    }
                }
            }
        }
        if (total > 0 && done != total) throw IOException("Файл скачан не полностью")
        if (!partial.renameTo(target)) throw IOException("Не удалось сохранить файл")
        return target
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** На некоторых ТВ такого экрана настроек нет, тогда возвращаем false. */
    fun askPermission(): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess

    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun open(address: String): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "MonoPlayerTV")
        if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
        return connection
    }

    private companion object {
        const val APK_NAME = "MonoPlayerTV.apk"
    }
}
