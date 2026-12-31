package io.github.sub2sabz.mobgit.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.sin

/** How the three shapes of the mark behave; each mood tells the user something. */
enum class Mood { ASSEMBLE, WORKING, RESTING, HAPPY, WORRIED }

/** The Mobgit mark (triangle, pillar, circle), drawn from the original artwork coordinates. */
@Composable
fun Mark(mood: Mood, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onBackground) {
    val entry = remember(mood) { Animatable(if (mood == Mood.ASSEMBLE || mood == Mood.HAPPY) 0f else 1f) }
    LaunchedEffect(mood) {
        if (mood == Mood.ASSEMBLE) entry.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
        if (mood == Mood.HAPPY) entry.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 180f))
    }
    val loop = rememberInfiniteTransition(label = "mark")
    val phase by loop.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (mood == Mood.WORKING) 1200 else 4200, easing = LinearEasing)),
        label = "phase",
    )
    Canvas(modifier) {
        val unit = minOf(size.width / 1630f, size.height / 1420f)
        translate((size.width - 1630f * unit) / 2f, (size.height - 1420f * unit) / 2f) {
            scale(unit, unit, pivot = Offset.Zero) {
                translate(-97f, -124f) { shapes(mood, entry.value, phase, color) }
            }
        }
    }
}

private fun DrawScope.shapes(mood: Mood, entry: Float, phase: Float, color: Color) {
    fun wave(offset: Float) = sin((phase + offset) * 2 * PI).toFloat()
    val amp = when (mood) { Mood.WORKING -> 70f; Mood.RESTING -> 16f; else -> 0f }
    val away = 1f - entry
    val triangle = Path().apply { moveTo(568.5f, 129f); lineTo(1036f, 1064f); lineTo(101f, 1064f); close() }

    translate(left = -600f * away, top = amp * wave(0f)) { drawPath(triangle, color, alpha = entry.coerceIn(0f, 1f)) }

    val shake = if (mood == Mood.WORRIED) 24f * wave(0f) * wave(0.13f) else 0f
    translate(left = shake, top = -900f * away + amp * wave(0.33f)) {
        drawRect(color, Offset(1196f, 137f), Size(178f, 787f), alpha = entry.coerceIn(0f, 1f))
    }
    // The circle drops in like a sun settling behind the building.
    val droop = if (mood == Mood.WORRIED) 60f else 0f
    translate(top = 700f * away + droop + amp * wave(0.66f)) {
        drawCircle(color, 274f, Offset(1448f, 1264f), alpha = entry.coerceIn(0f, 1f))
    }
}
