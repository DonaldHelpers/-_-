package com.monoplayer.service

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.monoplayer.MainActivity
import com.monoplayer.data.EqualizerStore
import com.monoplayer.data.LibraryStore
import com.monoplayer.data.toMediaItem
import com.monoplayer.widget.PlayerWidget

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Позволяет перематывать MP3 и AAC без таблицы позиций внутри файла.
        val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)

        EqualizerStore.load(this)

        val player = ExoPlayer.Builder(this, SoundRenderersFactory(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        // Нажатие на уведомление открывает приложение.
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                PlayerWidget.show(this@PlaybackService, player)
            }
        })

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(Resumption())
            .build()
        running = true
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        running = false
        PlayerWidget.showIdle(this)
        super.onDestroy()
    }

    /** Play с виджета, наушников или экрана блокировки при закрытом приложении. */
    private inner class Resumption : MediaSession.Callback {
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val items = LibraryStore(this@PlaybackService).load().map { it.toMediaItem() }
            return if (items.isEmpty()) {
                Futures.immediateFailedFuture(UnsupportedOperationException("Библиотека пуста"))
            } else {
                Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items, 0, 0L))
            }
        }
    }

    companion object {
        /** Жив ли сервис: тогда виджет показывает то, что играет. */
        var running = false
            private set
    }
}
