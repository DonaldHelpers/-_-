
package com.monoplayer.service

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        exoPlayer = ExoPlayer.Builder(this)
            .build()
            .apply {
                setAudioAttributes(audioAttributes, true)

                setHandleAudioBecomingNoisy(true)

                setWakeMode(C.WAKE_MODE_LOCAL)

                repeatMode = Player.REPEAT_MODE_OFF
                shuffleModeEnabled = false

                addListener(object : Player.Listener {

                    override fun onPlaybackStateChanged(
                        playbackState: Int
                    ) {
                        when (playbackState) {
                            Player.STATE_READY -> {
                                // Плеер готов к воспроизведению
                            }

                            Player.STATE_BUFFERING -> {
                                // Загрузка аудио
                            }

                            Player.STATE_ENDED -> {
                                // Текущий трек завершён
                            }

                            Player.STATE_IDLE -> {
                                // Плеер ожидает источник
                            }
                        }
                    }

                    override fun onIsPlayingChanged(
                        isPlaying: Boolean
                    ) {
                        // MediaSession автоматически обновляет
                        // состояние системного управления.
                    }
                })
            }

        mediaSession = MediaSession.Builder(
            this,
            exoPlayer!!
        ).build()
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo
    ): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val player = exoPlayer

        if (player == null || !player.playWhenReady) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null

        exoPlayer?.release()
        exoPlayer = null

        super.onDestroy()
    }
}
