package com.decio.skipii

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

/**
 * The loading animation: a soft gear that melts into a petal flower and back while it turns (Material You style
 * shape morphing). Takes the same arguments as the round progress indicator it replaces ([strokeWidth] is unused).
 */
@Composable
fun MorphLoader(color: Color, modifier: Modifier = Modifier.size(32.dp), strokeWidth: Dp = 0.dp) {
    val transition = rememberInfiniteTransition(label = "morphLoader")
    val morph by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "morph",
    )
    val spin by transition.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "spin",
    )
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = minOf(size.width, size.height) / 2f
        val path = Path().apply { fillType = PathFillType.EvenOdd }
        val steps = 140
        for (i in 0..steps) {
            val a = (2.0 * PI * i / steps).toFloat()
            // Gear: eight rounded teeth. Petal: six broad lobes with a pinch between them.
            val gear = 0.80f + 0.16f * tanh(2.4f * cos(8f * a))
            val petal = 0.50f + 0.48f * abs(cos(3f * a)).let { it * it * (3f - 2f * it) }
            val rad = r * (gear + (petal - gear) * morph)
            val x = c.x + rad * cos(a)
            val y = c.y + rad * sin(a)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        path.addOval(androidx.compose.ui.geometry.Rect(c, r * 0.22f))
        rotate(spin, c) { drawPath(path, color) }
    }
}
