package com.monoplayer.presentation

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Переключатель, капля выделения перетекает между вариантами. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    BoxWithConstraints(
        modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.07f))
            .padding(3.dp)
    ) {
        val cell = maxWidth / options.size
        val start by animateDpAsState(cell * selected, spring(dampingRatio = 0.6f, stiffness = 400f), label = "drop")
        Box(
            Modifier
                .offset(x = start)
                .width(cell)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(ink.copy(alpha = 0.13f))
                .border(1.dp, ink.copy(alpha = 0.22f), CircleShape)
        )
        Row {
            options.forEachIndexed { index, text ->
                Box(
                    Modifier.width(cell).fillMaxHeight().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelect(index) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (index == selected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
