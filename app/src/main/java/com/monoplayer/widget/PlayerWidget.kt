package com.monoplayer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.media3.common.Player
import androidx.media3.session.MediaButtonReceiver
import com.monoplayer.MainActivity
import com.monoplayer.R
import com.monoplayer.data.LibraryStore
import com.monoplayer.service.PlaybackService

/** Компактный плеер на главном экране (и на экране блокировки, где Android это разрешает). */
class PlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (!PlaybackService.running) showIdle(context)
        else last?.let { render(context, it) } ?: showIdle(context)
    }

    private data class Shown(val title: String, val artist: String, val artwork: String?, val playing: Boolean)

    companion object {
        private var last: Shown? = null

        fun show(context: Context, player: Player) {
            val item = player.currentMediaItem ?: return showIdle(context)
            val data = item.mediaMetadata
            val playing = player.playWhenReady &&
                player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
            val shown = Shown(
                data.title?.toString().orEmpty(),
                data.artist?.toString().orEmpty(),
                data.artworkUri?.toString(),
                playing
            )
            if (shown != last) render(context, shown)
        }

        /** Пока ничего не играет, стоит первая песня из списка. */
        fun showIdle(context: Context) {
            val first = LibraryStore(context).load().firstOrNull()
            render(
                context,
                if (first == null) Shown("Mono Player", "Добавь музыку в приложении", null, false)
                else Shown(first.title, first.artist, first.artworkUrl?.substringBefore('?'), false)
            )
        }

        fun libraryChanged(context: Context) {
            if (!PlaybackService.running) showIdle(context)
        }

        private fun render(context: Context, shown: Shown) {
            last = shown
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return

            val views = RemoteViews(context.packageName, R.layout.widget_player)
            views.setTextViewText(R.id.widget_title, shown.title)
            views.setTextViewText(R.id.widget_artist, shown.artist)
            val cover = shown.artwork?.let { cover(it) }
            if (cover != null) views.setImageViewBitmap(R.id.widget_cover, cover)
            else views.setImageViewResource(R.id.widget_cover, R.drawable.ic_launcher_foreground)
            views.setImageViewResource(
                R.id.widget_play,
                if (shown.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )

            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            views.setOnClickPendingIntent(R.id.widget_play, button(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            views.setOnClickPendingIntent(R.id.widget_previous, button(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
            views.setOnClickPendingIntent(R.id.widget_next, button(context, KeyEvent.KEYCODE_MEDIA_NEXT))
            manager.updateAppWidget(ids, views)
        }

        private fun button(context: Context, key: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, key))
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            // Play умеет запускать плеер с нуля, это делает приёмник Media3.
            return if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                intent.setClass(context, MediaButtonReceiver::class.java)
                PendingIntent.getBroadcast(context, key, intent, flags)
            } else {
                intent.setClass(context, PlaybackService::class.java)
                PendingIntent.getService(context, key, intent, flags)
            }
        }

        private fun cover(url: String): Bitmap? = runCatching {
            val path = Uri.parse(url).path ?: return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            options.inSampleSize = maxOf(1, minOf(options.outWidth, options.outHeight) / 200)
            options.inJustDecodeBounds = false
            val source = BitmapFactory.decodeFile(path, options) ?: return null
            val side = minOf(source.width, source.height)
            val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
            val result = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            Canvas(result).drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), side / 6f, side / 6f, paint)
            result
        }.getOrNull()
    }
}
