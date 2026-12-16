package com.decio.skipii

import android.content.Context
import android.graphics.Bitmap
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import java.lang.ref.WeakReference
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/**
 * Ambient mode: the video's own colours glow behind it. A tiny copy of the picture (32 by 18 pixels) is taken from the
 * video's TextureView a few times a second and drawn large and blurred behind the player: over the status bar and the
 * area round the stage, and in the black bars beside or above a video that doesn't fill the screen. Settings can turn it off.
 */
object Ambient {
    private var prefs: android.content.SharedPreferences? = null
    var enabled by mutableStateOf(true)
        private set
    /** The latest small picture; null before the first one. */
    var frame by mutableStateOf<ImageBitmap?>(null)
        private set
    /** The picture is dark overall (the status bar's icons go white over it). */
    var dark by mutableStateOf(true)
        private set
    private var view: WeakReference<TextureView>? = null

    fun init(context: Context) {
        val p = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        prefs = p
        enabled = p.getBoolean("ambient_mode", true)
    }

    fun choose(on: Boolean) {
        enabled = on
        prefs?.edit()?.putBoolean("ambient_mode", on)?.apply()
        if (!on) frame = null
    }

    fun attached(v: TextureView) { view = WeakReference(v) }
    fun detached(v: TextureView) { if (view?.get() === v) view = null }

    /** Takes pictures while it runs (cancel it to stop): quickly while playing, now and then when paused. */
    suspend fun run(playing: () -> Boolean) {
        while (coroutineContext.isActive) {
            val v = view?.get()
            if (enabled && v != null && v.isAvailable && v.isAttachedToWindow && v.width > 0) {
                val bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
                val ok = runCatching { v.getBitmap(bitmap) }.isSuccess
                if (ok) {
                    var sum = 0f
                    val row = IntArray(32)
                    // Luminance of the top rows: that's what sits under the status bar.
                    for (y in 0 until 4) {
                        bitmap.getPixels(row, 0, 32, 0, y, 32, 1)
                        row.forEach { px ->
                            sum += (0.2126f * ((px shr 16) and 255) + 0.7152f * ((px shr 8) and 255) + 0.0722f * (px and 255)) / 255f
                        }
                    }
                    dark = sum / (32 * 4) < 0.55f
                    frame = bitmap.asImageBitmap()
                }
            }
            delay(if (playing()) 200L else 1000L)
        }
    }
}

/** The glow: the small picture stretched over the box, blurred (where the phone can: Android 12 and up) and dimmed a little. */
@Composable
fun AmbientGlow(modifier: Modifier = Modifier, dim: Float = 0.2f) {
    val f = Ambient.frame
    if (!Ambient.enabled || f == null) return
    Box(modifier.clipToBounds()) {
        Image(
            f, null,
            Modifier.fillMaxSize().graphicsLayer { scaleX = 1.25f; scaleY = 1.25f }.blur(36.dp, BlurredEdgeTreatment.Unbounded),
            contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium,
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
    }
}
