package com.monoplayer.tv

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URL

private val Panel = Color(0xFF17171A)
private val Muted = Color(0xFFB4B4BA)

@Composable
fun TvApp(model: TvModel) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1B1B1F), Color(0xFF060607))))
            .onPreviewKeyEvent { handleRemoteKey(model, it) }
    ) {
        when {
            model.phone == null -> PairingScreen(model)
            model.showPlayer -> PlayerScreen(model)
            else -> LibraryScreen(model)
        }
        ActionBadge(model)
    }
}

/** Кнопки плеера на пульте: пауза, перемотка, следующий и предыдущий трек. */
private fun handleRemoteKey(model: TvModel, event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    return when (event.key) {
        Key.MediaPlayPause -> { model.togglePlay(); true }
        Key.MediaNext -> { model.next(); true }
        Key.MediaPrevious -> { model.previous(); true }
        Key.MediaFastForward -> { model.seekBy(10_000); true }
        Key.MediaRewind -> { model.seekBy(-10_000); true }
        else -> false
    }
}

/** Фокус видно сразу: кнопка или строка растёт, получает рамку и светлую подложку. */
@Composable
private fun Modifier.tvFocus(shape: androidx.compose.ui.graphics.Shape, onClick: () -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "focusScale")
    val border by animateColorAsState(if (focused) Color.White else Color.Transparent, label = "focusBorder")
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent)
        .border(if (focused) 4.dp else 0.dp, border, shape)
        .clickable(onClick = onClick)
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
                style = MaterialTheme.typography.titleLarge,
                color = Muted
            )
            Spacer(Modifier.height(24.dp))
            Text(
                "Адрес ТВ: ${model.ip ?: "нет Wi-Fi"}",
                style = MaterialTheme.typography.bodyLarge,
                color = Muted
            )
            Text(model.status, style = MaterialTheme.typography.bodyLarge, color = Muted)
        }
    }
}

@Composable
private fun LibraryScreen(model: TvModel) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    Row(
        Modifier.fillMaxSize().padding(40.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp)
    ) {
        NowPanel(model, Modifier.width(420.dp).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(
                "Песни · ${model.songs.size}",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black
            )
            Text(model.status, style = MaterialTheme.typography.bodyLarge, color = Muted)
            Spacer(Modifier.height(20.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp)
            ) {
                itemsIndexed(model.songs) { index, song ->
                    val isCurrent = index == model.current
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Panel)
                            .tvFocus(RoundedCornerShape(16.dp)) { model.playFrom(index) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverImage(model.coverUrl(song.key), Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                            Text(
                                song.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                song.artist,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isCurrent) {
                            Text(
                                if (model.playing) "▶" else "❚❚",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPanel(model: TvModel, modifier: Modifier) {
    val song = model.songs.getOrNull(model.current) ?: model.songs.firstOrNull()
    Column(
        modifier.clip(RoundedCornerShape(28.dp)).background(Panel).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CoverImage(model.coverUrl(song?.key), Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)))
        Spacer(Modifier.height(20.dp))
        Text(
            song?.title ?: "Ничего не играет",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            song?.artist.orEmpty(),
            style = MaterialTheme.typography.bodyLarge,
            color = Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.weight(1f))
        if (model.current >= 0) {
            RemoteButton("Открыть плеер", Modifier.fillMaxWidth()) { model.openPlayer() }
        }
    }
}

@Composable
private fun PlayerScreen(model: TvModel) {
    val song = model.songs.getOrNull(model.current)
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    BackHandler { model.closePlayer() }

    Box(Modifier.fillMaxSize()) {
        CoverImage(
            model.coverUrl(song?.key),
            Modifier.fillMaxSize().blur(60.dp).alpha(0.35f)
        )
        Row(
            Modifier.fillMaxSize().padding(56.dp),
            horizontalArrangement = Arrangement.spacedBy(56.dp)
        ) {
            CoverImage(model.coverUrl(song?.key), Modifier.size(400.dp).clip(RoundedCornerShape(28.dp)))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Text(
                    song?.title ?: "",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    song?.artist.orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(24.dp))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LyricsView(model)
                }
                Progress(model.positionMs, model.durationMs)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    RemoteButton("Назад") { model.previous() }
                    RemoteButton(if (model.playing) "Пауза" else "Играть", Modifier.focusRequester(playFocus)) {
                        model.togglePlay()
                    }
                    RemoteButton("Далее") { model.next() }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "OK — выбрать кнопку · ◀ ▶ — между кнопками · Назад — список песен",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted
                )
            }
        }
    }
}

@Composable
private fun RemoteButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .defaultMinSize(minWidth = 200.dp)
            .clip(shape)
            .background(Color(0xFF2A2A2E))
            .tvFocus(shape, onClick)
            .padding(horizontal = 36.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Progress(positionMs: Long, durationMs: Long) {
    Column {
        LinearProgressIndicator(
            progress = { if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(8.dp)
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(format(positionMs), style = MaterialTheme.typography.titleMedium, color = Muted)
            Spacer(Modifier.weight(1f))
            Text(format(durationMs), style = MaterialTheme.typography.titleMedium, color = Muted)
        }
    }
}

private fun format(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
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
                        color = if (current) Color.White else Color.White.copy(alpha = 0.35f),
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
        Lyrics.Loading -> Text("Загружаем текст…", style = MaterialTheme.typography.titleLarge, color = Muted)
        Lyrics.None -> Text("Текст не найден", style = MaterialTheme.typography.titleLarge, color = Muted)
    }
}

@Composable
private fun ActionBadge(model: TvModel) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(model.actionCount) {
        if (model.actionCount > 0) {
            visible = true
            delay(1600)
            visible = false
        }
    }
    Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.TopEnd) {
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(horizontal = 28.dp, vertical = 16.dp)
            ) {
                Text(model.lastAction, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Обложка с телефона; пока грузится или её нет, видна тёмная плашка. */
@Composable
private fun CoverImage(url: String?, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, url) {
        value = if (url == null) null else withContext(Dispatchers.IO) {
            runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }
                .getOrNull()?.asImageBitmap()
        }
    }
    Box(modifier.background(Panel), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
