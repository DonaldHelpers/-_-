package com.monoplayer.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val POINTS = 90

/** Цифры одной линией в поле 100×140: одинаковое число точек позволяет перетекать одной в другую. */
private fun sample(draw: Path.() -> Unit): List<Offset> {
    val measure = PathMeasure()
    measure.setPath(Path().apply(draw), false)
    return List(POINTS) { measure.getPosition(measure.length * it / (POINTS - 1)) }
}

private fun digits(): List<List<Offset>> = listOf(
    sample {
        moveTo(26f, 36f)
        cubicTo(40f, 30f, 52f, 22f, 60f, 12f)
        lineTo(60f, 128f)
    },
    sample {
        moveTo(18f, 40f)
        cubicTo(20f, 2f, 82f, 2f, 82f, 42f)
        cubicTo(82f, 66f, 56f, 88f, 18f, 128f)
        lineTo(86f, 128f)
    },
    sample {
        moveTo(20f, 30f)
        cubicTo(32f, 4f, 82f, 4f, 80f, 38f)
        cubicTo(80f, 60f, 62f, 68f, 42f, 68f)
        cubicTo(66f, 68f, 84f, 80f, 84f, 100f)
        cubicTo(84f, 136f, 30f, 142f, 16f, 112f)
    }
)

/** Отсчёт 3-2-1 перед первой строкой: тройка перетекает в двойку, двойка в единицу. */
@Composable
fun Countdown(seconds: Int?, modifier: Modifier = Modifier) {
    var last by remember { mutableIntStateOf(3) }
    val shape = remember { Animatable(3f) }
    val glyphs = remember { digits() }
    val color = MaterialTheme.colorScheme.onSurface

    LaunchedEffect(seconds) {
        val next = seconds ?: return@LaunchedEffect
        // Перетекаем только по порядку; после перемотки цифра появляется сразу.
        if (next == last - 1) {
            last = next
            shape.animateTo(next.toFloat(), tween(450, easing = FastOutSlowInEasing))
        } else {
            last = next
            shape.snapTo(next.toFloat())
        }
    }

    AnimatedVisibility(
        visible = seconds != null,
        modifier = modifier,
        enter = fadeIn() + scaleIn(initialScale = 0.6f),
        exit = fadeOut() + scaleOut(targetScale = 1.4f)
    ) {
        Canvas(
            Modifier
                .padding(8.dp)
                .size(50.dp, 70.dp)
                .semantics { contentDescription = last.toString() }
        ) {
            val value = shape.value.coerceIn(1f, 3f)
            val low = value.toInt().coerceAtMost(2)
            val from = glyphs[low - 1]
            val to = glyphs[low]
            val part = value - low
            val unit = size.width / 100f
            val path = Path()
            for (i in 0 until POINTS) {
                val x = (from[i].x + (to[i].x - from[i].x) * part) * unit
                val y = (from[i].y + (to[i].y - from[i].y) * part) * unit
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(15f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
