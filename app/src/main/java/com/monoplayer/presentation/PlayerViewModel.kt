package com.monoplayer.presentation

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.monoplayer.data.ArtworkStore
import com.monoplayer.data.FolderScanner
import com.monoplayer.data.FoundLyrics
import com.monoplayer.data.LibraryStore
import com.monoplayer.data.LyricsCache
import com.monoplayer.data.OnlineLibrary
import com.monoplayer.data.TrackFiles
import com.monoplayer.data.toMediaItem
import com.monoplayer.widget.PlayerWidget
import com.monoplayer.data.Updater
import com.monoplayer.domain.LyricLine
import com.monoplayer.domain.TextTools
import com.monoplayer.domain.Track
import com.monoplayer.service.PlaybackService
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface LyricsState {
    data object Loading : LyricsState
    data class Synced(
        val lines: List<LyricLine>,
        val offsetMs: Long = 0L,
        val note: String? = null
    ) : LyricsState
    data class Plain(val text: String) : LyricsState
    data object Instrumental : LyricsState
    data object NotFound : LyricsState
    data object Failed : LyricsState
    data object Disabled : LyricsState
}

data class PlayerState(
    val tracks: List<Track> = emptyList(),
    val currentId: String? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val lyrics: LyricsState = LyricsState.NotFound,
    val onlineSearch: Boolean = true,
    /** +1 переход вперёд, -1 назад: направление анимации обложки. */
    val direction: Int = 1,
    val message: String? = null,
    val update: UpdateState? = null
) {
    val currentTrack: Track? get() = tracks.firstOrNull { it.id == currentId }
}

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application
    private val store = LibraryStore(application)
    private val artwork = ArtworkStore(application)
    private val lyricsCache = LyricsCache(application)
    private val online = OnlineLibrary()
    private val updater = Updater(application)

    private val _state = MutableStateFlow(PlayerState(onlineSearch = store.onlineSearch))
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    // Отдельный поток, чтобы тик позиции не перерисовывал весь список.
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var lyricsJob: Job? = null
    private var currentLyrics: FoundLyrics? = null
    private var prefetchJob: Job? = null
    private val folders = FolderScanner(application)
    private val files = TrackFiles(application)
    private val coverLock = Mutex()
    private val saveLock = Mutex()
    private val coversTried = mutableSetOf<String>()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)

        override fun onPlayerError(error: PlaybackException) {
            val track = _state.value.currentTrack
            val title = track?.title ?: "трек"
            showMessage(
                if (track != null && !canRead(track))
                    "Нет доступа к файлу «$title». Добавь папку с музыкой заново (меню ⋮)."
                else
                    "Не играет «$title»: ${error.errorCodeName}"
            )
        }
    }

    init {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { store.load() }.map {
                it.copy(
                    title = TextTools.fixEncoding(it.title),
                    artist = TextTools.fixEncoding(it.artist),
                    album = it.album?.let(TextTools::fixEncoding)
                )
            }
            _state.update { it.copy(tracks = saved) }
            forgetBracketLyrics(saved)
            connect()
            findCovers()
            copyOldTracks()
        }
        checkForUpdate()
    }

    /** Тексты, найденные раньше по названию со скобками, один раз ищем заново. */
    private suspend fun forgetBracketLyrics(tracks: List<Track>) = withContext(Dispatchers.IO) {
        val done = File(app.filesDir, "brackets-searched")
        if (done.exists()) return@withContext
        tracks.filter { TextTools.hasBrackets(it.title) || TextTools.hasBrackets(it.artist) }.forEach {
            // Загруженный вручную .lrc (только тайминги, без обычного текста) не трогаем.
            val cached = lyricsCache.read(it.id)
            if (cached != null && (cached.synced == null || cached.plain != null)) lyricsCache.delete(it.id)
        }
        runCatching { done.createNewFile() }
    }

    private fun connect() {
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val pending = MediaController.Builder(app, token).buildAsync()
        future = pending
        pending.addListener(
            {
                try {
                    val player = pending.get()
                    controller = player
                    player.addListener(listener)
                    sync(player)
                    trackPosition()
                } catch (_: CancellationException) {
                } catch (error: Exception) {
                    showMessage("Не удалось подключить плеер")
                }
            },
            ContextCompat.getMainExecutor(app)
        )
    }

    private fun sync(player: Player) {
        val id = player.currentMediaItem?.mediaId
        val changed = id != _state.value.currentId
        _state.update { old ->
            val from = old.tracks.indexOfFirst { it.id == old.currentId }
            val to = old.tracks.indexOfFirst { it.id == id }
            old.copy(
                currentId = id,
                isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED &&
                    player.playbackState != Player.STATE_IDLE,
                durationMs = durationOf(player, old.tracks.firstOrNull { it.id == id }),
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                direction = if (changed && from >= 0 && to >= 0) (if (to > from) 1 else -1) else old.direction
            )
        }
        _position.value = player.currentPosition.coerceAtLeast(0L)
        if (changed) {
            loadLyrics()
            findCovers()
        }
    }

    private fun trackPosition() {
        viewModelScope.launch {
            while (isActive) {
                controller?.let { player ->
                    _position.value = player.currentPosition.coerceAtLeast(0L)
                    // Длительность может стать известна позже и без отдельного события.
                    val duration = durationOf(player, _state.value.currentTrack)
                    if (duration != _state.value.durationMs) _state.update { it.copy(durationMs = duration) }
                }
                delay(if (_state.value.isPlaying) 200L else 600L)
            }
        }
    }

    /** Если плеер не смог определить длительность, берём прочитанную из файла. */
    private fun durationOf(player: Player, track: Track?): Long =
        player.duration.takeIf { it > 0L } ?: track?.durationMs?.takeIf { it > 0L } ?: 0L

    // --- Обновления ---

    fun checkForUpdate(manual: Boolean = false) {
        if (_state.value.update?.progress != null) return
        viewModelScope.launch {
            try {
                val release = updater.check()
                if (release != null) {
                    _state.update { it.copy(update = UpdateState(release)) }
                } else if (manual) {
                    showMessage("Установлена последняя версия")
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (manual) showMessage("Не удалось проверить обновления")
            }
        }
    }

    private fun setUpdate(change: (UpdateState) -> UpdateState) {
        _state.update { it.copy(update = it.update?.let(change)) }
    }

    fun installUpdate() {
        val update = _state.value.update ?: return
        if (update.progress != null) return
        if (!updater.canInstall()) {
            showMessage("Разреши установку и нажми кнопку ещё раз")
            updater.askPermission()
            return
        }
        setUpdate { it.copy(progress = 0f, failed = false) }
        viewModelScope.launch {
            try {
                val apk = updater.download(update.release) { value -> setUpdate { it.copy(progress = value) } }
                setUpdate { it.copy(progress = null) }
                updater.install(apk)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                setUpdate { it.copy(progress = null, failed = true) }
            }
        }
    }

    fun postponeUpdate() {
        _state.update { it.copy(update = null) }
    }

    /** Треки, добавленные прежними версиями, переносим внутрь приложения. */
    private suspend fun copyOldTracks() {
        val old = _state.value.tracks.filterNot { files.isOwn(it.audioUrl) }
        if (old.isEmpty()) return
        var lost = 0
        old.forEachIndexed { index, track ->
            showMessage("Сохраняем треки в приложение: ${index + 1} из ${old.size}")
            val copy = withContext(Dispatchers.IO) { files.copy(track.id, Uri.parse(track.audioUrl)) }
            if (copy == null) {
                lost++
                return@forEachIndexed
            }
            if (_state.value.tracks.none { it.id == track.id }) {
                files.delete(track.id)
                return@forEachIndexed
            }
            updateTrack(track.id) { it.copy(audioUrl = copy) }
            // Играющий трек не трогаем, чтобы не прерывать звук.
            if (controller?.currentMediaItem?.mediaId != track.id) refreshInQueue(track.id)
        }
        showMessage(
            if (lost == 0) "Все треки сохранены в приложении"
            else "Не удалось сохранить: $lost. Эти файлы удалены или не хватает места."
        )
    }

    // --- Библиотека ---

    private fun canRead(track: Track): Boolean = runCatching {
        app.contentResolver.openInputStream(Uri.parse(track.audioUrl))?.use { true } == true
    }.getOrDefault(false)

    /**
     * Убирает треки, файлы которых больше не открываются, чтобы повторное добавление их вернуло.
     * Возвращает адреса и названия тех из них, что были в избранном.
     */
    private suspend fun dropUnreadable(): Set<String> {
        val dead = withContext(Dispatchers.IO) { _state.value.tracks.filterNot(::canRead) }
        if (dead.isEmpty()) return emptySet()
        val ids = dead.map { it.id }.toSet()
        controller?.clearMediaItems()
        _state.update { state -> state.copy(tracks = state.tracks.filterNot { it.id in ids }) }
        persist()
        return dead.filter { it.isFavorite }.flatMap { listOf(it.id, it.title) }.toSet()
    }

    fun importUris(uris: List<Uri>) {
        viewModelScope.launch {
            // Заново выданный доступ действует сразу, поэтому проверяем после него.
            uris.forEach {
                runCatching {
                    app.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            val favorites = dropUnreadable()
            val known = _state.value.tracks.map { it.id }.toSet()
            val imported = withContext(Dispatchers.IO) {
                uris.distinct().filter { it.toString() !in known }.mapNotNull(::readTrack)
            }
            addTracks(imported.map { it.copy(isFavorite = it.id in favorites || it.title in favorites) })
        }
    }

    /** Добавляет всю музыку из папки вместе с лежащими рядом .lrc. */
    fun importFolder(tree: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        showMessage("Читаем папку…")
        viewModelScope.launch {
            val favorites = dropUnreadable()
            val tracks = _state.value.tracks
            val known = tracks.map { it.id }.toSet()
            // Тот же файл, добавленный раньше по одному, имеет другой адрес.
            fun key(track: Track) = Triple(track.title, track.artist, track.durationMs)
            val knownSongs = tracks.map(::key).toSet()
            var withLyrics = 0
            val imported = withContext(Dispatchers.IO) {
                folders.scan(tree).mapNotNull { found ->
                    if (found.uri.toString() in known) return@mapNotNull null
                    val track = readTrack(found.uri)?.takeIf { key(it) !in knownSongs }
                        ?: return@mapNotNull null
                    val lrc = found.lrc?.let(::readLrc)
                    if (lrc != null) {
                        lyricsCache.write(track.id, FoundLyrics(synced = lrc))
                        withLyrics++
                    }
                    track.copy(isFavorite = track.id in favorites || track.title in favorites)
                }
            }
            addTracks(imported)
            if (imported.isNotEmpty()) {
                showMessage("Добавлено: ${imported.size}, из них с .lrc: $withLyrics")
            }
        }
    }

    private fun addTracks(imported: List<Track>) {
        if (imported.isEmpty()) return showMessage("Новой музыки не найдено")
        _state.update { it.copy(tracks = (it.tracks + imported).distinctBy(Track::id)) }
        // Очередь уже играет: дописываем новые треки в конец.
        controller?.takeIf { it.mediaItemCount > 0 }?.addMediaItems(imported.map { it.toMediaItem() })
        persist()
        findCovers()
    }

    /** Текст .lrc файла или null, если в нём нет таймингов. */
    private fun readLrc(uri: Uri): String? = runCatching {
        app.contentResolver.openInputStream(uri)?.use { TextTools.decodeText(it.readBytes()) }
    }.getOrNull()?.takeIf { TextTools.parseLrc(it).isNotEmpty() }

    private fun readTrack(uri: Uri): Track? {
        try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Некоторые провайдеры не дают постоянный доступ.
        }

        var fileName = "Неизвестный трек"
        runCatching {
            app.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) fileName = cursor.getString(0) ?: fileName
                }
        }

        val (guessedArtist, guessedTitle) = TextTools.guessFromFileName(fileName)
        val id = uri.toString()
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(app, uri)
            fun tag(key: Int) = retriever.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
                ?.let(TextTools::fixEncoding)
            val taggedTitle = tag(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val cover = retriever.embeddedPicture?.let { artwork.save(id, it) }
            showMessage("Копируем «${taggedTitle ?: guessedTitle}»")
            val copy = files.copy(id, uri) ?: return null
            Track(
                id = id,
                title = taggedTitle ?: guessedTitle,
                artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: guessedArtist ?: Track.UNKNOWN_ARTIST,
                audioUrl = copy,
                album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                durationMs = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                artworkUrl = cover?.url,
                accent = cover?.accent
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun removeTrack(track: Track) {
        controller?.let { player ->
            indexInQueue(player, track.id)?.let(player::removeMediaItem)
        }
        _state.update { it.copy(tracks = it.tracks.filterNot { item -> item.id == track.id }) }
        viewModelScope.launch(Dispatchers.IO) {
            artwork.delete(track.id)
            files.delete(track.id)
            lyricsCache.delete(track.id)
            runCatching {
                app.contentResolver.releasePersistableUriPermission(
                    Uri.parse(track.audioUrl), Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        persist()
    }

    fun toggleFavorite(id: String) {
        updateTrack(id) { it.copy(isFavorite = !it.isFavorite) }
    }

    private fun updateTrack(id: String, change: (Track) -> Track) {
        _state.update { state ->
            state.copy(tracks = state.tracks.map { if (it.id == id) change(it) else it })
        }
        persist()
    }

    private fun persist() {
        viewModelScope.launch {
            saveLock.withLock {
                val tracks = _state.value.tracks
                withContext(Dispatchers.IO) { store.save(tracks) }
                PlayerWidget.libraryChanged(app)
            }
        }
    }

    // --- Онлайн: обложки и тексты ---

    private fun findCovers() {
        viewModelScope.launch {
            coverLock.withLock {
                while (_state.value.onlineSearch) {
                    val missing = _state.value.tracks.filter {
                        it.artworkUrl == null && it.id !in coversTried
                    }
                    // Сначала обложка играющего трека.
                    val track = missing.firstOrNull { it.id == _state.value.currentId }
                        ?: missing.firstOrNull() ?: break
                    coversTried += track.id
                    val found = try {
                        online.cover(track)?.let { bytes ->
                            withContext(Dispatchers.IO) { artwork.save(track.id, bytes) }
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: IOException) {
                        showMessage("Обложки не загружаются: проверь интернет или VPN")
                        null
                    } catch (_: Exception) {
                        null
                    } ?: continue
                    if (_state.value.tracks.none { it.id == track.id }) continue
                    updateTrack(track.id) { it.copy(artworkUrl = found.url, accent = found.accent) }
                    refreshInQueue(track.id)
                }
            }
        }
    }

    fun findCoversAgain() {
        if (!_state.value.onlineSearch) return showMessage("Сначала включи поиск в сети")
        coversTried.clear()
        showMessage("Ищем обложки…")
        findCovers()
    }

    /** Обложка, выбранная пользователем из своих картинок. */
    fun setCover(id: String, image: Uri) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(image)?.use { artwork.save(id, it.readBytes()) }
                }.getOrNull()
            } ?: return@launch showMessage("Не удалось открыть картинку")
            // Метка в адресе заставляет перечитать картинку вместо кэшированной.
            updateTrack(id) { it.copy(artworkUrl = "${saved.url}?v=${System.currentTimeMillis()}", accent = saved.accent) }
            refreshInQueue(id)
        }
    }

    private fun loadLyrics(force: Boolean = false) {
        lyricsJob?.cancel()
        val track = _state.value.currentTrack
        if (track == null) {
            _state.update { it.copy(lyrics = LyricsState.NotFound) }
            return
        }
        currentLyrics = null
        _state.update { it.copy(lyrics = LyricsState.Loading) }
        lyricsJob = viewModelScope.launch {
            val result = try {
                val cached = withContext(Dispatchers.IO) {
                    if (force) null else lyricsCache.read(track.id)
                }
                when {
                    cached != null -> show(cached)
                    !_state.value.onlineSearch -> LyricsState.Disabled
                    else -> {
                        val found = online.lyrics(track)
                        // Пустой ответ не запоминаем: в следующий раз поищем снова.
                        if (!found.isEmpty) {
                            withContext(Dispatchers.IO) { lyricsCache.write(track.id, found) }
                        }
                        show(found)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                LyricsState.Failed
            }
            _state.update { it.copy(lyrics = result) }
            prefetchNext()
        }
    }

    /** Заранее ищет текст следующего трека, чтобы он появился сразу. */
    private fun prefetchNext() {
        val player = controller ?: return
        if (!_state.value.onlineSearch || !player.hasNextMediaItem()) return
        val id = player.getMediaItemAt(player.nextMediaItemIndex).mediaId
        val track = _state.value.tracks.firstOrNull { it.id == id } ?: return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            try {
                if (withContext(Dispatchers.IO) { lyricsCache.read(id) } != null) return@launch
                val found = online.lyrics(track)
                if (!found.isEmpty) withContext(Dispatchers.IO) { lyricsCache.write(id, found) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Поищем ещё раз, когда трек заиграет.
            }
        }
    }

    private fun show(found: FoundLyrics): LyricsState {
        currentLyrics = found
        return found.toState()
    }

    private fun FoundLyrics.toState(): LyricsState {
        val lines = synced?.let(TextTools::parseLrc).orEmpty()
        val text = plain
        val track = _state.value.currentTrack
        val duration = track?.durationMs?.takeIf { it > 0 } ?: _state.value.durationMs
        return when {
            lines.isNotEmpty() -> LyricsState.Synced(
                TextTools.shift(lines, offsetMs),
                offsetMs,
                if (otherVersion) "Тайминги от другой версии. Подвинь, если не совпадает." else null
            )
            text != null -> {
                val estimated = TextTools.estimateLines(text, duration)
                if (estimated.isEmpty()) LyricsState.Plain(text)
                else LyricsState.Synced(
                    TextTools.shift(estimated, offsetMs),
                    offsetMs,
                    "Тайминги подобраны автоматически и могут расходиться."
                )
            }
            instrumental -> LyricsState.Instrumental
            else -> LyricsState.NotFound
        }
    }

    private fun saveLyrics(trackId: String, lyrics: FoundLyrics) {
        if (_state.value.currentId == trackId) {
            lyricsJob?.cancel()
            currentLyrics = lyrics
            _state.update { it.copy(lyrics = lyrics.toState()) }
        }
        viewModelScope.launch(Dispatchers.IO) { lyricsCache.write(trackId, lyrics) }
    }

    /** Плюс: строки появляются позже, минус: раньше. */
    fun shiftLyrics(deltaMs: Long) {
        val id = _state.value.currentId ?: return
        val lyrics = currentLyrics ?: return
        saveLyrics(id, lyrics.copy(offsetMs = lyrics.offsetMs + deltaMs))
    }

    fun importLrc(trackId: String, uri: Uri) {
        viewModelScope.launch {
            val lrc = withContext(Dispatchers.IO) { readLrc(uri) }
                ?: return@launch showMessage("В этом файле нет таймингов LRC")
            saveLyrics(trackId, FoundLyrics(synced = lrc))
        }
    }

    fun retryLyrics() = loadLyrics(force = true)

    fun setOnlineSearch(enabled: Boolean) {
        store.onlineSearch = enabled
        _state.update { it.copy(onlineSearch = enabled) }
        coversTried.clear()
        loadLyrics()
        findCovers()
    }

    // --- Воспроизведение ---

    private fun indexInQueue(player: Player, id: String): Int? =
        (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == id }

    /** Обновляет обложку в системном уведомлении, не прерывая звук. */
    private fun refreshInQueue(id: String) {
        val player = controller ?: return
        val index = indexInQueue(player, id) ?: return
        val track = _state.value.tracks.firstOrNull { it.id == id } ?: return
        player.replaceMediaItem(index, track.toMediaItem())
    }

    fun play(track: Track) {
        val player = controller ?: return showMessage("Плеер ещё подключается")
        val index = indexInQueue(player, track.id)
        if (index != null) {
            if (track.id != player.currentMediaItem?.mediaId) player.seekToDefaultPosition(index)
        } else {
            val tracks = _state.value.tracks
            val start = tracks.indexOfFirst { it.id == track.id }
            if (start < 0) return
            player.setMediaItems(tracks.map { it.toMediaItem() }, start, 0L)
        }
        player.prepare()
        player.play()
    }

    fun shuffleAll() {
        val random = _state.value.tracks.randomOrNull() ?: return
        controller?.shuffleModeEnabled = true
        play(random)
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (_state.value.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.play()
        }
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        // Первые 3 секунды: предыдущий трек, дальше: в начало текущего.
        controller?.seekToPrevious()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _position.value = positionMs.coerceAtLeast(0L)
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeatMode() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    private fun showMessage(text: String) {
        _state.update { it.copy(message = text) }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    override fun onCleared() {
        controller?.removeListener(listener)
        controller = null
        future?.let(MediaController::releaseFuture)
        super.onCleared()
    }
}
