package com.monoplayer.domain

data class Track(
    val id: String,
    val title: String,
    val artist: String,

    val audioUrl: String? = null,
    val artworkUrl: String? = null,

    val album: String? = null,
    val durationMs: Long = 0L,

    val source: String = "local",
    val lyrics: String? = null,

    val isFavorite: Boolean = false
)
