package com.monoplayer.tv

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

@Composable
fun TvApp(model: TvModel) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (model.phone == null) PairingScreen(model) else PlayerScreen(model)
    }
}

@Composable
private fun PairingScreen(model: TvModel) {
    val qr = remember(model.pairingText) { qrBitmap(model.pairingText, 640) }
    Row(
        Modifier.fillMaxSize().padding(64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(64.dp)
    ) {
        Image(
            bitmap = qr.asImageBitmap(),
            contentDescription = "QR-код для подключения",
            modifier = Modifier.size(360.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(16.dp)
        )
        Column {
            Text("Подключи телефон", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(16.dp))
            Text(
                "Открой Mono Player на телефоне, в меню выбери «Подключить ТВ» и наведи камеру на QR-код.",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(24.dp))
            Text(
                "Адрес ТВ: ${model.ip ?: "нет Wi-Fi"}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PlayerScreen(model: TvModel) {
    val track = model.track
    val duration = model.player.duration.takeIf { it > 0 } ?: model.durationMs
    Row(
        Modifier.fillMaxSize().padding(48.dp),
        horizontalArrangement = Arrangement.spacedBy(48.dp)
    ) {
        Cover(track?.key, model.phone?.ip, model.phone?.port, model.token, Modifier.size(360.dp).clip(RoundedCornerShape(24.dp)))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(
                track?.title.orEmpty(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track?.artist.orEmpty(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(24.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LyricsView(model)
            }
            LinearProgressIndicator(
                progress = { if (duration > 0) (model.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(6.dp)
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = { model.command("prev") }) { Text("Назад") }
                Button(onClick = { model.command(if (model.playing) "pause" else "play") }) {
                    Text(if (model.playing) "Пауза" else "Играть")
                }
                Button(onClick = { model.command("next") }) { Text("Далее") }
            }
        }
    }
}

@Composable
private fun LyricsView(model: TvModel) {
    when (val lyrics = model.lyrics) {
        is Lyrics.Synced -> {
            val position = model.positionMs
            val active = lyrics.lines.indexOfLast { it.timeMs <= position }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                val from = (active - 1).coerceAtLeast(0)
                val to = (active + 2).coerceAtMost(lyrics.lines.size)
                for (i in from until to) {
                    val current = i == active
                    Text(
                        lyrics.lines[i].text.ifEmpty { "♪" },
                        style = if (current) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineSmall,
                        fontWeight = if (current) FontWeight.Black else FontWeight.Normal,
                        color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }
        is Lyrics.Plain -> Text(
            lyrics.text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        )
        Lyrics.None -> Text(
            "Текст не найден",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Обложка с телефона; пока грузится, видна тёмная плашка. */
@Composable
private fun Cover(key: String?, ip: String?, port: Int?, token: String, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, key, ip) {
        value = if (key == null || ip == null || port == null) null else withContext(Dispatchers.IO) {
            val encoded = java.net.URLEncoder.encode(key, "UTF-8")
            runCatching {
                URL("http://$ip:$port/cover/$encoded?t=$token").openStream().use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.asImageBitmap()
        }
    }
    Box(modifier.background(Color(0xFF1C1C1E)), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
