package com.monoplayer.service

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.Equalizer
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
import com.monoplayer.data.LibraryStore
import com.monoplayer.data.toMediaItem
import com.monoplayer.link.Cast
import com.monoplayer.widget.PlayerWidget

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var equalizer: Equalizer? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Позволяет перематывать MP3 и AAC без таблицы позиций внутри файла.
        val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)

        val player = ExoPlayer.Builder(this, DefaultMediaSourceFactory(this, extractors))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        runCatching {
            equalizer?.release()
            equalizer = Equalizer(0, player.audioSessionId).apply { enabled = equalizerEnabled }
            attachEqualizer(equalizer)
        }

        // Нажатие на уведомление открывает приложение.
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        Cast.attach(player)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                PlayerWidget.show(this@PlaybackService, player)
                Cast.onPlayerEvents()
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
        Cast.detach()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        runCatching { equalizer?.release() }
        equalizer = null
        attachEqualizer(null)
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
        private var equalizerEnabled = true
        private var activeEqualizer: Equalizer? = null

        /** Жив ли сервис: тогда виджет показывает то, что играет. */
        var running = false
            private set

        fun equalizerBandCount(): Int = runCatching { activeEqualizer?.numberOfBands?.toInt() ?: 0 }.getOrDefault(0)
        fun equalizerBandRange(): IntRange = runCatching {
            val range = activeEqualizer?.bandLevelRange ?: return@runCatching -1500..1500
            range[0].toInt()..range[1].toInt()
        }.getOrDefault(-1500..1500)
        fun equalizerBandLevel(index: Int): Int = runCatching { activeEqualizer?.getBandLevel(index.toShort())?.toInt() ?: 0 }.getOrDefault(0)
        fun equalizerFrequency(index: Int): String = runCatching {
            val hz = (activeEqualizer?.getCenterFreq(index.toShort()) ?: 0) / 1000
            if (hz >= 1000) "%.1f кГц".format(hz / 1000f) else "$hz Гц"
        }.getOrDefault("")
        fun setEqualizerBandLevel(index: Int, level: Int) {
            runCatching { activeEqualizer?.setBandLevel(index.toShort(), level.coerceIn(-1500, 1500).toShort()) }
        }
        fun setEqualizerEnabled(enabled: Boolean) {
            equalizerEnabled = enabled
            runCatching { activeEqualizer?.enabled = enabled }
        }
        fun isEqualizerEnabled(): Boolean = runCatching { activeEqualizer?.enabled ?: equalizerEnabled }.getOrDefault(equalizerEnabled)
        fun equalizerPresets(): List<String> = runCatching {
            val effect = activeEqualizer ?: return@runCatching emptyList()
            (0 until effect.numberOfPresets.toInt()).map { effect.getPresetName(it.toShort()) }
        }.getOrDefault(emptyList())
        fun useEqualizerPreset(index: Int) { runCatching { activeEqualizer?.usePreset(index.toShort()) } }
        private fun attachEqualizer(effect: Equalizer?) { activeEqualizer = effect }
    }
}
