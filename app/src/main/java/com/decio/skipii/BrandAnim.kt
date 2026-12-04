package com.decio.skipii

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/**
 * The Su Tube name in Home's top left, with seven display animations. One plays whenever Home opens and again
 * every [REPLAY_MS] the app stays open; each time a different one (they take turns in a shuffled order).
 * Turned off with the system's "remove animations".
 */
private const val REPLAY_MS = 30L * 60_000L

enum class BrandAnimation(val ms: Int) {
    PopIn(900), Wave(1100), Shine(1200), Flip(1100), Dash(1000), Jelly(1100), Drop(1200);

    companion object {
        private var queue = emptyList<BrandAnimation>()
        private var last: BrandAnimation? = null

        /** The next one: every animation once, in a fresh random order, before any repeats (never the same twice in a row). */
        fun next(): BrandAnimation {
            if (queue.isEmpty()) {
                var order = entries.shuffled()
                if (order.first() == last) order = order.drop(1) + order.first()
                queue = order
            }
            return queue.first().also { queue = queue.drop(1); last = it }
        }
    }
}

// ── Easings (t in 0..1) ───────────────────────────────────────────────────────

private fun outBack(t: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val x = t - 1f
    return 1f + c3 * x * x * x + c1 * x * x
}

private fun outCubic(t: Float): Float = 1f - (1f - t).pow(3)

private fun outBounce(t: Float): Float {
    val n = 7.5625f
    val d = 2.75f
    return when {
        t < 1f / d -> n * t * t
        t < 2f / d -> { val x = t - 1.5f / d; n * x * x + 0.75f }
        t < 2.5f / d -> { val x = t - 2.25f / d; n * x * x + 0.9375f }
        else -> { val x = t - 2.625f / d; n * x * x + 0.984375f }
    }
}

/** Letter [i] of [n]: its own 0..1 stretch of [t], the letters starting one after the other and each taking [span] of the whole. */
private fun stagger(t: Float, i: Int, n: Int, span: Float): Float {
    val start = if (n <= 1) 0f else i.toFloat() / (n - 1) * (1f - span)
    return ((t - start) / span).coerceIn(0f, 1f)
}

/** The logo: the mark and the name. [title] is split into letters only while an animation runs. */
@Composable
fun BrandLogo(title: String, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val progress = remember { Animatable(0f) }
    var running by remember { mutableIntStateOf(-1) }
    LaunchedEffect(reduced) {
        if (reduced) return@LaunchedEffect
        while (true) {
            val kind = BrandAnimation.next()
            running = kind.ordinal
            progress.snapTo(0f)
            progress.animateTo(1f, tween(kind.ms, easing = LinearEasing))
            running = -1
            delay(REPLAY_MS)
        }
    }
    val kind = BrandAnimation.entries.getOrNull(running)
    val t = { progress.value }
    val letters = title.toList()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dp = density.density

    val shine = if (kind == BrandAnimation.Shine) Modifier
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            // A soft diagonal band sweeping left to right across the mark and the name.
            val x = (-0.3f + 1.6f * outCubic(t())) * size.width
            val band = size.height * 2.2f
            drawRect(
                brush = Brush.linearGradient(
                    0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.85f), 1f to Color.Transparent,
                    start = Offset(x - band / 2, 0f), end = Offset(x + band / 2, size.height),
                ),
                blendMode = BlendMode.SrcAtop,
            )
        } else Modifier

    Row(modifier.then(shine), verticalAlignment = Alignment.CenterVertically) {
        BrandMark(
            Modifier.graphicsLayer {
                transformOrigin = TransformOrigin.Center
                val p = t()
                when (kind) {
                    BrandAnimation.PopIn -> { val s = outBack(p.coerceIn(0f, 1f)); scaleX = s; scaleY = s; alpha = (p * 4f).coerceAtMost(1f) }
                    BrandAnimation.Wave -> translationY = -abs(sin(p * 2f * PI.toFloat())) * 9f * dp * (1f - p)
                    BrandAnimation.Flip -> { rotationY = 360f * outCubic(p); cameraDistance = 14f * dp }
                    BrandAnimation.Dash -> { translationX = -90f * dp * (1f - outBack(p.coerceIn(0f, 1f))); alpha = (p * 5f).coerceAtMost(1f) }
                    BrandAnimation.Jelly -> {
                        val w = sin(p * 3f * PI.toFloat()) * (1f - p) * 0.35f
                        scaleX = 1f + w; scaleY = 1f - w
                    }
                    BrandAnimation.Drop -> { translationY = -70f * dp * (1f - outBounce(p)); alpha = (p * 6f).coerceAtMost(1f) }
                    else -> {}
                }
            },
        )
        Spacer(Modifier.width(9.dp))
        if (kind == null) {
            BrandName(title)
        } else {
            Row(horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
                letters.forEachIndexed { i, ch ->
                    BrandLetter(ch) {
                        graphicsLayer {
                            val p = t()
                            when (kind) {
                                BrandAnimation.PopIn -> { val s = outBack(stagger(p, i, letters.size, 0.6f)); scaleX = s; scaleY = s; alpha = s.coerceIn(0f, 1f) }
                                BrandAnimation.Wave -> {
                                    val l = stagger(p, i, letters.size, 0.45f)
                                    translationY = -sin(l * PI.toFloat()) * 12f * dp
                                }
                                BrandAnimation.Shine -> alpha = 1f
                                BrandAnimation.Flip -> { val l = stagger(p, i, letters.size, 0.5f); alpha = l; translationX = 18f * dp * (1f - outCubic(l)) }
                                BrandAnimation.Dash -> { val l = stagger(p, i, letters.size, 0.4f); alpha = (l * 3f).coerceAtMost(1f); translationX = -14f * dp * (1f - outCubic(l)) }
                                BrandAnimation.Jelly -> {
                                    val l = stagger(p, i, letters.size, 0.7f)
                                    val w = sin(l * 3f * PI.toFloat()) * (1f - l) * 0.3f
                                    scaleX = 1f - w; scaleY = 1f + w
                                }
                                BrandAnimation.Drop -> { val l = stagger(p, i, letters.size, 0.6f); translationY = -50f * dp * (1f - outBounce(l)); alpha = (l * 6f).coerceAtMost(1f) }
                                null -> {}
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrandLetter(ch: Char, layer: Modifier.() -> Modifier) {
    Text(
        text = ch.toString(),
        modifier = Modifier.layer(),
        fontFamily = RoundedHeavy,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 31.sp,
        letterSpacing = (-1.3).sp,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun BrandName(title: String) {
    Text(
        text = title,
        fontFamily = RoundedHeavy,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 31.sp,
        letterSpacing = (-1.3).sp,
        maxLines = 1,
    )
}
