package com.monoplayer.data

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.monoplayer.domain.Track

fun Track.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id)
        .setUri(Uri.parse(audioUrl))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                // Плеер на экране блокировки не открывает адрес файла с "?v=".
                .setArtworkUri(artworkUrl?.substringBefore('?')?.let(Uri::parse))
                .build()
        )
        .build()
