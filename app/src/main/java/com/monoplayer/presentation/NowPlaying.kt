package com.monoplayer.presentation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.monoplayer.domain.LyricLine
import com.monoplayer.domain.TextTools
import com.monoplayer.domain.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowPlaying(state: PlayerState, viewModel: PlayerViewModel, onClose: () -> Unit) {
    val track = state.currentTrack ?: return
    var showLyrics by rememberSaveable { mutableStateOf(false) }

    val background = MaterialTheme.colorScheme.background
    val tint by animateColorAsState(
        track.accent?.let { Color(it) } ?: MaterialTheme.colorScheme.surfaceVariant,
        tween(700),
        label = "accent"
    )

    // Пока читаем текст, экран не гаснет.
    val view = LocalView.current
    LaunchedEffect(showLyrics, state.isPlaying) {
        view.keepScreenOn = showLyrics && state.isPlaying
    }
    androidx.compose.runtime.DisposableEffect(view) {
        onDispose { view.keepScreenOn = false }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(background)
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.55f), tint.copy(alpha = 0.04f))))
            // Не пропускаем нажатия к списку под плеером.
            .pointerInput(Unit) { detectTapGestures() }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Свернуть") }
            Text(
                if (showLyrics) "Текст песни" else "Сейчас играет",
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            // Уравновешивает кнопку слева, чтобы заголовок был по центру.
            Spacer(Modifier.size(48.dp))
        }

        Crossfade(showLyrics, Modifier.weight(1f).fillMaxWidth(), label = "page") { lyrics ->
            if (lyrics) {
                LyricsPage(state.lyrics, track.id, viewModel)
            } else {
                Box {
                    ArtworkPage(track, state, viewModel)
                    ArtworkCountdown(state.lyrics, viewModel.position, Modifier.align(Alignment.Center))
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee()
                )
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee()
                )
            }
            FavoriteButton(track) { viewModel.toggleFavorite(track.id) }
        }

        SeekBar(viewModel.position, state.durationMs, viewModel::seekTo)
        Controls(state, viewModel)
        FilledTonalButton(
            onClick = { showLyrics = !showLyrics },
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp).height(60.dp)
        ) {
            Icon(Icons.Rounded.Lyrics, null)
            Spacer(Modifier.size(10.dp))
            Text(
                if (showLyrics) "Показать обложку" else "Текст песни",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ArtworkPage(track: Track, state: PlayerState, viewModel: PlayerViewModel) {
    val scale by animateFloatAsState(
        if (state.isPlaying) 1f else 0.85f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "artScale"
    )

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = min(maxWidth, maxHeight) - 16.dp
        var drag by remember { mutableFloatStateOf(0f) }

        AnimatedContent(
            targetState = track,
            contentKey = { it.id },
            transitionSpec = {
                val direction = state.direction
                (slideInHorizontally(spring(stiffness = Spring.StiffnessLow)) { it * direction } + fadeIn()) togetherWith
                    (slideOutHorizontally(tween(300)) { -it / 2 * direction } + fadeOut(tween(200)))
            },
            contentAlignment = Alignment.Center,
            label = "artwork",
            modifier = Modifier
                .fillMaxSize()
                // Свайп по обложке переключает треки.
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = {
                            if (drag < -120f) viewModel.next()
                            if (drag > 120f) viewModel.previous()
                        }
                    ) { _, amount -> drag += amount }
                }
        ) { shown ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Cover(
                    shown.artworkUrl,
                    RoundedCornerShape(28.dp),
                    Modifier
                        .size(side)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .shadow(24.dp, RoundedCornerShape(28.dp))
                )
            }
        }
    }
}

@Composable
private fun LyricsPage(lyrics: LyricsState, trackId: String, viewModel: PlayerViewModel) {
    // Строки для ручной разметки; null, когда разметка не идёт.
    var marking by remember(trackId) { mutableStateOf<List<String>?>(null) }
    var lrcTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = lrcTarget
        if (uri != null && id != null) viewModel.importLrc(id, uri)
    }
    val pickLrc = {
        lrcTarget = trackId
        picker.launch("*/*")
    }
    fun startMarking(lines: List<String>) {
        marking = lines.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { null }
        if (marking != null) viewModel.startOver()
    }

    marking?.let { lines ->
        TapSync(
            lines = lines,
            viewModel = viewModel,
            onSave = {
                viewModel.saveMarked(trackId, it)
                marking = null
            },
            onCancel = { marking = null }
        )
        return
    }

    AnimatedContent(
        targetState = lyrics,
        // Сдвиг таймингов не должен перезапускать анимацию страницы.
        contentKey = { it::class },
        transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) },
        label = "lyrics",
        modifier = Modifier.fillMaxSize()
    ) { current ->
        when (current) {
            is LyricsState.Synced -> Column(Modifier.fillMaxSize()) {
                if (current.otherVersion) {
                    Text(
                        "Тайминги от другой версии песни. Подвинь, если не совпадает.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box(Modifier.weight(1f)) { SyncedLyrics(current.lines, trackId, viewModel) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { viewModel.shiftLyrics(-500) }) { Text("Раньше") }
                    Text(
                        (if (current.offsetMs > 0) "+" else "") + "%.1f с".format(current.offsetMs / 1000f),
                        style = MaterialTheme.typography.labelMedium
                    )
                    TextButton(onClick = { viewModel.shiftLyrics(500) }) { Text("Позже") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { startMarking(current.lines.map { it.text }) }) { Text("Разметить") }
                    TextButton(onClick = pickLrc) { Text(".lrc") }
                }
            }
            is LyricsState.Plain -> Column(Modifier.fillMaxSize()) {
                Text(
                    current.text,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { startMarking(current.text.lines()) }) { Text("Разметить тайминги") }
                    TextButton(onClick = pickLrc) { Text("Выбрать .lrc") }
                }
            }
            else -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (current == LyricsState.Loading) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    when (current) {
                        LyricsState.Loading -> "Ищем текст…"
                        LyricsState.Instrumental -> "Инструментальная композиция"
                        LyricsState.Failed -> "Не удалось загрузить. Проверь интернет."
                        LyricsState.Disabled -> "Поиск в сети выключен в настройках"
                        else -> "Текст не найден"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (current == LyricsState.Failed || current == LyricsState.NotFound) {
                    TextButton(onClick = viewModel::retryLyrics) { Text("Повторить") }
                }
                if (current != LyricsState.Loading) {
                    TextButton(onClick = pickLrc) { Text("Выбрать .lrc") }
                }
            }
        }
    }
}

/** Пользователь нажимает кнопку в начале каждой строки. */
@Composable
private fun TapSync(
    lines: List<String>,
    viewModel: PlayerViewModel,
    onSave: (List<LyricLine>) -> Unit,
    onCancel: () -> Unit
) {
    var times by remember(lines) { mutableStateOf(listOf<Long>()) }
    val next = times.size

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Нажимай, когда начинается строка: $next из ${lines.size}",
            style = MaterialTheme.typography.labelLarge
        )
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                lines.getOrNull(next - 1).orEmpty(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
            Spacer(Modifier.height(16.dp))
            Text(
                lines.getOrNull(next) ?: "Все строки отмечены",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Text(
                lines.getOrNull(next + 1).orEmpty(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
        Button(
            onClick = {
                if (next < lines.size) {
                    times = times + viewModel.position.value
                } else {
                    onSave(lines.zip(times) { text, time -> LyricLine(time, text) })
                }
            },
            modifier = Modifier.fillMaxWidth().height(64.dp)
        ) {
            Text(
                if (next < lines.size) "Строка началась" else "Сохранить",
                style = MaterialTheme.typography.titleMedium
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(
                enabled = next > 0,
                onClick = {
                    // Возвращаемся на 3 секунды до отменённой отметки.
                    viewModel.seekTo(times.last() - 3000)
                    times = times.dropLast(1)
                }
            ) { Text("Назад на строку") }
            TextButton(onClick = onCancel) { Text("Отмена") }
        }
    }
}

@Composable
private fun SyncedLyrics(lines: List<LyricLine>, trackId: String, viewModel: PlayerViewModel) {
    val positionMs by viewModel.position.collectAsStateWithLifecycle()
    val active = TextTools.activeLine(lines, positionMs + 150)
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var userScrolling by remember(trackId) { mutableStateOf(false) }

    // После ручной прокрутки ждём 3 секунды и возвращаемся к текущей строке.
    LaunchedEffect(dragged) {
        if (dragged) {
            userScrolling = true
        } else if (userScrolling) {
            delay(3000)
            userScrolling = false
        }
    }

    // Строки мягко растворяются у верхнего и нижнего края.
    val fade = Modifier
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Transparent, 0.08f to Color.Black,
                    0.85f to Color.Black, 1f to Color.Transparent
                ),
                blendMode = BlendMode.DstIn
            )
        }

    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = 8.dp).then(fade)) {
        LaunchedEffect(active, userScrolling, lines) {
            if (!userScrolling) list.animateScrollToItem(active.coerceAtLeast(0))
        }
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = maxHeight * 0.3f, bottom = maxHeight * 0.7f),
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(lines) { index, line ->
                val alpha by animateFloatAsState(if (index == active) 1f else 0.35f, label = "lineAlpha")
                val scale by animateFloatAsState(if (index == active) 1f else 0.9f, label = "lineScale")
                Text(
                    line.text.ifEmpty { "♪" },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            userScrolling = false
                            viewModel.seekTo(line.timeMs)
                        }
                        .graphicsLayer {
                            this.alpha = alpha
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        }
                        .padding(vertical = 8.dp)
                )
            }
        }
        Countdown(
            TextTools.countdown(lines, positionMs),
            Modifier.align(Alignment.TopCenter)
        )
    }
}

@Composable
private fun ArtworkCountdown(lyrics: LyricsState, position: StateFlow<Long>, modifier: Modifier) {
    val positionMs by position.collectAsStateWithLifecycle()
    val lines = (lyrics as? LyricsState.Synced)?.lines
    Countdown(lines?.let { TextTools.countdown(it, positionMs) }, modifier)
}

/** Отсчёт 3-2-1 перед первой строкой. */
@Composable
private fun Countdown(seconds: Int?, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = seconds,
        transitionSpec = {
            (scaleIn(initialScale = 1.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.5f) + fadeOut())
        },
        label = "countdown",
        modifier = modifier
    ) { value ->
        if (value != null) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    value.toString(),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

@Composable
private fun FavoriteButton(track: Track, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        AnimatedContent(
            targetState = track.isFavorite,
            transitionSpec = {
                scaleIn(spring(dampingRatio = Spring.DampingRatioHighBouncy)) togetherWith scaleOut()
            },
            label = "favorite"
        ) { favorite ->
            Icon(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (favorite) "Убрать из избранного" else "В избранное",
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun SeekBar(position: StateFlow<Long>, durationMs: Long, onSeek: (Long) -> Unit) {
    val positionMs by position.collectAsStateWithLifecycle()
    // Доля под пальцем, пока пользователь тянет ползунок.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration by rememberUpdatedState(durationMs)
    val seek by rememberUpdatedState(onSeek)
    val fraction = dragging
        ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val elapsed = dragging?.let { (it * durationMs).toLong() } ?: positionMs
    val active = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val thumb by animateFloatAsState(if (dragging != null) 11f else 7f, label = "thumb")

    fun seekToFraction(value: Float) {
        if (duration > 0) seek((value * duration).toLong())
    }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics {
                contentDescription = "Перемотка"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress {
                    seekToFraction(it.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { seekToFraction((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragging?.let(::seekToFraction)
                        dragging = null
                    },
                    onDragCancel = { dragging = null }
                ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
            }
    ) {
        val y = size.height / 2
        val x = size.width * fraction
        val stroke = 6.dp.toPx()
        drawLine(track, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
        drawLine(active, Offset(0f, y), Offset(x, y), stroke, StrokeCap.Round)
        drawCircle(active, thumb.dp.toPx(), Offset(x, y))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val style = MaterialTheme.typography.labelLarge
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        // Слева сколько прошло, справа сколько осталось.
        Text(formatTime(elapsed), style = style, color = color)
        Text(
            if (durationMs > 0) "-" + formatTime(durationMs - elapsed) else "--:--",
            style = style,
            color = color
        )
    }
}

@Composable
private fun Controls(state: PlayerState, viewModel: PlayerViewModel) {
    val active = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)

    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = viewModel::toggleShuffle) {
            Icon(Icons.Rounded.Shuffle, "Перемешать", tint = if (state.shuffleEnabled) active else idle)
        }
        IconButton(onClick = viewModel::previous, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipPrevious, "Предыдущий трек", Modifier.size(40.dp))
        }
        Box(
            Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(active)
                .clickable(onClick = viewModel::togglePlayPause),
            contentAlignment = Alignment.Center
        ) {
            PlayPauseIcon(state.isPlaying, MaterialTheme.colorScheme.onPrimary, 42.dp)
        }
        IconButton(onClick = viewModel::next, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipNext, "Следующий трек", Modifier.size(40.dp))
        }
        IconButton(onClick = viewModel::cycleRepeatMode) {
            Icon(
                if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                "Повтор",
                tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) active else idle
            )
        }
    }
}

private fun formatTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0L) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
