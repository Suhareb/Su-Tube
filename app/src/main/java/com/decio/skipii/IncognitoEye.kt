package com.decio.skipii

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.random.Random

/**
 * The Incognito button's eye. Incognito off: an open eye that blinks now and then (sometimes twice, as eyes do). Incognito on:
 * the lids close and stay closed, the lashes turning down. Drawn, not an icon: an almond of two lids, an iris with a
 * ring and a pupil clipped by the lids (so a blink really covers it), a highlight, a crease above and lashes along the top lid.
 */
@Composable
fun IncognitoEye(closed: Boolean, tint: Color, modifier: Modifier = Modifier, width: Dp = 30.dp) {
    val reduced = rememberReducedMotion()
    // 1 = open, 0 = shut; and how far the shut lid has settled into its downward bow.
    val open = remember { Animatable(if (closed) 0f else 1f) }
    val bow = remember { Animatable(if (closed) 1f else 0f) }
    LaunchedEffect(closed, reduced) {
        if (closed) {
            if (reduced) { open.snapTo(0f); bow.snapTo(1f) }
            else {
                open.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
                bow.animateTo(1f, tween(160, easing = FastOutSlowInEasing))
            }
        } else {
            if (reduced) { bow.snapTo(0f); open.snapTo(1f); return@LaunchedEffect }
            bow.animateTo(0f, tween(120))
            open.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
            while (true) {
                delay(Random.nextLong(2600L, 5200L))
                val twice = Random.nextInt(4) == 0
                repeat(if (twice) 2 else 1) {
                    open.animateTo(0f, tween(90, easing = LinearEasing))
                    open.animateTo(1f, tween(150, easing = FastOutSlowInEasing))
                    if (twice) delay(120L)
                }
            }
        }
    }
    Canvas(modifier.size(width).aspectRatio(1.6f)) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h * 0.52f
        val left = w * 0.03f
        val right = w * 0.97f
        val o = open.value
        val b = bow.value
        val lift = h * 0.50f * o          // how far the top lid rises above the corners' line
        val drop = h * 0.40f * o          // how far the bottom lid sags below it
        val sag = h * 0.17f * b           // a shut eye's line bows downward
        val stroke = (w * 0.065f).coerceAtLeast(1.4f)

        // The upper and lower lid curves (cubic Béziers between the two corners).
        val topC1 = Offset(w * 0.27f, cy - lift * 1.30f + sag)
        val topC2 = Offset(w * 0.73f, cy - lift * 1.30f + sag)
        val botC1 = Offset(w * 0.27f, cy + drop * 1.30f + sag)
        val botC2 = Offset(w * 0.73f, cy + drop * 1.30f + sag)
        val corner = Offset(left, cy)
        val farCorner = Offset(right, cy)

        val almond = Path().apply {
            moveTo(corner.x, corner.y)
            cubicTo(topC1.x, topC1.y, topC2.x, topC2.y, farCorner.x, farCorner.y)
            cubicTo(botC2.x, botC2.y, botC1.x, botC1.y, corner.x, corner.y)
            close()
        }

        if (o > 0.04f) {
            // The eyeball inside the lids: a faint white, the iris and pupil clipped to the opening.
            clipPath(almond) {
                drawPath(almond, tint.copy(alpha = 0.10f))
                val irisR = h * 0.36f
                val ic = Offset(cx, cy + h * 0.02f)
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.62f)), center = ic, radius = irisR), irisR, ic)
                // Fine lines from the pupil outward (the iris's fibres).
                for (k in 0 until 14) {
                    val a = k * (Math.PI * 2 / 14).toFloat()
                    val c = kotlin.math.cos(a); val s = kotlin.math.sin(a)
                    drawLine(tint.copy(alpha = 0.35f), ic + Offset(c, s) * (irisR * 0.40f), ic + Offset(c, s) * (irisR * 0.92f), strokeWidth = stroke * 0.18f)
                }
                drawCircle(tint, irisR, ic, style = Stroke(stroke * 0.5f))     // the limbal ring
                drawCircle(tint, irisR * 0.42f, ic)                           // the pupil
                drawCircle(Color.White.copy(alpha = 0.92f), irisR * 0.17f, ic + Offset(-irisR * 0.30f, -irisR * 0.34f)) // the highlight
                // The upper lid's shadow on the eyeball.
                drawPath(almond, Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent), startY = cy - lift * 1.1f, endY = cy), alpha = 0.9f)
            }
        }

        // The lids.
        val upper = Path().apply {
            moveTo(corner.x, corner.y)
            cubicTo(topC1.x, topC1.y, topC2.x, topC2.y, farCorner.x, farCorner.y)
        }
        val lower = Path().apply {
            moveTo(corner.x, corner.y)
            cubicTo(botC1.x, botC1.y, botC2.x, botC2.y, farCorner.x, farCorner.y)
        }
        drawPath(upper, tint, style = Stroke(stroke * (1f + 0.35f * b), cap = StrokeCap.Round))
        if (o > 0.05f) drawPath(lower, tint.copy(alpha = 0.85f), style = Stroke(stroke * 0.8f, cap = StrokeCap.Round))

        // The crease above an open lid.
        if (o > 0.3f) {
            val crease = Path().apply {
                moveTo(w * 0.16f, cy - h * 0.10f)
                cubicTo(w * 0.32f, cy - lift * 1.62f, w * 0.68f, cy - lift * 1.62f, w * 0.84f, cy - h * 0.10f)
            }
            drawPath(crease, tint.copy(alpha = 0.40f * o), style = Stroke(stroke * 0.5f, cap = StrokeCap.Round))
        }

        // Lashes along the top lid: up and outward when open, hanging down when shut.
        val count = 7
        for (k in 0 until count) {
            val t = 0.10f + 0.80f * k / (count - 1)
            val u = 1f - t
            val p = Offset(
                u * u * u * corner.x + 3 * u * u * t * topC1.x + 3 * u * t * t * topC2.x + t * t * t * farCorner.x,
                u * u * u * corner.y + 3 * u * u * t * topC1.y + 3 * u * t * t * topC2.y + t * t * t * farCorner.y,
            )
            val side = (t - 0.5f) * 2f // -1 at the near corner, +1 at the far one
            // Open: straight out from the lid, fanned. Shut: down, fanned the same way.
            val dir = Offset(side * 0.75f, -1f * (1f - 2f * b)).let { v -> val m = hypot(v.x, v.y).coerceAtLeast(0.001f); Offset(v.x / m, v.y / m) }
            val len = h * (0.20f - 0.05f * kotlin.math.abs(side)) * (0.55f + 0.45f * (1f - o * 0.0f))
            drawLine(tint, p, p + dir * len, strokeWidth = stroke * 0.55f, cap = StrokeCap.Round)
        }
    }
}
