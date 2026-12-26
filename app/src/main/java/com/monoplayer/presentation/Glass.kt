package com.monoplayer.presentation

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** То, что видно сквозь стекло. Стеклянные элементы не должны лежать внутри источника. */
class GlassBackdrop(val layer: GraphicsLayer) {
    var position by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

fun Modifier.glassSource(backdrop: GlassBackdrop): Modifier =
    onGloballyPositioned { backdrop.position = it.positionInRoot() }
        .drawWithContent {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        }

/**
 * Оптика выпуклой капли: к краю лучи отклоняются всё сильнее и сжимают фон,
 * середина чуть увеличивает, под пальцем вздувается линза. Блики считаются
 * по нормали поверхности и поворачиваются за пальцем.
 */
private const val LENS = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float depth;
uniform float line;
uniform float2 touch;
uniform float press;

float box(float2 p) {
    float2 q = abs(p) - (size * 0.5 - radius);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

half4 main(float2 coord) {
    float2 p = coord - size * 0.5;
    float inside = max(-box(p), 0.0);
    float2 normal = float2(
        box(p + float2(1.0, 0.0)) - box(p - float2(1.0, 0.0)),
        box(p + float2(0.0, 1.0)) - box(p - float2(0.0, 1.0))
    );
    normal = normal / max(length(normal), 0.001);
    float bend = 1.0 - clamp(inside / depth, 0.0, 1.0);

    float2 point = size * 0.5 + p * 0.92 - normal * bend * bend * depth * 1.7;
    float2 away = coord - touch;
    float reach = max(min(size.x, size.y) * 0.6, depth * 2.0);
    float near = exp(-dot(away, away) / (reach * reach)) * press;
    point -= away * near * 0.3;
    half4 color = content.eval(clamp(point, float2(0.5), size - 0.5));

    float2 toTouch = touch - size * 0.5;
    float2 light = normalize(mix(float2(-0.55, -0.83), toTouch / max(length(toTouch), 1.0), press * 0.8));
    float facing = dot(normal, light);
    float edge = 1.0 - smoothstep(0.0, line * 2.0, inside);
    float sharp = edge * (0.18 + 0.95 * pow(abs(facing), 3.0));
    float soft = bend * bend * bend * pow(max(facing, 0.0), 2.0) * 0.35;
    float shade = bend * bend * pow(max(-facing, 0.0), 2.0) * 0.18;
    float glow = near * 0.45;

    color.rgb *= half(1.0 - shade);
    color.rgb += half3(half(sharp + soft + glow));
    return min(color, half4(1.0));
}
"""

@RequiresApi(33)
private class Lens {
    private val shader = RuntimeShader(LENS)

    fun effect(
        width: Float,
        height: Float,
        radius: Float,
        depth: Float,
        line: Float,
        touch: Offset,
        press: Float,
        blur: Float
    ): RenderEffect {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("depth", depth)
        shader.setFloatUniform("line", line)
        shader.setFloatUniform("touch", touch.x, touch.y)
        shader.setFloatUniform("press", press)
        return RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(shader, "content"),
            RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        )
    }
}

@RequiresApi(31)
private fun blurEffect(blur: Float): RenderEffect =
    RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)

/**
 * Жидкое стекло: преломление фона и блики по форме капли; при касании
 * элемент слегка растёт, тянется за пальцем и подсвечивается под ним.
 * На Android 12 без преломления, на более старых просто полупрозрачная плашка.
 */
@Composable
fun Modifier.glass(backdrop: GlassBackdrop?, corner: Dp, frost: Dp = 1.5.dp): Modifier {
    val dark = isSystemInDarkTheme()
    val glassLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(0f) }
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var position by remember { mutableStateOf(Offset.Zero) }
    // Если графический драйвер не примет шейдер, останется обычное размытие.
    val lens: Any? = remember {
        if (Build.VERSION.SDK_INT >= 33) runCatching { Lens() }.getOrNull() else null
    }
    val bouncy = spring<Offset>(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)

    return this
        .onGloballyPositioned { position = it.positionInRoot() }
        .graphicsLayer {
            val grow = 1f + 0.05f * press.value
            val limit = 24.dp.toPx()
            val x = (pull.value.x / limit).coerceIn(-1f, 1f)
            val y = (pull.value.y / limit).coerceIn(-1f, 1f)
            scaleX = grow + 0.05f * kotlin.math.abs(x)
            scaleY = grow + 0.05f * kotlin.math.abs(y)
            translationX = x * 5.dp.toPx()
            translationY = y * 5.dp.toPx()
        }
        .pointerInput(Unit) {
            // Только наблюдаем за пальцем: нажатия достаются содержимому.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                finger = down.position
                scope.launch { press.animateTo(1f, spring(0.5f, Spring.StiffnessMedium)) }
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change != null) {
                        finger = change.position
                        scope.launch { pull.snapTo(change.position - down.position) }
                    }
                } while (event.changes.any { it.pressed })
                scope.launch { press.animateTo(0f, spring(0.4f, Spring.StiffnessLow)) }
                scope.launch { pull.animateTo(Offset.Zero, bouncy) }
            }
        }
        .clip(RoundedCornerShape(corner))
        .drawWithContent {
            val radius = minOf(corner.toPx(), size.minDimension / 2)
            var refracted = false
            val glow = press.value.coerceIn(0f, 1f)
            if (backdrop != null && Build.VERSION.SDK_INT >= 31 && size.minDimension >= 1f) {
                glassLayer.record {
                    translate(backdrop.position.x - position.x, backdrop.position.y - position.y) {
                        drawLayer(backdrop.layer)
                    }
                }
                val blur = frost.toPx()
                glassLayer.renderEffect = if (Build.VERSION.SDK_INT >= 33 && lens is Lens) {
                    refracted = true
                    val depth = minOf(24.dp.toPx(), size.minDimension * 0.42f)
                    lens.effect(size.width, size.height, radius, depth, 1.dp.toPx(), finger, glow, blur)
                        .asComposeRenderEffect()
                } else {
                    blurEffect(maxOf(blur, 8.dp.toPx())).asComposeRenderEffect()
                }
                drawLayer(glassLayer)
                // Почти прозрачно, чтобы преломление было видно; матовое только там, где мешает текст.
                val tint = if (frost > 4.dp) 0.5f else if (refracted) 0.1f else 0.3f
                drawRect((if (dark) Color.Black else Color.White).copy(alpha = tint))
            } else {
                drawRect((if (dark) Color(0xFF262628) else Color.White).copy(alpha = 0.92f))
            }
            drawRect(Color.White.copy(alpha = if (dark) 0.04f else 0.1f))
            if (!refracted && glow > 0.01f) {
                drawRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.35f * glow), Color.Transparent),
                        center = finger,
                        radius = maxOf(size.minDimension, 80.dp.toPx())
                    )
                )
            }
            drawContent()
            // Тонкая кромка; с шейдером блики уже посчитаны, нужен только контур.
            val rim = if (dark) Color.White else Color.Black
            drawRoundRect(
                brush = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.75f),
                    0.45f to rim.copy(alpha = 0.08f),
                    1f to Color.White.copy(alpha = 0.45f),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                ),
                cornerRadius = CornerRadius(radius),
                style = Stroke(if (refracted) 1.dp.toPx() else 2.dp.toPx()),
                alpha = if (refracted) 0.45f else 1f
            )
        }
}

@Composable
fun GlassButton(
    backdrop: GlassBackdrop?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    corner: Dp = 100.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier
            .glass(backdrop, corner)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center,
        content = content
    )
}
