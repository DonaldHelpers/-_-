package com.monoplayer.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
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

private val Panel = Color(0xFF121212)
private val Muted = Color(0xFF9A9A9A)

/** Обложки уменьшаем при декодировании и держим в небольшом кэше, чтобы не переполнить память ТВ. */
private object Covers {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun load(url: String, maxPx: Int): Bitmap? {
        val cacheKey = "$url#$maxPx"
        cache.get(cacheKey)?.let { return it }
        val bytes = runCatching { URL(url).openStream().use { it.readBytes() } }.getOrNull() ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        cache.put(cacheKey, bitmap)
        return bitmap
    }
}

@Composable
fun TvApp(model: TvModel) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { handleRemoteKey(model, it) }
    ) {
        when {
            model.phone == null -> PairingScreen(model)
            model.showPlayer -> PlayerScreen(model)
            else -> LibraryScreen(model)
        }
        ActionLine(model)
    }
}

/** Кнопки медиапульта: пауза, перемотка, следующий и предыдущий трек. */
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

/** Фокус: белая рамка и чуть светлее подложка, без анимаций. */
@Composable
private fun Modifier.focusable(shape: Shape, onClick: () -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .background(if (focused) Color(0xFF262626) else Color.Transparent)
        .border(if (focused) 2.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
        .clickable(onClick = onClick)
}

@Composable
private fun PairingScreen(model: TvModel) {
    val qr by produceState<Bitmap?>(null, model.pairingText) {
        value = withContext(Dispatchers.Default) { qrBitmap(model.pairingText, 384) }
    }
    Row(
        Modifier.fillMaxSize().padding(64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(64.dp)
    ) {
        Box(Modifier.size(320.dp).background(Color.White), contentAlignment = Alignment.Center) {
            qr?.let { Image(it.asImageBitmap(), "QR-код для подключения", Modifier.fillMaxSize()) }
        }
        Column {
            Text("Подключи телефон", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Text(
                "Открой Mono Player на телефоне, в меню выбери «Подключить ТВ» и наведи камеру на QR-код.",
                style = MaterialTheme.typography.titleLarge,
                color = Muted
            )
            Spacer(Modifier.height(24.dp))
            Text(model.status, style = MaterialTheme.typography.bodyLarge, color = Muted)
            Text("Адрес ТВ: ${model.ip ?: "нет Wi-Fi"}", style = MaterialTheme.typography.bodyLarge, color = Muted)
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
        NowPanel(model, Modifier.width(380.dp).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text("Песни · ${model.songs.size}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(model.status, style = MaterialTheme.typography.bodyLarge, color = Muted)
            Spacer(Modifier.height(20.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 40.dp)
            ) {
                itemsIndexed(model.songs, key = { _, song -> song.key }) { index, song ->
                    val isCurrent = index == model.current
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                            .focusable(shape) { model.playFrom(index) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverImage(model.coverUrl(song.key), 160, Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                            Text(
                                song.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Medium,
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
                            Text(if (model.playing) "▶" else "❚❚", style = MaterialTheme.typography.titleLarge)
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
        modifier.clip(RoundedCornerShape(20.dp)).background(Panel).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CoverImage(model.coverUrl(song?.key), 480, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)))
        Spacer(Modifier.height(20.dp))
        Text(
            song?.title ?: "Ничего не играет",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium,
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
            TextButton(text = "Открыть плеер", modifier = Modifier.fillMaxWidth()) { model.openPlayer() }
        }
    }
}

@Composable
private fun PlayerScreen(model: TvModel) {
    val song = model.songs.getOrNull(model.current)
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    BackHandler { model.closePlayer() }

    Row(
        Modifier.fillMaxSize().padding(56.dp),
        horizontalArrangement = Arrangement.spacedBy(56.dp)
    ) {
        CoverImage(model.coverUrl(song?.key), 600, Modifier.size(400.dp).clip(RoundedCornerShape(20.dp)))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(
                song?.title ?: "",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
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
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(text = "Назад") { model.previous() }
                TextButton(
                    text = if (model.playing) "Пауза" else "Играть",
                    modifier = Modifier.focusRequester(playFocus)
                ) { model.togglePlay() }
                TextButton(text = "Далее") { model.next() }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "OK — выбрать · ◀ ▶ — между кнопками · Назад — список песен",
                style = MaterialTheme.typography.bodyMedium,
                color = Muted
            )
        }
    }
}

@Composable
private fun TextButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .defaultMinSize(minWidth = 180.dp)
            .clip(shape)
            .background(Color(0xFF1E1E1E))
            .focusable(shape, onClick)
            .padding(horizontal = 32.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Progress(positionMs: Long, durationMs: Long) {
    Column {
        LinearProgressIndicator(
            progress = { if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(6.dp)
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
            // Пересобирается только тогда, когда сменилась строка, а не на каждый тик.
            val active by remember(lyrics) {
                derivedStateOf { lyrics.lines.indexOfLast { it.timeMs <= model.positionMs } }
            }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                val from = (active - 1).coerceAtLeast(0)
                val to = (active + 2).coerceAtMost(lyrics.lines.size)
                for (i in from until to) {
                    val current = i == active
                    Text(
                        lyrics.lines[i].text.ifEmpty { "♪" },
                        style = if (current) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineSmall,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                        color = if (current) Color.White else Color.White.copy(alpha = 0.3f),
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

/** Подпись последнего действия: появляется в углу и пропадает через полторы секунды. */
@Composable
private fun ActionLine(model: TvModel) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(model.actionCount) {
        if (model.actionCount > 0) {
            visible = true
            delay(1500)
            visible = false
        }
    }
    if (visible) {
        Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.TopEnd) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1E1E1E))
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(model.lastAction, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

/** Обложка с телефона; пока грузится или её нет, видна тёмная плашка. */
@Composable
private fun CoverImage(url: String?, maxPx: Int, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, url, maxPx) {
        value = if (url == null) null else withContext(Dispatchers.IO) {
            Covers.load(url, maxPx)?.asImageBitmap()
        }
    }
    Box(modifier.background(Panel), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
