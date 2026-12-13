package com.decio.skipii

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The two colours a channel's art gives: its profile picture's and its banner's strongest. */
data class ChannelAccent(val avatar: Color?, val banner: Color?)

private val cache = HashMap<String, ChannelAccent>()

/** The most telling colour of [bitmap]: the most common vivid hue (greys, near-black and near-white don't count). */
private fun dominant(bitmap: Bitmap): Color? {
    val small = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
    val weight = FloatArray(36)
    val hsv = FloatArray(3)
    val sum = Array(36) { FloatArray(3) }
    for (x in 0 until 48) for (y in 0 until 48) {
        val px = small.getPixel(x, y)
        if ((px ushr 24) < 200) continue
        android.graphics.Color.colorToHSV(px, hsv)
        if (hsv[1] < 0.25f || hsv[2] < 0.2f || hsv[2] > 0.97f) continue
        val bin = (hsv[0] / 10f).toInt().coerceIn(0, 35)
        val w = hsv[1] * hsv[1] * (0.4f + hsv[2])
        weight[bin] += w
        sum[bin][0] += hsv[0] * w; sum[bin][1] += hsv[1] * w; sum[bin][2] += hsv[2] * w
    }
    val best = weight.indices.maxByOrNull { weight[it] } ?: return null
    if (weight[best] < 4f) return null
    val w = weight[best]
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(sum[best][0] / w, sum[best][1] / w, sum[best][2] / w)))
}

private suspend fun colourOf(context: android.content.Context, url: String?): Color? {
    url ?: return null
    return runCatching {
        val result = context.imageLoader.execute(ImageRequest.Builder(context).data(url).allowHardware(false).size(160).build())
        val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return null
        withContext(Dispatchers.Default) { dominant(bitmap) }
    }.getOrNull()
}

private fun tone(base: Color, s: ClosedFloatingPointRange<Float>, v: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(base.toArgb(), hsv)
    hsv[1] = hsv[1].coerceIn(s.start, s.endInclusive)
    hsv[2] = v
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun on(c: Color) = if (c.luminance() > 0.5f) Color(0xFF1B1B1F) else Color.White

/** [base] recoloured with the channel's art: its primary tones from the profile picture, the secondary from the banner. */
fun ColorScheme.withChannel(accent: ChannelAccent): ColorScheme {
    val main = accent.avatar ?: accent.banner ?: return this
    val second = accent.banner ?: main
    val dark = surface.luminance() < 0.5f
    val primary = tone(main, 0.45f..0.85f, if (dark) 0.88f else 0.55f)
    val primaryContainer = if (dark) tone(main, 0.4f..0.7f, 0.32f) else tone(main, 0.12f..0.3f, 0.94f)
    val secondaryContainer = if (dark) tone(second, 0.3f..0.55f, 0.28f) else tone(second, 0.1f..0.25f, 0.92f)
    return copy(
        primary = primary, onPrimary = on(primary),
        primaryContainer = primaryContainer, onPrimaryContainer = on(primaryContainer),
        secondaryContainer = secondaryContainer, onSecondaryContainer = on(secondaryContainer),
        surfaceTint = primary,
    )
}

/** The channel's art colours (null until read, or when it has none). */
@Composable
fun rememberChannelAccent(details: ChannelDetails?): ChannelAccent? {
    val context = LocalContext.current
    val key = details?.id
    return produceState<ChannelAccent?>(key?.let { cache[it] }, key) {
        if (details == null || key == null) return@produceState
        cache[key]?.let { value = it; return@produceState }
        val found = ChannelAccent(colourOf(context, details.avatar), colourOf(context, details.banner))
        if (found.avatar != null || found.banner != null) { cache[key] = found; value = found }
    }.value
}
