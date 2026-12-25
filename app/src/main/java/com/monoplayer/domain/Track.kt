package com.monoplayer.domain

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val audioUrl: String,
    val album: String? = null,
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
    /** Цвет обложки (ARGB) для подсветки экрана плеера. */
    val accent: Int? = null,
    val isFavorite: Boolean = false
) {
    val hasArtist: Boolean get() = artist != UNKNOWN_ARTIST

    companion object {
        const val UNKNOWN_ARTIST = "Неизвестный исполнитель"
    }
}
