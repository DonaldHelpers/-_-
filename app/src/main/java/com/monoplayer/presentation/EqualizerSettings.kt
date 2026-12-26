package com.monoplayer.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monoplayer.service.PlaybackService

@Composable
fun EqualizerSettingsDialog(onDismiss: () -> Unit) {
    val count = remember { PlaybackService.equalizerBandCount() }
    val range = remember { PlaybackService.equalizerBandRange() }
    val levels = remember {
        mutableStateListOf<Float>().apply {
            repeat(count) { add(PlaybackService.equalizerBandLevel(it).toFloat()) }
        }
    }
    var enabled by remember { mutableStateOf(PlaybackService.isEqualizerEnabled()) }
    val presets = remember { PlaybackService.equalizerPresets() }
    var showPresets by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Эквалайзер") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Включён")
                    Switch(checked = enabled, onCheckedChange = {
                        enabled = it
                        PlaybackService.setEqualizerEnabled(it)
                    })
                }
                if (count == 0) {
                    Text(
                        "Запусти воспроизведение, чтобы настроить звук.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    if (presets.isNotEmpty()) {
                        TextButton(onClick = { showPresets = !showPresets }) {
                            Text("Предустановки")
                        }
                        if (showPresets) {
                            presets.forEachIndexed { index, name ->
                                TextButton(onClick = {
                                    PlaybackService.useEqualizerPreset(index)
                                    levels.indices.forEach {
                                        levels[it] = PlaybackService.equalizerBandLevel(it).toFloat()
                                    }
                                    showPresets = false
                                }) { Text(name) }
                            }
                        }
                    }
                    levels.indices.forEach { index ->
                        Column {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(PlaybackService.equalizerFrequency(index), style = MaterialTheme.typography.labelMedium)
                                Text("%+.1f дБ".format(levels[index] / 100f), style = MaterialTheme.typography.labelMedium)
                            }
                            Slider(
                                value = levels[index],
                                onValueChange = { value ->
                                    levels[index] = value
                                    PlaybackService.setEqualizerBandLevel(index, value.toInt())
                                },
                                valueRange = range.first.toFloat()..range.last.toFloat(),
                                enabled = enabled
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}
