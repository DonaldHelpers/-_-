package com.monoplayer.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monoplayer.data.EqualizerStore
import com.monoplayer.domain.EqSettings
import kotlin.math.roundToInt

private const val RANGE = 12f

@Composable
fun EqualizerScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var settings by remember {
        EqualizerStore.load(context)
        mutableStateOf(EqualizerStore.current)
    }
    // Любое изменение включает эквалайзер, чтобы его было слышно.
    fun apply(changed: EqSettings) {
        settings = changed
        EqualizerStore.save(context, changed)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) { detectTapGestures() }
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Закрыть эквалайзер") }
            Text(
                "Эквалайзер",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(start = 8.dp)
            )
            Switch(settings.enabled, { apply(settings.copy(enabled = it)) })
        }

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EqSettings.PRESETS.forEach { (name, gains) ->
                FilterChip(
                    selected = settings.gains == gains,
                    onClick = { apply(settings.copy(enabled = true, gains = gains)) },
                    label = { Text(name) }
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Curve(settings) { band, gain ->
            apply(settings.copy(enabled = true, gains = settings.gains.toMutableList().also { it[band] = gain }))
        }
        Row(Modifier.fillMaxWidth()) {
            EqSettings.FREQUENCIES.forEachIndexed { index, frequency ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (frequency < 1000) "$frequency" else "${frequency / 1000}к",
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center
                    )
                    val gain = settings.gains[index].roundToInt()
                    Text(
                        if (gain > 0) "+$gain" else "$gain",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Text("Усиление баса: ${settings.bass.roundToInt()} дБ", fontWeight = FontWeight.Bold)
        Slider(
            value = settings.bass,
            onValueChange = { apply(settings.copy(enabled = true, bass = it.roundToInt().toFloat())) },
            valueRange = 0f..RANGE
        )
    }
}

/** Десять вертикальных ползунков, соединённых плавной кривой. */
@Composable
private fun Curve(settings: EqSettings, onChange: (Int, Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val ink = MaterialTheme.colorScheme.onSurface
    val alpha = if (settings.enabled) 1f else 0.4f

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(260.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val count = EqSettings.FREQUENCIES.size
                    // Полоса выбирается в момент касания и не меняется при движении.
                    val band = (down.position.x / size.width * count).toInt().coerceIn(0, count - 1)
                    val edge = 14.dp.toPx()
                    fun set(y: Float) {
                        val part = ((y - edge) / (size.height - edge * 2)).coerceIn(0f, 1f)
                        change(band, (RANGE - part * RANGE * 2).roundToInt().toFloat())
                    }
                    set(down.position.y)
                    down.consume()
                    do {
                        val event = awaitPointerEvent()
                        event.changes.firstOrNull { it.id == down.id }?.let {
                            set(it.position.y)
                            it.consume()
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val edge = 14.dp.toPx()
        val cell = size.width / settings.gains.size
        val points = settings.gains.mapIndexed { index, gain ->
            Offset(cell * index + cell / 2, edge + (RANGE - gain) / (RANGE * 2) * (size.height - edge * 2))
        }
        points.forEach {
            drawLine(ink.copy(alpha = 0.15f), Offset(it.x, edge), Offset(it.x, size.height - edge), 4.dp.toPx(), StrokeCap.Round)
        }
        drawLine(ink.copy(alpha = 0.2f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())

        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.zipWithNext { a, b ->
                val middle = (a.x + b.x) / 2
                cubicTo(middle, a.y, middle, b.y, b.x, b.y)
            }
        }
        drawPath(line, ink.copy(alpha = alpha), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        points.forEach { drawCircle(ink.copy(alpha = alpha), 9.dp.toPx(), it) }
    }
}
