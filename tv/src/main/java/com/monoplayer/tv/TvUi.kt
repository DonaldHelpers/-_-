package com.monoplayer.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

// Чисто чёрный фон и белый текст: на этом ТВ тёмно-серые оттенки выглядят блёкло.
private val Panel = Color(0xFF141414)
private val Muted = Color(0xFFBDBDBD)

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
    Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { handleRemoteKey(model, it) }) {
            if (model.phone == null) PairingScreen(model) else MainScreen(model)
            ActionLine(model)
        }
    }
}

/** Кнопки медиапульта: пауза, перемотка, следующий и предыдущий трек. */
private fun handleRemoteKey(model: TvModel, event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    return when (event.key) {
        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { model.togglePlay(); true }
        Key.MediaNext -> { model.next(); true }
        Key.MediaPrevious -> { model.previous(); true }
        Key.MediaFastForward -> { model.seekBy(10_000); true }
        Key.MediaRewind -> { model.seekBy(-10_000); true }
        else -> false
    }
}

/** Всё нажимаемое: в фокусе белая заливка и чёрное содержимое, это видно на любом экране. */
@Composable
private fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    base: Color = Color.Transparent,
    content: @Composable () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Color.White else base)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides if (focused) Color.Black else Color.White) {
            content()
        }
    }
}

/** Ставит фокус, когда элемент уже появился на экране. */
@Composable
private fun InitialFocus(requester: FocusRequester) {
    LaunchedEffect(requester) {
        withFrameNanos { }
        withFrameNanos { }
        runCatching { requester.requestFocus() }
    }
}

@Composable
private fun PairingScreen(model: TvModel) {
    val qr by produceState<Bitmap?>(null, model.pairingText) {
        value = withContext(Dispatchers.Default) { qrBitmap(model.pairingText, 384) }
    }
    Row(
        Modifier.fillMaxSize().padding(56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(48.dp)
    ) {
        Box(Modifier.size(300.dp).background(Color.White), contentAlignment = Alignment.Center) {
            qr?.let { Image(it.asImageBitmap(), "QR-код для подключения", Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f)) {
            Text("Подключи телефон", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Text(
                "Открой Mono Player на телефоне, в меню выбери «Подключить ТВ» и наведи камеру на QR-код.",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(24.dp))
            Text(model.status, style = MaterialTheme.typography.bodyLarge, color = Muted)
            Text("Адрес ТВ: ${model.ip ?: "нет Wi-Fi"}", style = MaterialTheme.typography.bodyLarge, color = Muted)
            Text("Версия ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge, color = Muted)
            Spacer(Modifier.height(16.dp))
            UpdateButton(model)
        }
    }
}

@Composable
private fun UpdateButton(model: TvModel) {
    val update = model.update ?: return
    FocusBox(onClick = { model.installUpdate() }, shape = CircleShape, base = Color(0xFF2A2A2A)) {
        Text(
            model.updateText.ifEmpty { "Обновить до ${update.version}" },
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
        )
    }
}

/** Вкладки сверху, под ними список песен, плеер или текст. */
@Composable
private fun MainScreen(model: TvModel) {
    BackHandler(enabled = model.tab != Tab.Songs) { model.open(Tab.Songs) }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Tab.entries.forEach { tab -> TabButton(tab.title, selected = model.tab == tab) { model.open(tab) } }
            Spacer(Modifier.weight(1f))
            if (model.update != null) {
                UpdateButton(model)
            } else {
                Text(model.status, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 1)
            }
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (model.tab) {
                Tab.Songs -> SongList(model)
                Tab.Player -> PlayerTab(model)
                Tab.Lyrics -> LyricsTab(model)
            }
        }
    }
}

@Composable
private fun TabButton(text: String, selected: Boolean, onClick: () -> Unit) {
    FocusBox(onClick = onClick, shape = CircleShape, base = if (selected) Color(0xFF333333) else Color.Transparent) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun SongList(model: TvModel) {
    val start = model.current.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 2).coerceAtLeast(0))
    val focus = remember { FocusRequester() }
    InitialFocus(focus)

    if (model.songs.isEmpty()) {
        Text("На телефоне нет песен", style = MaterialTheme.typography.titleLarge, color = Muted)
        return
    }
    LazyColumn(
        state = state,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        itemsIndexed(model.songs, key = { _, song -> song.key }) { index, song ->
            FocusBox(
                onClick = { model.playFrom(index) },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (index == start) Modifier.focusRequester(focus) else Modifier),
                base = if (index == model.current) Color(0xFF222222) else Color.Transparent
            ) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverImage(model.coverUrl(song.key), 128, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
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
                            color = LocalContentColor.current.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (index == model.current) {
                        Icon(
                            painterResource(if (model.playing) R.drawable.ic_play else R.drawable.ic_pause),
                            null,
                            Modifier.size(28.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerTab(model: TvModel) {
    val song = model.songs.getOrNull(model.current)
    val focus = remember { FocusRequester() }
    InitialFocus(focus)

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
            CoverImage(model.coverUrl(song?.key), 480, Modifier.size(340.dp).clip(RoundedCornerShape(16.dp)))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(
                song?.title ?: "Песня не выбрана",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                song?.artist.orEmpty(),
                style = MaterialTheme.typography.titleLarge,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                CurrentLine(model)
            }
            Progress(model)
            Spacer(Modifier.height(16.dp))
            Controls(model, focus)
        }
    }
}

/** Строка, которая звучит сейчас, прямо на экране плеера. */
@Composable
private fun CurrentLine(model: TvModel) {
    val lyrics = model.lyrics as? Lyrics.Synced ?: return
    val active by remember(lyrics) {
        derivedStateOf { lyrics.lines.indexOfLast { it.timeMs <= model.positionMs } }
    }
    Text(
        lyrics.lines.getOrNull(active)?.text?.ifEmpty { "♪" } ?: "♪",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun LyricsTab(model: TvModel) {
    val song = model.songs.getOrNull(model.current)
    val focus = remember { FocusRequester() }
    InitialFocus(focus)

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            song?.let { "${it.title} · ${it.artist}" } ?: "Выбери песню на вкладке «Песни»",
            style = MaterialTheme.typography.titleMedium,
            color = Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            if (song != null) LyricsView(model)
        }
        Progress(model)
        Spacer(Modifier.height(12.dp))
        Controls(model, focus)
    }
}

/** Назад по трекам, -10 секунд, пауза, +10 секунд, следующий трек. */
@Composable
private fun Controls(model: TvModel, playFocus: FocusRequester) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        ControlButton(R.drawable.ic_previous, "Предыдущий трек") { model.previous() }
        ControlButton(R.drawable.ic_rewind, "Назад на 10 секунд") { model.seekBy(-10_000) }
        ControlButton(
            if (model.playing) R.drawable.ic_pause else R.drawable.ic_play,
            if (model.playing) "Пауза" else "Играть",
            Modifier.focusRequester(playFocus)
        ) { model.togglePlay() }
        ControlButton(R.drawable.ic_forward, "Вперёд на 10 секунд") { model.seekBy(10_000) }
        ControlButton(R.drawable.ic_next, "Следующий трек") { model.next() }
    }
}

@Composable
private fun ControlButton(icon: Int, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusBox(onClick = onClick, modifier = modifier.size(64.dp), shape = CircleShape, base = Color(0xFF2A2A2A)) {
        Icon(painterResource(icon), label, Modifier.size(32.dp))
    }
}

@Composable
private fun Progress(model: TvModel) {
    val position = model.positionMs
    val duration = model.durationMs
    val part = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(format(position), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(56.dp))
        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(Color(0xFF444444))) {
            Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(Color.White))
        }
        Text(
            format(duration),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(56.dp)
        )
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
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Всегда четыре места, чтобы строки не прыгали по высоте.
                for (i in active - 1..active + 2) {
                    val current = i == active
                    val line = lyrics.lines.getOrNull(i)
                    Text(
                        if (line == null) "" else line.text.ifEmpty { "♪" },
                        style = if (current) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                        color = if (current) Color.White else Color(0xFF8C8C8C),
                        textAlign = TextAlign.Center,
                        maxLines = if (current) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }
            }
        }
        is Lyrics.Plain -> PlainLyrics(lyrics.text)
        Lyrics.Loading -> Text("Загружаем текст…", style = MaterialTheme.typography.titleLarge, color = Muted)
        Lyrics.None -> Text("Текст не найден", style = MaterialTheme.typography.titleLarge, color = Muted)
    }
}

/** Текст без таймингов листается кнопками вверх и вниз. */
@Composable
private fun PlainLyrics(text: String) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent {
                val step = when (it.key) {
                    Key.DirectionDown -> if (scroll.value < scroll.maxValue) 160f else return@onPreviewKeyEvent false
                    Key.DirectionUp -> if (scroll.value > 0) -160f else return@onPreviewKeyEvent false
                    else -> return@onPreviewKeyEvent false
                }
                if (it.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(step) }
                true
            }
            .background(if (focused) Panel else Color.Transparent, RoundedCornerShape(12.dp))
            .focusable()
            .verticalScroll(scroll)
            .padding(12.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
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
