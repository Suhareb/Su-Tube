package com.decio.skipii

import android.content.Context
import android.content.SharedPreferences
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.pow
import kotlin.math.roundToInt

/** One of the five Looks sliders. 0..100; [NEUTRAL] (50) leaves the picture as it was, except saturation/vibrance/contrast scale around it. */
enum class LookAxis(val title: String) { Brightness("Brightness"), Exposure("Exposure"), Contrast("Contrast"), Saturation("Saturation"), Vibrance("Vibrance") }

/** A named set of the five values, one tap. */
class LookProfile(val name: String, val brightness: Int, val exposure: Int, val contrast: Int, val saturation: Int, val vibrance: Int)

/**
 * Looks: colour adjustments on the video picture only (not the controls). Five sliders from 0 to 100, 50 being "as
 * it is"; the picture is filtered by a colour matrix on the video's TextureView. Kept between videos until reset.
 */
object Looks {
    const val NEUTRAL = 50
    val profiles = listOf(
        LookProfile("Default", 50, 50, 50, 50, 50),
        LookProfile("Vivid", 52, 50, 58, 66, 72),
        LookProfile("Cinema", 46, 46, 64, 42, 40),
        LookProfile("Soft", 55, 52, 40, 46, 52),
        LookProfile("Night", 38, 42, 56, 44, 50),
        LookProfile("Mono", 50, 50, 56, 0, 50),
    )

    private var prefs: SharedPreferences? = null
    private val values = LookAxis.values().associateWith { mutableFloatStateOf(NEUTRAL.toFloat()) }

    fun init(context: Context) {
        val p = context.getSharedPreferences("looks", Context.MODE_PRIVATE)
        prefs = p
        LookAxis.values().forEach { values.getValue(it).floatValue = p.getInt(it.name, NEUTRAL).toFloat().coerceIn(0f, 100f) }
    }

    fun value(axis: LookAxis): Float = values.getValue(axis).floatValue

    fun set(axis: LookAxis, v: Float) {
        values.getValue(axis).floatValue = v.coerceIn(0f, 100f)
    }

    /** Stores the current values (called when a drag ends or a profile is picked). */
    fun save() {
        val e = prefs?.edit() ?: return
        LookAxis.values().forEach { e.putInt(it.name, value(it).roundToInt()) }
        e.apply()
    }

    fun apply(p: LookProfile) {
        set(LookAxis.Brightness, p.brightness.toFloat())
        set(LookAxis.Exposure, p.exposure.toFloat())
        set(LookAxis.Contrast, p.contrast.toFloat())
        set(LookAxis.Saturation, p.saturation.toFloat())
        set(LookAxis.Vibrance, p.vibrance.toFloat())
        save()
    }

    fun reset() = apply(profiles[0])

    /** The profile whose five values are the current ones, if any. */
    fun currentProfile(): LookProfile? = profiles.firstOrNull { p ->
        value(LookAxis.Brightness).roundToInt() == p.brightness && value(LookAxis.Exposure).roundToInt() == p.exposure &&
            value(LookAxis.Contrast).roundToInt() == p.contrast && value(LookAxis.Saturation).roundToInt() == p.saturation &&
            value(LookAxis.Vibrance).roundToInt() == p.vibrance
    }

    val isDefault: Boolean get() = LookAxis.values().all { value(it).roundToInt() == NEUTRAL }

    /** Row-major 4x5: n applied first, then m. */
    private fun mul(m: FloatArray, n: FloatArray): FloatArray {
        val r = FloatArray(20)
        for (i in 0 until 4) {
            for (j in 0 until 5) {
                var s = 0f
                for (k in 0 until 4) s += m[i * 5 + k] * n[k * 5 + j]
                if (j == 4) s += m[i * 5 + 4]
                r[i * 5 + j] = s
            }
        }
        return r
    }

    private fun scale(s: Float) = floatArrayOf(s, 0f, 0f, 0f, 0f, 0f, s, 0f, 0f, 0f, 0f, 0f, s, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    private fun offset(t: Float) = floatArrayOf(1f, 0f, 0f, 0f, t, 0f, 1f, 0f, 0f, t, 0f, 0f, 1f, 0f, t, 0f, 0f, 0f, 1f, 0f)
    private fun saturation(s: Float): FloatArray {
        val r = 0.2126f; val g = 0.7152f; val b = 0.0722f
        val i = 1f - s
        return floatArrayOf(
            r * i + s, g * i, b * i, 0f, 0f,
            r * i, g * i + s, b * i, 0f, 0f,
            r * i, g * i, b * i + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** The five sliders as one colour matrix: exposure, brightness, contrast, then saturation (vibrance as a gentler extra). */
    fun matrix(): FloatArray {
        val exposure = 2f.pow((value(LookAxis.Exposure) - NEUTRAL) / 50f)
        val brightness = (value(LookAxis.Brightness) - NEUTRAL) / 50f * 64f
        val contrast = 0.4f + value(LookAxis.Contrast) * 0.012f
        val sat = value(LookAxis.Saturation) / 50f
        val vib = 1f + (value(LookAxis.Vibrance) - NEUTRAL) / 50f * 0.5f
        var m = scale(exposure)
        m = mul(offset(brightness), m)
        m = mul(offset(127.5f * (1f - contrast)), mul(scale(contrast), m))
        return mul(saturation(sat * vib), m)
    }

    /** The look as a render effect for the video's layer (Android 12+). */
    @androidx.annotation.RequiresApi(31)
    fun effect(): androidx.compose.ui.graphics.RenderEffect =
        android.graphics.RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix(matrix()))).asComposeRenderEffect()

    /** Before Android 12: the colour filter on the video's TextureView (null paint when there is none). */
    fun applyTo(view: View) {
        if (android.os.Build.VERSION.SDK_INT >= 31) return
        val tv = view as? TextureView ?: return
        val paint = if (isDefault) null else Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(matrix())) }
        tv.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
    }
}

/** The looks button's icon: a rainbow disc. */
@Composable
fun RainbowIcon(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val colors = listOf(Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF00C7BE), Color(0xFF0A84FF), Color(0xFFAF52DE), Color(0xFFFF2D55), Color(0xFFFF3B30))
        drawCircle(Brush.sweepGradient(colors, center = Offset(this.size.width / 2f, this.size.height / 2f)))
    }
}

/**
 * The Looks panel: profiles, five sliders and a reset. [onDragging] tells the player to hide everything but the
 * picture while a slider is held; the panel itself fades but stays composed, so the drag carries on.
 */
@Composable
fun LooksPanel(onDragging: (Boolean) -> Unit, hidden: Boolean, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier
            .graphicsLayer { alpha = if (hidden) 0f else 1f }
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RainbowIcon(20.dp)
            Spacer(Modifier.width(8.dp))
            Text("Looks", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            Text(
                "Reset", color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).clickable(enabled = !Looks.isDefault) { Looks.reset() }.padding(horizontal = 10.dp, vertical = 6.dp)
                    .graphicsLayer { alpha = if (Looks.isDefault) 0.4f else 1f },
            )
            Icon(
                Icons.Rounded.Close, "Close", tint = Color.White,
                modifier = Modifier.size(32.dp).clip(CircleShape).clickable { onClose() }.padding(6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val current = Looks.currentProfile()
            Looks.profiles.forEach { p ->
                val on = current === p
                Text(
                    p.name,
                    color = if (on) c.onPrimary else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(CircleShape)
                        .background(if (on) c.primary else Color.White.copy(alpha = 0.14f))
                        .clickable { Looks.apply(p) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            LookAxis.values().forEach { axis ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(axis.title, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(78.dp))
                    Slider(
                        value = Looks.value(axis),
                        onValueChange = { onDragging(true); Looks.set(axis, it) },
                        onValueChangeFinished = { onDragging(false); Looks.save() },
                        valueRange = 0f..100f,
                        modifier = Modifier.weight(1f).height(36.dp),
                    )
                    Text(
                        Looks.value(axis).roundToInt().toString(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(30.dp),
                    )
                }
            }
        }
    }
}

/**
 * Which of the fullscreen player's controls sit on the bar (pinned, the default) and which are tucked into one
 * settings button. Per control, in the "fullscreen_controls" prefs.
 */
enum class FsControl(val key: String, val title: String) {
    Speed("speed", "Playback speed"),
    Captions("captions", "Captions"),
    Audio("audio", "Audio track"),
    Quality("quality", "Quality"),
    Pip("pip", "Picture-in-picture"),
    Autoplay("autoplay", "Autoplay next"),
    Looks("looks", "Looks"),
}

object FullscreenControls {
    private var prefs: SharedPreferences? = null
    private val pins = FsControl.values().associateWith { mutableStateOf(true) }

    fun init(context: Context) {
        val p = context.getSharedPreferences("fullscreen_controls", Context.MODE_PRIVATE)
        prefs = p
        FsControl.values().forEach { pins.getValue(it).value = p.getBoolean("pin_" + it.key, true) }
    }

    /** True: the control sits on the bar. False: it is inside the settings button. */
    fun pinned(c: FsControl): Boolean = pins.getValue(c).value

    fun pin(c: FsControl, on: Boolean) {
        pins.getValue(c).value = on
        prefs?.edit()?.putBoolean("pin_" + c.key, on)?.apply()
    }
}
