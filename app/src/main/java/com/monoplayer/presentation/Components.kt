package com.monoplayer.presentation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.monoplayer.domain.AudioLevels

@Composable
fun Cover(url: String?, shape: Shape, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(maxWidth * 0.4f)
        )
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun PlayPauseIcon(isPlaying: Boolean, tint: Color, size: Dp) {
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            (scaleIn(initialScale = 0.4f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.4f) + fadeOut())
        },
        label = "playPause"
    ) { playing ->
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "Пауза" else "Играть",
            tint = tint,
            modifier = Modifier.size(size)
        )
    }
}

/** Три столбика у играющего трека: бас, середина и верха того, что звучит сейчас. */
@Composable
fun Equalizer(isPlaying: Boolean, color: Color, modifier: Modifier = Modifier) {
    val bars = remember { FloatArray(3) }
    var frame by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying) {
        do {
            withFrameNanos { time ->
                val levels = AudioLevels.now(System.nanoTime())
                for (i in bars.indices) {
                    val target = if (isPlaying) levels[i] * levels[i] else 0f
                    // Взлетает на ударе сразу, опускается плавно.
                    bars[i] += (target - bars[i]) * if (target > bars[i]) 0.7f else 0.15f
                }
                frame = time
            }
        } while (isPlaying || bars.any { it > 0.01f })
    }

    Canvas(modifier.size(18.dp)) {
        frame // перерисовка на каждый кадр
        val width = size.width / 5
        bars.forEachIndexed { index, level ->
            val bar = size.height * (0.15f + 0.85f * level.coerceIn(0f, 1f))
            drawRoundRect(
                color = color,
                topLeft = Offset(index * width * 2, size.height - bar),
                size = Size(width, bar),
                cornerRadius = CornerRadius(width / 2)
            )
        }
    }
}
