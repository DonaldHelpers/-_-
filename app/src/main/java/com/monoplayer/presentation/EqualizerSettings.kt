package com.monoplayer.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.monoplayer.service.PlaybackService
import kotlinx.coroutines.delay

@Composable
fun PlayerSettingsDialog(
    onlineSearch: Boolean,
    onOnlineSearchChange: (Boolean) -> Unit,
    onEqualizer: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Поиск обложек и текстов", style = MaterialTheme.typography.titleSmall)
                        Text("Загрузка данных из сети", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = onlineSearch, onCheckedChange = onOnlineSearchChange)
                }
                TextButton(onClick = onEqualizer) { Text("Открыть эквалайзер") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

@Composable
fun EqualizerSettingsDialog(onDismiss: () -> Unit) {
    var count by remember { mutableStateOf(PlaybackService.equalizerBandCount()) }
    val range = remember { PlaybackService.equalizerBandRange() }
    val levels = remember { mutableStateListOf<Float>() }
    var enabled by remember { mutableStateOf(PlaybackService.isEqualizerEnabled()) }
    var presets by remember { mutableStateOf(PlaybackService.equalizerPresets()) }
    var showPresets by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (count == 0) {
            delay(250)
            count = PlaybackService.equalizerBandCount()
            presets = PlaybackService.equalizerPresets()
            enabled = PlaybackService.isEqualizerEnabled()
        }
        if (levels.isEmpty()) {
            repeat(count) { levels.add(PlaybackService.equalizerBandLevel(it).toFloat()) }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f)
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Эквалайзер", style = MaterialTheme.typography.headlineSmall)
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
                        "Эквалайзер подключится к аудиосессии после запуска музыки.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    TextButton(onClick = { showPresets = !showPresets }) {
                        Text(if (showPresets) "Скрыть пресеты" else "Пресеты")
                    }
                    if (showPresets) {
                        presets.forEachIndexed { index, name ->
                            TextButton(onClick = {
                                PlaybackService.useEqualizerPreset(index)
                                levels.indices.forEach { levels[it] = PlaybackService.equalizerBandLevel(it).toFloat() }
                                showPresets = false
                            }) { Text(name) }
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
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Готово") }
            }
        }
    }
}
