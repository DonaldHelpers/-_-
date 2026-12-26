package com.monoplayer.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.monoplayer.BuildConfig
import com.monoplayer.domain.Release
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Проверяет, скачивает и запускает установку новой версии. */
class Updater(private val context: Context) {

    // Без общего лимита на запрос: APK на медленной сети качается долго.
    private val client = OkHttpClient.Builder()
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val folder = File(context.cacheDir, "updates")

    private fun request(url: String) =
        Request.Builder().url(url).header("User-Agent", "MonoPlayer").build()

    /** null, если новее ничего нет; IOException, если проверить не удалось. */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        client.newCall(request(BuildConfig.UPDATE_URL)).execute().use { response ->
            // 404: ещё не было ни одного релиза.
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val json = JSONObject(response.body.string())
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length())
                .map { assets.getJSONObject(it) }
                // В релизе есть и APK для ТВ, нужен именно телефонный.
                .firstOrNull { it.getString("name") == "MonoPlayer.apk" }
                ?.getString("browser_download_url")
            val notes = if (json.isNull("body")) "" else json.getString("body")
            Release.newer(json.getString("tag_name"), apk, notes, BuildConfig.VERSION_CODE)
        }
    }

    suspend fun download(release: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val target = File(folder, "MonoPlayer-${release.version}.apk")
        if (target.exists()) return@withContext target
        folder.listFiles()?.forEach { it.delete() }

        val partial = File(folder, "download.part")
        client.newCall(request(release.apkUrl)).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val total = response.body.contentLength()
            var done = 0L
            var shown = 0
            response.body.byteStream().use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        done += count
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent / 100f)
                        }
                    }
                }
            }
            if (total > 0 && done != total) throw IOException("Файл скачан не полностью")
        }
        if (!partial.renameTo(target)) throw IOException("Не удалось сохранить файл")
        target
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Экран настроек, где пользователь один раз разрешает установку. */
    fun askPermission() {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
