package com.monoplayer.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monoplayer.domain.Release

data class UpdateState(
    val release: Release,
    /** null: не качается; иначе доля от 0 до 1. */
    val progress: Float? = null,
    val failed: Boolean = false
)

@Composable
fun UpdateBanner(update: UpdateState?, onInstall: () -> Unit, onLater: () -> Unit) {
    // Помним последнее значение, чтобы плашка не пустела во время исчезновения.
    var last by remember { mutableStateOf(update) }
    if (update != null) last = update

    AnimatedVisibility(
        visible = update != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
    ) {
        val shown = last ?: return@AnimatedVisibility
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(16.dp)
        ) {
            Text("Доступна новая версия", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            // Сверху в описании главное, после строки "---" всё подробно.
            val summary = shown.release.notes.substringBefore("\n---").trim()
            val details = shown.release.notes.substringAfter("\n---", "").trim()
            var expanded by remember { mutableStateOf(false) }
            if (summary.isNotEmpty()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (details.isNotEmpty()) {
                TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(0.dp)) {
                    Text("Подробнее", fontWeight = FontWeight.Bold)
                }
            }
            if (expanded) {
                AlertDialog(
                    onDismissRequest = { expanded = false },
                    confirmButton = { TextButton(onClick = { expanded = false }) { Text("Понятно") } },
                    title = { Text("Что нового") },
                    text = { Text("$summary\n\n$details", Modifier.verticalScroll(rememberScrollState())) }
                )
            }
            val progress = shown.progress
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
                Text("Скачиваем: ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            } else {
                if (shown.failed) {
                    Text("Не удалось скачать. Попробуй ещё раз.", fontWeight = FontWeight.Bold)
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = onInstall) { Text("Скачать и установить") }
                    TextButton(onClick = onLater) { Text("Позже") }
                }
            }
        }
    }
}
