package com.monoplayer.presentation

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.monoplayer.domain.Track
import com.monoplayer.service.PlaybackService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlayerState(
    val tracks: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val isConnected: Boolean = false,
    val error: String? = null
) {
    val currentTrack: Track?
        get() = tracks.getOrNull(currentIndex)
}

class PlayerViewModel(application: Application) :
    AndroidViewModel(application) {

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var controller: MediaController? = null

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncState(player)
        }
    }

    init {
        connectToPlaybackService()
    }

    private fun connectToPlaybackService() {
        val app = getApplication<Application>()

        val token = SessionToken(
            app,
            ComponentName(app, PlaybackService::class.java)
        )

        val future = MediaController.Builder(app, token).buildAsync()

        future.addListener(
            {
                try {
                    val mediaController = future.get()
                    controller = mediaController
                    mediaController.addListener(playerListener)

                    _state.value = _state.value.copy(
                        isConnected = true,
                        error = null
                    )

                    syncState(mediaController)
                    startProgressUpdates()
                } catch (exception: Exception) {
                    _state.value = _state.value.copy(
                        error = "Не удалось подключить аудиоплеер: ${
                            exception.message ?: "неизвестная ошибка"
                        }"
                    )
                }
            },
            ContextCompat.getMainExecutor(app)
        )
    }

    fun playTrack(track: Track, queue: List<Track>) {
        val player = controller ?: run {
            setError("Плеер ещё подключается")
            return
        }

        val playableTracks = queue.filter { !it.audioUrl.isNullOrBlank() }

        val selectedIndex = playableTracks.indexOfFirst {
            it.id == track.id
        }

        if (selectedIndex == -1) {
            setError("У этого трека пока нет ссылки на аудио")
            return
        }

        val mediaItems = playableTracks.map { item ->
            MediaItem.Builder()
                .setMediaId(item.id)
                .setUri(Uri.parse(item.audioUrl))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.title)
                        .setArtist(item.artist)
                        .setAlbumTitle(item.album)
                        .apply {
                            item.artworkUrl?.let {
                                setArtworkUri(Uri.parse(it))
                            }
                        }
                        .build()
                )
                .build()
        }

        _state.value = _state.value.copy(
            tracks = playableTracks,
            error = null
        )

        player.setMediaItems(mediaItems, selectedIndex, 0L)
        player.prepare()
        player.play()
        syncState(player)
    }

    fun togglePlayPause() {
        val player = controller ?: return

        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }

        syncState(player)
    }

    fun play() {
        controller?.play()
    }

    fun pause() {
        controller?.pause()
    }

    fun next() {
        controller?.let {
            if (it.hasNextMediaItem()) {
                it.seekToNextMediaItem()
            }
        }
    }

    fun previous() {
        controller?.let {
            if (it.currentPosition > 3000L) {
                it.seekTo(0L)
            } else if (it.hasPreviousMediaItem()) {
                it.seekToPreviousMediaItem()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun toggleShuffle() {
        controller?.let {
            it.shuffleModeEnabled = !it.shuffleModeEnabled
            syncState(it)
        }
    }

    fun cycleRepeatMode() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            syncState(it)
        }
    }

    private fun syncState(player: Player) {
        val index = player.currentMediaItemIndex
        val currentTrack = _state.value.tracks.getOrNull(index)

        _state.value = _state.value.copy(
            currentIndex = index,
            isPlaying = player.isPlaying,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration
                .takeIf { it > 0L } ?: 0L,
            shuffleEnabled = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            error = null
        )
    }

    private fun startProgressUpdates() {
        viewModelScope.launch {
            while (isActive) {
                controller?.let {
                    _state.value = _state.value.copy(
                        positionMs = it.currentPosition.coerceAtLeast(0L),
                        durationMs = it.duration.takeIf { duration ->
                            duration > 0L
                        } ?: 0L,
                        isPlaying = it.isPlaying
                    )
                }
                delay(500L)
            }
        }
    }

    private fun setError(message: String) {
        _state.value = _state.value.copy(error = message)
    }

    override fun onCleared() {
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        super.onCleared()
    }
}
