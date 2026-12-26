package com.monoplayer.presentation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.monoplayer.link.Cast
import com.monoplayer.link.TvPairing
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.monoplayer.domain.TextTools
import com.monoplayer.domain.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow

@Composable
fun PlayerScreen(viewModel: PlayerViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showEqualizer by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showScan by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) viewModel.importUris(it)
    }

    var coverTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { image ->
        val id = coverTarget
        if (image != null && id != null) viewModel.setCover(id, image)
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) viewModel.importFolder(tree)
    }

    state.message?.let { message ->
        LaunchedEffect(message) {
            delay(3000)
            viewModel.messageShown()
        }
    }

    val current = state.currentTrack

    Box(Modifier.fillMaxSize()) {
        val backdrop = rememberGlassBackdrop()

        // Список лежит под мини-плеером и виден сквозь его стекло.
        Box(
            Modifier
                .fillMaxSize()
                .glassSource(backdrop)
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
        ) {
            Library(
                state = state,
                viewModel = viewModel,
                onAdd = { picker.launch(arrayOf("audio/*")) },
                onAddFolder = { folderPicker.launch(null) },
                onEqualizer = { showEqualizer = true },
                onSettings = { showSettings = true },
                onCast = { showScan = true },
                onPickCover = {
                    coverTarget = it
                    imagePicker.launch("image/*")
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        AnimatedVisibility(
            visible = current != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            current?.let {
                MiniPlayer(it, state, viewModel, backdrop, onOpen = { expanded = true })
            }
        }

        AnimatedVisibility(
            visible = expanded && current != null,
            enter = slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it },
            exit = slideOutVertically(tween(280)) { it }
        ) {
            BackHandler { expanded = false }
            NowPlaying(state, viewModel, onClose = { expanded = false })
        }

        if (showSettings) {
            PlayerSettingsDialog(
                onlineSearch = state.onlineSearch,
                onOnlineSearchChange = viewModel::setOnlineSearch,
                onEqualizer = { showSettings = false; showEqualizer = true },
                onDismiss = { showSettings = false }
            )
        }
        if (showEqualizer) {
            EqualizerSettingsDialog(onDismiss = { showEqualizer = false })
        }

        if (showScan) {
            ScanScreen(
                onFound = { pairing ->
                    showScan = false
                    Cast.start(context, pairing) { ok ->
                        Toast.makeText(
                            context,
                            if (ok) "ТВ подключён" else "Не удалось подключиться к ТВ",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onClose = { showScan = false }
            )
        }

        state.message?.let {
            Snackbar(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(16.dp)
            ) { Text(it) }
        }
    }
}

@Composable
private fun Library(
    state: PlayerState,
    viewModel: PlayerViewModel,
    onAdd: () -> Unit,
    onAddFolder: () -> Unit,
    onEqualizer: () -> Unit,
    onSettings: () -> Unit,
    onCast: () -> Unit,
    onPickCover: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    val visible by produceState(
        initialValue = state.tracks,
        state.tracks, query, favoritesOnly
    ) {
        value = withContext(Dispatchers.Default) {
            val matches = TextTools.searchMatcher(query)
            state.tracks.filter { (!favoritesOnly || it.isFavorite) && matches(it.title, it.artist) }
        }
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Моя музыка",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onAdd) { Icon(Icons.Rounded.Add, "Добавить музыку") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Настройки") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Настройки") },
                        onClick = { menu = false; onSettings() }
                    )
                    DropdownMenuItem(
                        text = { Text("Добавить папку с музыкой") },
                        onClick = {
                            menu = false
                            onAddFolder()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (Cast.connected) "Отключить ТВ" else "Подключить ТВ") },
                        onClick = {
                            menu = false
                            if (Cast.connected) Cast.stop() else onCast()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Эквалайзер") },
                        onClick = {
                            menu = false
                            onEqualizer()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Проверить обновления") },
                        onClick = {
                            menu = false
                            viewModel.checkForUpdate(manual = true)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Найти обложки заново") },
                        onClick = {
                            menu = false
                            viewModel.findCoversAgain()
                        }
                    )
                }
            }
        }

        UpdateBanner(state.update, viewModel::installUpdate, viewModel::postponeUpdate)

        if (state.tracks.isEmpty()) {
            EmptyLibrary(onAdd, onAddFolder)
            return@Column
        }

        TextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Поиск") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Очистить") }
            }),
            shape = RoundedCornerShape(16.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
        )

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Segmented(
                options = listOf("Все ${state.tracks.size}", "Избранное"),
                selected = if (favoritesOnly) 1 else 0,
                onSelect = { favoritesOnly = it == 1 },
                modifier = Modifier.weight(1f)
            )
            GlassButton(null, viewModel::shuffleAll, Modifier.height(38.dp).width(96.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Микс", fontWeight = FontWeight.Bold)
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 8.dp,
                bottom = 100.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            ),
            modifier = Modifier.weight(1f)
        ) {
            items(visible, key = { it.id }) { track ->
                TrackRow(
                    track = track,
                    isCurrent = track.id == state.currentId,
                    isPlaying = state.isPlaying,
                    viewModel = viewModel,
                    onPickCover = onPickCover,
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onAdd: () -> Unit, onAddFolder: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Cover(null, RoundedCornerShape(36.dp), Modifier.size(140.dp))
        Spacer(Modifier.height(24.dp))
        Text("Здесь пока пусто", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Добавь аудиофайлы с телефона. Обложки и тексты найдутся сами.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAddFolder) { Text("Добавить папку с музыкой") }
        Spacer(Modifier.height(8.dp))
        FilledTonalButton(onClick = onAdd) { Text("Выбрать отдельные файлы") }
    }
}

@Composable
private fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    viewModel: PlayerViewModel,
    onPickCover: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var menu by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        if (isCurrent) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        label = "rowColor"
    )

    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .combinedClickable(onClick = { viewModel.play(track) }, onLongClick = { menu = true })
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.Center) {
            Cover(track.artworkUrl, RoundedCornerShape(12.dp), Modifier.size(52.dp))
            if (isCurrent) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) { Equalizer(isPlaying, Color.White) }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (track.isFavorite) {
            Icon(Icons.Rounded.Favorite, "В избранном", Modifier.size(16.dp))
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreVert, "Действия", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(if (track.isFavorite) "Убрать из избранного" else "В избранное") },
                    leadingIcon = {
                        Icon(if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null)
                    },
                    onClick = {
                        menu = false
                        viewModel.toggleFavorite(track.id)
                    }
                )
                DropdownMenuItem(
                    text = { Text("Выбрать обложку") },
                    onClick = {
                        menu = false
                        onPickCover(track.id)
                    }
                )
                DropdownMenuItem(
                    text = { Text("Удалить из списка") },
                    leadingIcon = { Icon(Icons.Rounded.Close, null) },
                    onClick = {
                        menu = false
                        viewModel.removeTrack(track)
                    }
                )
            }
        }
    }
}

@Composable
private fun MiniPlayer(
    track: Track,
    state: PlayerState,
    viewModel: PlayerViewModel,
    backdrop: GlassBackdrop,
    onOpen: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(10.dp)
            .glass(backdrop, 24.dp, frost = 9.dp)
            .clickable(onClickLabel = "Открыть плеер", onClick = onOpen)
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(track.artworkUrl, RoundedCornerShape(12.dp), Modifier.size(40.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(track.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = viewModel::togglePlayPause) {
                PlayPauseIcon(state.isPlaying, MaterialTheme.colorScheme.onSurface, 26.dp)
            }
            IconButton(onClick = viewModel::next) { Icon(Icons.Rounded.SkipNext, "Следующий трек") }
        }
        MiniProgress(viewModel.position, state.durationMs)
    }
}

@Composable
private fun MiniProgress(position: StateFlow<Long>, durationMs: Long) {
    val positionMs by position.collectAsStateWithLifecycle()
    LinearProgressIndicator(
        progress = { if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f },
        drawStopIndicator = {},
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(3.dp)
    )
}
