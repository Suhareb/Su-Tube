package com.decio.skipii

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * Everything the person can change about how Skipii looks beyond the base theme (Settings › Customize):
 * colour roles, a gradient, animated effects and a background picture. All of it optional; the default
 * value of every field is "off / as before".
 */
data class LookConfig(
    /** Customize is on: it replaces Appearance's theme colours (light/dark stays Appearance's). Off: Appearance as before. */
    val enabled: Boolean = false,
    /** The palette's start colour (null: the phone's wallpaper colours, or the default theme where there are none). */
    val seed: String? = null,
    /** "standard", "vibrant", "muted" or "tonal" (surfaces tinted by the primary). */
    val variant: String = "standard",
    val primary: String? = null,
    val secondary: String? = null,
    val tertiary: String? = null,
    /** The highlight tone (selected chips, active pills): Material's primary container. */
    val accent: String? = null,
    val surface: String? = null,
    val background: String? = null,
    /** Text colour (all text without a colour of its own). */
    val text: String? = null,
    /** Comments panel, video page, tab bar and video cards take the picture / gradient through; see [panelOpacity]. */
    val panels: Boolean = true,
    /** How solid those panels are: 0 fully see-through, 1 the plain colour. */
    val panelOpacity: Float = 0.8f,
    /** Frosted glass: how much the picture / gradient / effects showing through a panel are blurred (0 = sharp; dp, Android 12+). */
    val panelBlur: Float = 0f,

    val gradientOn: Boolean = false,
    /** "linear", "radial" or "sweep". */
    val gradientType: String = "linear",
    val gradientColors: List<String> = listOf("#6C2BD9", "#D6005C"),
    val gradientAngle: Int = 135,
    val gradientIntensity: Float = 0.5f,
    /** True: the gradient is the page (opaque); false: it is laid over the page colour at [gradientIntensity]. */
    val gradientReplace: Boolean = false,

    val effectsOn: Boolean = false,
    val particles: Boolean = false,
    val stars: Boolean = false,
    val glitter: Boolean = false,
    val glow: Boolean = false,
    val flow: Boolean = false,
    val rain: Boolean = false,
    val snow: Boolean = false,
    val petals: Boolean = false,
    /** Draw the effects over the app rather than behind it. */
    val effectsOver: Boolean = false,
    /** With [effectsOver]: keep them off video thumbnails and the video itself. */
    val avoidMedia: Boolean = true,
    /** Also show them in Settings. */
    val effectsInSettings: Boolean = false,
    val speed: Float = 1f,
    val density: Float = 0.5f,
    val intensity: Float = 0.6f,
    val effectOpacity: Float = 0.7f,

    val imageOn: Boolean = false,
    val imageZoom: Float = 1f,
    val imageX: Float = 0f,
    val imageY: Float = 0f,
    val imageOpacity: Float = 1f,
    val imageDim: Float = 0.35f,
    /** 0 none, 1 soft, 2 strong. */
    val imageBlur: Int = 0,
    val imageTint: String? = null,
    val imageTintAmount: Float = 0.3f,
    /** Where the picture shows: "home", "search", "video", "other". */
    val imageSections: Set<String> = setOf("home", "search", "video", "other"),
    /** Theme colours taken from the picture. */
    val imageColors: Boolean = false,
    /** Never dim the picture below a level where text stays readable. */
    val readable: Boolean = true,

    /** Fewer, slower effects; no glow or moving gradient; 30 fps. */
    val performance: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("variant", variant)
        put("enabled", enabled)
        put("seed", seed ?: "")
        text?.let { put("text", it) }
        put("panels", panels); put("panelOpacity", panelOpacity.toDouble()); put("panelBlur", panelBlur.toDouble())
        put("rain", rain); put("snow", snow); put("petals", petals)
        put("effectsOver", effectsOver); put("avoidMedia", avoidMedia); put("effectsInSettings", effectsInSettings)
        primary?.let { put("primary", it) }
        secondary?.let { put("secondary", it) }
        tertiary?.let { put("tertiary", it) }
        accent?.let { put("accent", it) }
        surface?.let { put("surface", it) }
        background?.let { put("background", it) }
        put("gradientOn", gradientOn)
        put("gradientType", gradientType)
        put("gradientColors", JSONArray(gradientColors))
        put("gradientAngle", gradientAngle)
        put("gradientIntensity", gradientIntensity.toDouble())
        put("gradientReplace", gradientReplace)
        put("effectsOn", effectsOn)
        put("particles", particles); put("stars", stars); put("glitter", glitter); put("glow", glow); put("flow", flow)
        put("speed", speed.toDouble()); put("density", density.toDouble())
        put("intensity", intensity.toDouble()); put("effectOpacity", effectOpacity.toDouble())
        put("imageOn", imageOn)
        put("imageZoom", imageZoom.toDouble()); put("imageX", imageX.toDouble()); put("imageY", imageY.toDouble())
        put("imageOpacity", imageOpacity.toDouble()); put("imageDim", imageDim.toDouble())
        put("imageBlur", imageBlur)
        imageTint?.let { put("imageTint", it) }
        put("imageTintAmount", imageTintAmount.toDouble())
        put("imageSections", JSONArray(imageSections.toList()))
        put("imageColors", imageColors)
        put("readable", readable)
        put("performance", performance)
    }

    companion object {
        fun fromJson(j: JSONObject): LookConfig {
            val d = LookConfig()
            fun str(k: String) = if (j.has(k) && !j.isNull(k)) j.getString(k).takeIf { LookColors.parse(it) != null }?.let { LookColors.normal(it) } else null
            fun f(k: String, def: Float, lo: Float, hi: Float) = j.optDouble(k, def.toDouble()).toFloat().coerceIn(lo, hi)
            val stops = j.optJSONArray("gradientColors")?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> LookColors.parse(s) != null }?.let(LookColors::normal) }
            }.orEmpty().let { if (it.size >= 2) it.take(5) else d.gradientColors }
            val sections = j.optJSONArray("imageSections")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: d.imageSections
            val on = if (j.has("enabled")) j.optBoolean("enabled") else (j.optBoolean("gradientOn") || j.optBoolean("effectsOn") || j.optBoolean("imageOn"))
            return LookConfig(
                enabled = on, seed = str("seed"), text = str("text"),
                panels = j.optBoolean("panels", true), panelOpacity = f("panelOpacity", d.panelOpacity, 0f, 1f), panelBlur = f("panelBlur", d.panelBlur, 0f, 40f),
                rain = j.optBoolean("rain"), snow = j.optBoolean("snow"), petals = j.optBoolean("petals"),
                effectsOver = j.optBoolean("effectsOver"), avoidMedia = j.optBoolean("avoidMedia", true),
                effectsInSettings = j.optBoolean("effectsInSettings"),
                variant = j.optString("variant", d.variant).takeIf { it in setOf("standard", "vibrant", "muted", "tonal") } ?: d.variant,
                primary = str("primary"), secondary = str("secondary"), tertiary = str("tertiary"),
                accent = str("accent"), surface = str("surface"), background = str("background"),
                gradientOn = j.optBoolean("gradientOn"),
                gradientType = j.optString("gradientType", d.gradientType).takeIf { it in setOf("linear", "radial", "sweep") } ?: d.gradientType,
                gradientColors = stops,
                gradientAngle = j.optInt("gradientAngle", d.gradientAngle).coerceIn(0, 360),
                gradientIntensity = f("gradientIntensity", d.gradientIntensity, 0f, 1f),
                gradientReplace = j.optBoolean("gradientReplace"),
                effectsOn = j.optBoolean("effectsOn"),
                particles = j.optBoolean("particles"), stars = j.optBoolean("stars"), glitter = j.optBoolean("glitter"),
                glow = j.optBoolean("glow"), flow = j.optBoolean("flow"),
                speed = f("speed", d.speed, 0.2f, 3f), density = f("density", d.density, 0f, 1f),
                intensity = f("intensity", d.intensity, 0f, 1f), effectOpacity = f("effectOpacity", d.effectOpacity, 0.1f, 1f),
                imageOn = j.optBoolean("imageOn"),
                imageZoom = f("imageZoom", 1f, 1f, 3f), imageX = f("imageX", 0f, -1f, 1f), imageY = f("imageY", 0f, -1f, 1f),
                imageOpacity = f("imageOpacity", 1f, 0.1f, 1f), imageDim = f("imageDim", d.imageDim, 0f, 0.85f),
                imageBlur = j.optInt("imageBlur", 0).coerceIn(0, 2),
                imageTint = str("imageTint"), imageTintAmount = f("imageTintAmount", d.imageTintAmount, 0f, 0.8f),
                imageSections = sections, imageColors = j.optBoolean("imageColors"),
                readable = j.optBoolean("readable", true),
                performance = j.optBoolean("performance"),
            )
        }
    }
}

/** A theme the person saved (or a built-in one): the base palette seed plus the [LookConfig]. */
data class SavedLook(val name: String, val seed: String?, val look: LookConfig) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("skipii_theme", 1)
        put("name", name)
        if (seed != null) put("seed", seed)
        put("look", look.toJson())
    }

    companion object {
        fun fromJson(j: JSONObject): SavedLook? {
            val look = j.optJSONObject("look") ?: return null
            val seed = j.optString("seed", "").takeIf { LookColors.parse(it) != null }?.let(LookColors::normal)
            return SavedLook(j.optString("name", "Theme").take(40).ifBlank { "Theme" }, seed, LookConfig.fromJson(look))
        }
    }
}

object LookColors {
    fun parse(hex: String?): Color? {
        val h = hex?.trim()?.removePrefix("#") ?: return null
        if (!Regex("^[0-9a-fA-F]{6}$").matches(h)) return null
        return Color(android.graphics.Color.parseColor("#$h"))
    }

    fun normal(hex: String): String = "#" + hex.trim().removePrefix("#").uppercase()
    fun hexOf(c: Color): String = "#%06X".format(c.toArgb() and 0xFFFFFF)

    /** White or near-black, whichever reads better on [bg] (always opaque in, so WCAG contrast is defined). */
    fun onColorFor(bg: Color): Color {
        val b = bg.copy(alpha = 1f).toArgb()
        val light = ColorUtils.calculateContrast(android.graphics.Color.WHITE, b)
        val dark = ColorUtils.calculateContrast(0xFF111111.toInt(), b)
        return if (light >= dark) Color.White else Color(0xFF111111)
    }

    fun contrast(fg: Color, bg: Color): Double =
        ColorUtils.calculateContrast(fg.copy(alpha = 1f).toArgb(), bg.copy(alpha = 1f).toArgb())

    /** [fg] when it reads (4.5:1) on [bg], else the best of white / near-black. */
    fun ensure(fg: Color, bg: Color): Color = if (contrast(fg, bg) >= 4.5) fg else onColorFor(bg)

    fun saturate(c: Color, mul: Float): Color {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(c.toArgb(), hsl)
        hsl[1] = (hsl[1] * mul).coerceIn(0f, 1f)
        return Color(ColorUtils.HSLToColor(hsl))
    }
}

/** The look's state: persisted in the "look" preferences, applied by [SkipiiTheme], the page backgrounds and [LookEffects]. */
object Look {
    private var prefs: android.content.SharedPreferences? = null
    private var filesDir: java.io.File? = null
    private var raw: Bitmap? = null

    var cfg by mutableStateOf(LookConfig())
        private set
    val saved = mutableStateListOf<SavedLook>()

    /** The picked picture as drawn (blurred when asked), null when none. */
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    /** The picture's dominant colour, the seed of "colours from the picture". */
    var imageSeed by mutableStateOf<String?>(null)
        private set

    /** True while any layer paints over the page (headers turn translucent so it shows through). */
    val active: Boolean get() = cfg.enabled && (cfg.gradientOn || (cfg.imageOn && image != null))

    /** The panels (comments, video page, tab bar, cards) let the layers through. */
    val panelsOn: Boolean get() = active && cfg.panels

    /**
     * The seed the app's palette comes from. Customize off: Appearance's theme. On: Customize's own palette (or the
     * picture's, when asked), so Appearance's theme choice no longer shows; only its light/dark does.
     */
    val effectiveSeed: String?
        get() = when {
            !cfg.enabled -> ThemeSettings.seed
            cfg.imageColors && cfg.imageOn -> imageSeed ?: cfg.seed
            else -> cfg.seed
        }

    /** One clock for every animated layer, ticking only while something animates. */
    val clock = mutableLongStateOf(0L)

    /** Plain (non-state) values the draw code reads each frame. */
    @Volatile var windowSize: androidx.compose.ui.geometry.Size = androidx.compose.ui.geometry.Size.Zero
    @Volatile var section: String = "home"
    @Volatile var fxPrimary: Color = Color(0xFF6C2BD9)
    @Volatile var fxSecondary: Color = Color(0xFF9575CD)
    @Volatile var fxTertiary: Color = Color(0xFFD6005C)

    /** Video thumbnails and the video itself, where the effects keep clear (window coordinates). */
    val media = java.util.concurrent.ConcurrentHashMap<Any, Pair<String, androidx.compose.ui.geometry.Rect>>()
    @Volatile var activeLayer: String = "main"

    /** The rects the effects keep out of right now: the video, and the thumbnails of the screen that is on top (none under Settings). */
    fun keepClear(): List<androidx.compose.ui.geometry.Rect> {
        val top = activeLayer
        if (top == "none") return emptyList()
        return media.values.filter { it.first == "video" || it.first == top }.map { it.second }
    }

    fun anyEffect(k: LookConfig = cfg) = k.enabled && k.effectsOn && (k.particles || k.stars || k.glitter || k.glow || k.flow || k.rain || k.snow || k.petals)

    fun init(context: Context) {
        val p = context.getSharedPreferences("look", Context.MODE_PRIVATE).also { prefs = it }
        filesDir = context.filesDir
        val stored = runCatching { JSONObject(p.getString("cfg", "{}") ?: "{}") }.getOrDefault(JSONObject())
        cfg = runCatching { LookConfig.fromJson(stored) }.getOrDefault(LookConfig())
        // From before Customize had its own palette: it carries on with the theme that was showing.
        if (!stored.has("seed") && cfg.enabled) cfg = cfg.copy(seed = ThemeSettings.seed)
        saved.clear()
        runCatching {
            val a = JSONArray(p.getString("themes", "[]"))
            for (i in 0 until a.length()) SavedLook.fromJson(a.getJSONObject(i))?.let { saved.add(it) }
        }
        val file = java.io.File(context.filesDir, IMAGE_FILE)
        if (file.exists()) runCatching { raw = BitmapFactory.decodeFile(file.path) }
        if (raw == null && cfg.imageOn) cfg = cfg.copy(imageOn = false)
        rebuildImage()
    }

    fun update(change: (LookConfig) -> LookConfig) {
        val before = cfg
        val next = change(before)
        cfg = next
        prefs?.edit()?.putString("cfg", next.toJson().toString())?.apply()
        if (next.imageBlur != before.imageBlur) rebuildImage()
    }

    /** Copies [uri] into the app's storage, scaled to at most 1440 px on its long side; false if it isn't an image. */
    suspend fun importImage(context: Context, uri: android.net.Uri): Boolean {
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / sample > 2880) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
                val longSide = max(bmp.width, bmp.height)
                val fitted = if (longSide > 1440) {
                    val s = 1440f / longSide
                    Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
                } else bmp
                java.io.File(context.filesDir, IMAGE_FILE).outputStream().use { fitted.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                fitted
            }.getOrNull()
        } ?: return false
        raw = decoded
        rebuildImage()
        update { it.copy(imageOn = true) }
        return true
    }

    fun removeImage() {
        filesDir?.let { java.io.File(it, IMAGE_FILE).delete() }
        raw = null
        image = null
        imageSeed = null
        update { it.copy(imageOn = false, imageColors = false) }
    }

    val hasImage get() = raw != null

    private fun rebuildImage() {
        val src = raw
        if (src == null) { image = null; imageSeed = null; return }
        imageSeed = runCatching { dominantColor(src) }.getOrNull()
        val shown = when (cfg.imageBlur) {
            1 -> blurred(src, 14)
            2 -> blurred(src, 36)
            else -> src
        }
        image = shown.asImageBitmap()
    }

    /** A cheap blur: shrink hard, then let the bilinear upscale smooth it. */
    private fun blurred(src: Bitmap, divisor: Int): Bitmap {
        val w = (src.width / divisor).coerceAtLeast(8)
        val h = (src.height / divisor).coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        return Bitmap.createScaledBitmap(small, src.width, src.height, true)
    }

    /** Average of the picture's colours, weighted toward saturated, mid-light ones. */
    private fun dominantColor(src: Bitmap): String {
        val small = Bitmap.createScaledBitmap(src, 24, 24, true)
        var r = 0.0; var g = 0.0; var b = 0.0; var total = 0.0
        val hsl = FloatArray(3)
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val px = small.getPixel(x, y)
            ColorUtils.colorToHSL(px, hsl)
            val weight = 0.05 + hsl[1] * (1.0 - abs(hsl[2] - 0.5) * 1.6).coerceAtLeast(0.0)
            r += android.graphics.Color.red(px) * weight
            g += android.graphics.Color.green(px) * weight
            b += android.graphics.Color.blue(px) * weight
            total += weight
        }
        return "#%02X%02X%02X".format((r / total).toInt(), (g / total).toInt(), (b / total).toInt())
    }

    // ── Saved themes ──

    fun saveCurrent(name: String) {
        val entry = SavedLook(name.trim().take(40).ifBlank { "My theme" }, cfg.seed, cfg)
        val at = saved.indexOfFirst { it.name.equals(entry.name, ignoreCase = true) }
        if (at >= 0) saved[at] = entry else saved.add(entry)
        persistThemes()
    }

    fun delete(theme: SavedLook) {
        saved.remove(theme)
        persistThemes()
    }

    fun apply(theme: SavedLook) {
        update { theme.look.copy(enabled = true, seed = theme.seed, imageOn = theme.look.imageOn && hasImage, imageColors = theme.look.imageColors && hasImage) }
    }

    /** The theme as text, for sharing (the picture itself is not part of it). */
    fun export(): String = SavedLook("Skipii theme", cfg.seed, cfg).toJson().toString()

    fun import(text: String): Boolean {
        val theme = runCatching { SavedLook.fromJson(JSONObject(text.trim())) }.getOrNull() ?: return false
        apply(theme)
        return true
    }

    /** Customize back to nothing (and off): the app shows Appearance's theme again. */
    fun restoreOriginal() {
        removeImage()
        update { LookConfig() }
    }

    private fun persistThemes() {
        prefs?.edit()?.putString("themes", JSONArray(saved.map { it.toJson() }).toString())?.apply()
    }

    private const val IMAGE_FILE = "look_background.jpg"

    // ── Colours ──

    /** [cs] with the person's variant and colour overrides on top; contrast is kept readable throughout. */
    fun applyColors(cs: ColorScheme, dark: Boolean): ColorScheme {
        val k = cfg
        if (!k.enabled) return cs
        var s = cs
        val sat = when (k.variant) { "vibrant" -> 1.35f; "muted" -> 0.55f; else -> 1f }
        if (sat != 1f) {
            val primary = LookColors.saturate(s.primary, sat)
            val secondary = LookColors.saturate(s.secondary, sat)
            val tertiary = LookColors.saturate(s.tertiary, sat)
            val pc = LookColors.saturate(s.primaryContainer, sat)
            val sc = LookColors.saturate(s.secondaryContainer, sat)
            val tc = LookColors.saturate(s.tertiaryContainer, sat)
            s = s.copy(
                primary = primary, onPrimary = LookColors.onColorFor(primary),
                secondary = secondary, onSecondary = LookColors.onColorFor(secondary),
                tertiary = tertiary, onTertiary = LookColors.onColorFor(tertiary),
                primaryContainer = pc, onPrimaryContainer = LookColors.onColorFor(pc),
                secondaryContainer = sc, onSecondaryContainer = LookColors.onColorFor(sc),
                tertiaryContainer = tc, onTertiaryContainer = LookColors.onColorFor(tc),
            )
        }
        if (k.variant == "tonal") {
            s = s.copy(
                surfaceContainerLow = lerp(s.surface, s.primary, 0.05f),
                surfaceContainer = lerp(s.surface, s.primary, 0.08f),
                surfaceContainerHigh = lerp(s.surface, s.primary, 0.12f),
                surfaceContainerHighest = lerp(s.surface, s.primary, 0.16f),
            )
        }

        val bg = LookColors.parse(k.background)
        val sf = LookColors.parse(k.surface)
        if (bg != null || sf != null) {
            val page = bg ?: s.surface
            val onPage = LookColors.onColorFor(page)
            val cardBase = sf ?: page
            fun layer(a: Float) = lerp(cardBase, LookColors.onColorFor(cardBase), a)
            val low = if (sf != null) lerp(page, sf, 0.5f) else layer(0.03f)
            val container = if (sf != null) sf else layer(0.06f)
            val high = layer(if (sf != null) 0.06f else 0.09f)
            val highest = layer(if (sf != null) 0.12f else 0.13f)
            s = s.copy(
                background = page, surface = page, surfaceDim = page,
                onBackground = onPage, onSurface = onPage,
                onSurfaceVariant = LookColors.ensure(lerp(onPage, page, 0.3f), page),
                surfaceContainerLowest = page, surfaceContainerLow = low, surfaceContainer = container,
                surfaceContainerHigh = high, surfaceContainerHighest = highest,
                surfaceVariant = highest, surfaceBright = high,
            )
        }

        fun container(base: Color) = lerp(base, s.surface, if (dark) 0.62f else 0.8f)
        LookColors.parse(k.primary)?.let { p ->
            val pc = container(p)
            s = s.copy(primary = p, onPrimary = LookColors.onColorFor(p), primaryContainer = pc, onPrimaryContainer = LookColors.onColorFor(pc))
        }
        LookColors.parse(k.secondary)?.let { p ->
            val pc = container(p)
            s = s.copy(secondary = p, onSecondary = LookColors.onColorFor(p), secondaryContainer = pc, onSecondaryContainer = LookColors.onColorFor(pc))
        }
        LookColors.parse(k.tertiary)?.let { p ->
            val pc = container(p)
            s = s.copy(tertiary = p, onTertiary = LookColors.onColorFor(p), tertiaryContainer = pc, onTertiaryContainer = LookColors.onColorFor(pc))
        }
        LookColors.parse(k.accent)?.let { a ->
            s = s.copy(primaryContainer = a, onPrimaryContainer = LookColors.onColorFor(a))
        }
        LookColors.parse(k.text)?.let { t ->
            s = s.copy(onSurface = t, onBackground = t, onSurfaceVariant = lerp(t, s.surface, 0.25f))
        }
        return s
    }

    // ── Presets ──

    val presets: List<SavedLook> = listOf(
        SavedLook("Aurora night", "#6C2BD9", LookConfig(
            gradientOn = true, gradientType = "linear", gradientColors = listOf("#1B1464", "#6C2BD9", "#00B4D8"), gradientAngle = 160,
            gradientIntensity = 0.45f, effectsOn = true, stars = true, flow = true, density = 0.5f, intensity = 0.5f, effectOpacity = 0.6f,
        )),
        SavedLook("Sunset glow", "#F4511E", LookConfig(
            gradientOn = true, gradientType = "linear", gradientColors = listOf("#FF512F", "#DD2476", "#6A1B9A"), gradientAngle = 200,
            gradientIntensity = 0.4f, effectsOn = true, glow = true, density = 0.4f, effectOpacity = 0.5f,
        )),
        SavedLook("Ocean drift", "#0077B6", LookConfig(
            gradientOn = true, gradientType = "radial", gradientColors = listOf("#00B4D8", "#023E8A"), gradientAngle = 90,
            gradientIntensity = 0.5f, effectsOn = true, particles = true, density = 0.5f, speed = 0.8f, effectOpacity = 0.55f,
        )),
        SavedLook("Midnight glitter", "#8E24AA", LookConfig(
            variant = "vibrant", gradientOn = true, gradientColors = listOf("#0F0C29", "#302B63", "#24243E"), gradientAngle = 135,
            gradientReplace = true, effectsOn = true, glitter = true, stars = true, density = 0.6f, effectOpacity = 0.8f,
        )),
        SavedLook("Forest mist", "#2D6A4F", LookConfig(
            variant = "muted", gradientOn = true, gradientColors = listOf("#1B4332", "#52B788"), gradientAngle = 120,
            gradientIntensity = 0.35f, effectsOn = true, particles = true, glow = true, density = 0.3f, speed = 0.6f, effectOpacity = 0.45f,
        )),
        SavedLook("Winter snow", "#5C6BC0", LookConfig(
            variant = "muted", gradientOn = true, gradientColors = listOf("#1A237E", "#5C6BC0"), gradientAngle = 180,
            gradientIntensity = 0.4f, effectsOn = true, snow = true, density = 0.6f, speed = 0.8f, effectOpacity = 0.8f,
        )),
        SavedLook("Cherry petals", "#EC407A", LookConfig(
            gradientOn = true, gradientColors = listOf("#FCE4EC", "#F8BBD0"), gradientAngle = 160,
            gradientIntensity = 0.35f, effectsOn = true, petals = true, density = 0.5f, effectOpacity = 0.9f,
        )),
        SavedLook("Rainy night", "#37474F", LookConfig(
            variant = "muted", gradientOn = true, gradientColors = listOf("#0F2027", "#2C5364"), gradientAngle = 180,
            gradientReplace = true, effectsOn = true, rain = true, density = 0.6f, effectOpacity = 0.6f,
        )),
        SavedLook("Plain tonal", null, LookConfig(variant = "tonal")),
    )

    val gradientPresets: List<List<String>> = listOf(
        listOf("#6C2BD9", "#D6005C"),
        listOf("#FF512F", "#F09819"),
        listOf("#00B4D8", "#023E8A"),
        listOf("#11998E", "#38EF7D"),
        listOf("#0F0C29", "#302B63", "#24243E"),
        listOf("#FC5C7D", "#6A82FB"),
        listOf("#FFD200", "#F7971E"),
        listOf("#232526", "#414345"),
    )

    val extraPalettes: List<Pair<String, String>> = listOf(
        "Ocean" to "#0077B6", "Forest" to "#2D6A4F", "Sunset" to "#F4511E", "Lavender" to "#9575CD",
        "Mint" to "#26A69A", "Amber" to "#FFB300", "Slate" to "#546E7A", "Crimson" to "#C62828",
    )
}

/** [color] made as see-through as the panels are set to be (unchanged when the panels aren't themed). */
fun Color.panel(): Color = if (Look.panelsOn) copy(alpha = alpha * Look.cfg.panelOpacity) else this

/**
 * Fills with [color], then paints the person's gradient and picture over it for the part of the app named by
 * [section]. [backdrop] false leaves the page alone (Settings keeps its own colour); [effects] draws the animated layer
 * on it (behind the content) when the effects are set to sit behind.
 */
fun Modifier.pageBackground(color: Color, section: String = "other", backdrop: Boolean = true, effects: Boolean = false): Modifier = drawBehind {
    drawRect(color)
    if (backdrop && Look.active) drawLook(section, Look.cfg, Look.image, size)
    if (effects && Look.anyEffect()) drawEffects(Look.cfg, null)
}

/**
 * A panel (the comments, the video page): its own colour over the picture / gradient, drawn in the window's place so
 * the picture runs through every panel as one. The colour's see-through amount is the panels' opacity setting.
 */
fun Modifier.panelBackground(color: Color, section: String? = null, liveBackdrop: Boolean = false): Modifier = composed {
    if (!Look.panelsOn) {
        this.background(color)
    } else {
        var origin by remember { mutableStateOf(Offset.Zero) }
        val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
        // A panel that stands over a [backdropSource] asks it to keep a copy of the page while it is open and blurred.
        val wantsLive = liveBackdrop && Look.cfg.panelBlur > 0 && android.os.Build.VERSION.SDK_INT >= 31
        DisposableEffect(wantsLive) {
            if (wantsLive) Backdrop.wanted++
            onDispose { if (wantsLive) Backdrop.wanted-- }
        }
        this.onGloballyPositioned { origin = it.positionInWindow() }.drawBehind {
            drawRect(color.copy(alpha = 1f))
            val win = Look.windowSize
            val sectionName = section ?: Look.section
            // The picture / gradient and (when they sit behind the app) the effects, as seen through this panel.
            val backdrop: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
                if (win.width > 0f) clipRect(0f, 0f, size.width, size.height) {
                    translate(-origin.x, -origin.y) { drawLook(sectionName, Look.cfg, Look.image, win) }
                }
                if (!Look.cfg.effectsOver && Look.anyEffect() && win.width > 0f) clipRect(0f, 0f, size.width, size.height) {
                    translate(-origin.x, -origin.y) {
                        val old = drawContext.size
                        drawContext.size = win
                        drawEffects(Look.cfg, null)
                        drawContext.size = old
                    }
                }
            }
            val blurPx = Look.cfg.panelBlur.dp.toPx()
            if (blurPx > 0.5f && android.os.Build.VERSION.SDK_INT >= 31 && size.width > 0f && size.height > 0f) {
                layer.renderEffect = androidx.compose.ui.graphics.BlurEffect(blurPx, blurPx, androidx.compose.ui.graphics.TileMode.Clamp)
                layer.record {
                    backdrop()
                    // The live page behind (the details, the video's page) as it is right now, under the same blur.
                    val source = Backdrop.layer
                    if (liveBackdrop && source != null && Backdrop.valid) {
                        val shift = Backdrop.origin - origin
                        clipRect(0f, 0f, size.width, size.height) { translate(shift.x, shift.y) { drawLayer(source) } }
                    }
                }
                drawLayer(layer)
                drawRect(color.copy(alpha = color.alpha * Look.cfg.panelOpacity))
            } else {
                // Look first, then the colour over it, then the effects on top (as before).
                if (win.width > 0f) clipRect(0f, 0f, size.width, size.height) {
                    translate(-origin.x, -origin.y) { drawLook(sectionName, Look.cfg, Look.image, win) }
                }
                drawRect(color.copy(alpha = color.alpha * Look.cfg.panelOpacity))
                if (!Look.cfg.effectsOver && Look.anyEffect() && win.width > 0f) clipRect(0f, 0f, size.width, size.height) {
                    translate(-origin.x, -origin.y) {
                        val old = drawContext.size
                        drawContext.size = win
                        drawEffects(Look.cfg, null)
                        drawContext.size = old
                    }
                }
            }
        }
    }
}

/** Registers this thumbnail / video as a place the effects keep out of (when they're drawn over the app and told to). */
val LocalLookLayer = androidx.compose.runtime.staticCompositionLocalOf { "main" }

fun Modifier.lookMask(layer: String? = null): Modifier = composed {
    val k = Look.cfg
    val tag = layer ?: LocalLookLayer.current
    if (!(k.enabled && k.effectsOn && k.effectsOver && k.avoidMedia)) {
        this
    } else {
        val key = remember { Any() }
        DisposableEffect(key) { onDispose { Look.media.remove(key) } }
        this.onGloballyPositioned { if (it.isAttached) Look.media[key] = tag to it.boundsInWindow() }
    }
}

fun DrawScope.drawLook(section: String, cfg: LookConfig, image: ImageBitmap?, area: androidx.compose.ui.geometry.Size = size) {
    if (cfg.gradientOn) {
        val brush = gradientBrush(cfg, area)
        drawRect(brush, size = area, alpha = if (cfg.gradientReplace) 1f else cfg.gradientIntensity.coerceIn(0f, 1f))
    }
    if (cfg.imageOn && image != null && section in cfg.imageSections) {
        val w = area.width
        val h = area.height
        val scale = max(w / image.width, h / image.height) * cfg.imageZoom
        val dw = image.width * scale
        val dh = image.height * scale
        val left = -(dw - w) / 2f + cfg.imageX * (dw - w) / 2f
        val top = -(dh - h) / 2f + cfg.imageY * (dh - h) / 2f
        clipRect(0f, 0f, w, h) {
            drawImage(
                image,
                dstOffset = IntOffset(left.toInt(), top.toInt()),
                dstSize = IntSize(dw.toInt().coerceAtLeast(1), dh.toInt().coerceAtLeast(1)),
                alpha = cfg.imageOpacity,
            )
        }
        LookColors.parse(cfg.imageTint)?.let { drawRect(it, size = area, alpha = cfg.imageTintAmount) }
        val dim = if (cfg.readable) max(cfg.imageDim, 0.2f) else cfg.imageDim
        if (dim > 0f) drawRect(Color.Black, size = area, alpha = dim)
    }
}

private fun gradientBrush(cfg: LookConfig, size: androidx.compose.ui.geometry.Size): Brush {
    val colors = cfg.gradientColors.mapNotNull(LookColors::parse).let { if (it.size >= 2) it else listOf(Color(0xFF6C2BD9), Color(0xFFD6005C)) }
    val w = size.width
    val h = size.height
    val rad = Math.toRadians(cfg.gradientAngle.toDouble())
    val dx = cos(rad).toFloat()
    val dy = sin(rad).toFloat()
    return when (cfg.gradientType) {
        "radial" -> Brush.radialGradient(colors, center = Offset(w / 2f + dx * w * 0.25f, h / 2f + dy * h * 0.25f), radius = max(w, h) * 0.8f)
        "sweep" -> Brush.sweepGradient(colors + colors.first(), center = Offset(w / 2f + dx * w * 0.2f, h / 2f + dy * h * 0.2f))
        else -> {
            val half = (abs(dx) * w + abs(dy) * h) / 2f
            Brush.linearGradient(colors, start = Offset(w / 2f - dx * half, h / 2f - dy * half), end = Offset(w / 2f + dx * half, h / 2f + dy * half))
        }
    }
}

private fun frac(v: Float): Float = v - floor(v)
private fun hash(i: Int, k: Int): Float = frac(sin(i * 12.9898f + k * 78.233f) * 43758.547f)

private class Speck(val x: Float, val y: Float, val size: Float, val speed: Float, val phase: Float)

private val speckCache = HashMap<String, List<Speck>>()

private fun specks(kind: Int, count: Int): List<Speck> = synchronized(speckCache) {
    speckCache.getOrPut("$kind:$count") {
        val r = java.util.Random(kind * 101L + 7)
        List(count) { Speck(r.nextFloat(), r.nextFloat(), 0.6f + r.nextFloat(), 0.4f + r.nextFloat(), r.nextFloat() * 6.28f) }
    }
}

/**
 * The animated layer, drawn straight into [this] from the shared clock (no recomposition per frame): particles, stars,
 * glitter, glow, a moving gradient, rain, snow and falling petals, in any combination. With [keepOut] (the effects are over the
 * app) the video thumbnails and the video are cut out, so whatever falls into one is gone and nothing appears on one.
 */
fun DrawScope.drawEffects(cfg: LookConfig, keepOut: Collection<androidx.compose.ui.geometry.Rect>?, overApp: Boolean = false) {
    if (!Look.anyEffect(cfg)) return
    val perf = cfg.performance
    val density = (cfg.density * if (perf) 0.4f else 1f).coerceIn(0f, 1f)
    val t = Look.clock.longValue / 1_000_000_000f * cfg.speed
    val w = size.width
    val h = size.height
    val px = this.density
    val opacity = cfg.effectOpacity
    val strength = 0.5f + cfg.intensity
    val primary = Look.fxPrimary
    val tertiary = Look.fxTertiary
    val secondary = Look.fxSecondary
    val soft = lerp(primary, Color.White, 0.55f)
    val canvas = drawContext.canvas
    val cut = !keepOut.isNullOrEmpty()
    if (cut) {
        canvas.save()
        keepOut!!.forEach { r -> canvas.clipRect(r.left, r.top, r.right, r.bottom, androidx.compose.ui.graphics.ClipOp.Difference) }
    }
    if (cfg.flow && !perf && !overApp) {
        val colors = if (cfg.gradientOn) cfg.gradientColors.mapNotNull(LookColors::parse) else listOf(primary, tertiary, secondary)
        val a = t * 0.15f
        val dx = cos(a); val dy = sin(a)
        val half = (abs(dx) * w + abs(dy) * h) / 2f
        if (colors.size >= 2) {
            drawRect(
                Brush.linearGradient(colors, start = Offset(w / 2 - dx * half, h / 2 - dy * half), end = Offset(w / 2 + dx * half, h / 2 + dy * half)),
                alpha = 0.28f * opacity * strength,
            )
        }
    }
    if (cfg.glow && !perf && !overApp) {
        for (i in 0 until 3) {
            val cx = w * (0.5f + 0.38f * sin(t * (0.11f + 0.04f * i) + i * 2.1f))
            val cy = h * (0.5f + 0.38f * cos(t * (0.09f + 0.05f * i) + i * 1.3f))
            val r = max(w, h) * (0.45f + 0.1f * i) * strength.coerceAtMost(1.3f)
            val col = if (i == 1) tertiary else primary
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.35f * opacity), Color.Transparent), center = Offset(cx, cy), radius = r), radius = r, center = Offset(cx, cy))
        }
    }
    if (cfg.particles) {
        for (p in specks(1, (6 + 44 * density).toInt())) {
            val y = 1f - frac(p.y + t * 0.02f * p.speed)
            val x = p.x + sin(t * 0.4f * p.speed + p.phase) * 0.03f
            val twinkle = 0.45f + 0.55f * sin(t * 0.8f + p.phase)
            drawCircle(soft.copy(alpha = (opacity * 0.55f * twinkle).coerceIn(0f, 1f)), radius = p.size * 2.6f * px * strength, center = Offset(x * w, y * h))
        }
    }
    if (cfg.stars) {
        for (s in specks(2, (14 + 70 * density).toInt())) {
            val a = (0.25f + 0.75f * abs(sin(t * 0.7f * (0.4f + s.speed) + s.phase))) * opacity
            val c = Color.White.copy(alpha = a.coerceIn(0f, 1f))
            val r = (0.5f + s.size * 0.8f) * px * strength
            val at = Offset(s.x * w, s.y * h)
            drawCircle(c, radius = r, center = at)
            if (s.size > 1.1f) {
                drawLine(c.copy(alpha = c.alpha * 0.6f), Offset(at.x - r * 3f, at.y), Offset(at.x + r * 3f, at.y), strokeWidth = px * 0.8f)
                drawLine(c.copy(alpha = c.alpha * 0.6f), Offset(at.x, at.y - r * 3f), Offset(at.x, at.y + r * 3f), strokeWidth = px * 0.8f)
            }
        }
    }
    if (cfg.glitter) {
        val count = (6 + 30 * density).toInt()
        for (i in 0 until count) {
            val rate = 0.35f + hash(i, 1) * 0.5f
            val clock = t * rate + hash(i, 2) * 10f
            val cycle = floor(clock).toInt()
            val f = frac(clock)
            if (f > 0.22f) continue
            val env = sin(PI.toFloat() * f / 0.22f)
            val at = Offset(hash(i, cycle * 3 + 5) * w, hash(i, cycle * 3 + 6) * h)
            // Never spawns on a thumbnail or the video.
            if (cut && keepOut!!.any { it.contains(at) }) continue
            val c = Color.White.copy(alpha = (env * opacity).coerceIn(0f, 1f))
            val r = (2f + hash(i, 9) * 3f) * px * strength
            drawLine(c, Offset(at.x - r * 1.6f, at.y), Offset(at.x + r * 1.6f, at.y), strokeWidth = px * 1.1f)
            drawLine(c, Offset(at.x, at.y - r * 1.6f), Offset(at.x, at.y + r * 1.6f), strokeWidth = px * 1.1f)
            drawCircle(soft.copy(alpha = c.alpha), radius = r * 0.45f, center = at)
        }
    }
    if (cfg.rain) {
        val drop = lerp(primary, Color.White, 0.7f).copy(alpha = (opacity * 0.55f).coerceIn(0f, 1f))
        for (d in specks(3, (14 + 110 * density).toInt())) {
            val len = (12f + d.size * 14f) * px * strength
            val y = frac(d.y + t * 0.55f * (0.6f + d.speed)) * (h + len) - len
            val x = d.x * w - y * 0.12f
            drawLine(drop, Offset(x, y), Offset(x - len * 0.12f, y + len), strokeWidth = px * (0.8f + d.size * 0.5f))
        }
    }
    if (cfg.snow) {
        val flake = Color.White.copy(alpha = (opacity * 0.9f).coerceIn(0f, 1f))
        for (f in specks(4, (12 + 80 * density).toInt())) {
            val y = frac(f.y + t * 0.05f * (0.5f + f.speed)) * (h + 12 * px) - 6 * px
            val x = f.x * w + sin(t * 0.6f * f.speed + f.phase) * 16f * px
            drawCircle(flake, radius = (1.2f + f.size * 1.6f) * px * strength, center = Offset(x, y))
        }
    }
    if (cfg.petals) {
        val pink = Color(0xFFFFB7C5).copy(alpha = (opacity * 0.9f).coerceIn(0f, 1f))
        val pale = Color(0xFFFFDCE5).copy(alpha = (opacity * 0.9f).coerceIn(0f, 1f))
        for ((n, f) in specks(5, (6 + 28 * density).toInt()).withIndex()) {
            val y = frac(f.y + t * 0.06f * (0.5f + f.speed)) * (h + 40 * px) - 20 * px
            val x = f.x * w + sin(t * 0.5f * f.speed + f.phase) * 36f * px + y * 0.06f
            val sizeP = (5f + f.size * 4f) * px * strength
            rotate(degrees = t * 70f * f.speed + f.phase * 57f, pivot = Offset(x, y)) {
                drawOval(if (n % 2 == 0) pink else pale, topLeft = Offset(x - sizeP, y - sizeP * 0.55f), size = androidx.compose.ui.geometry.Size(sizeP * 2f, sizeP * 1.1f))
            }
        }
    }
    if (cut) canvas.restore()
}

/** The effects drawn over everything (when set to), above the content; media cut out when asked. */
fun Modifier.effectsOverlay(show: Boolean, bottomOnly: Boolean = false): Modifier = drawWithContent {
    drawContent()
    val k = Look.cfg
    if (show && Look.anyEffect(k)) {
        // Over the app the tinting layers (glow, moving gradient) would wash over everything, so only the falling ones draw.
        val keep = if (k.avoidMedia && k.effectsOver) Look.keepClear() else null
        if (bottomOnly) {
            val foot = 128.dp.toPx()
            clipRect(0f, size.height - foot, size.width, size.height) { drawEffects(k, keep, overApp = true) }
        } else drawEffects(k, keep, overApp = true)
    }
}

/** Keeps the shared clock ticking while something animates: nothing runs when no effect is on, animations are off, or the app is hidden. */
@Composable
fun LookClockDriver() {
    val k = Look.cfg
    val still = rememberReducedMotion()
    val running = Look.anyEffect(k) && !still
    LaunchedEffect(running, k.performance) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (!k.performance || now - last >= 33_000_000L) { last = now; Look.clock.longValue = now }
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    SideEffect {
        Look.fxPrimary = scheme.primary
        Look.fxSecondary = scheme.secondary
        Look.fxTertiary = scheme.tertiary
    }
}


/**
 * The page behind a panel, kept as a picture so the panel can blur the real content under it (not only the Look's
 * background). A [backdropSource] records its content into [layer] while some panel [wanted] it, and the panel draws
 * that layer, shifted into its own place, under its blur. Only panels that sit above the source in the draw order may
 * ask for it (a panel inside the source would draw the layer into itself).
 */
object Backdrop {
    var layer: androidx.compose.ui.graphics.layer.GraphicsLayer? = null
    var origin by mutableStateOf(Offset.Zero)
    /** The number of open blurred panels that want the live page. */
    var wanted by mutableStateOf(0)
    /** The source has drawn at least once since a panel asked (so the layer has something in it). */
    var valid by mutableStateOf(false)
}

fun Modifier.backdropSource(): Modifier = composed {
    val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    DisposableEffect(layer) {
        Backdrop.layer = layer
        onDispose { if (Backdrop.layer === layer) { Backdrop.layer = null; Backdrop.valid = false } }
    }
    this
        .onGloballyPositioned { Backdrop.origin = it.positionInWindow() }
        .drawWithContent {
            if (Backdrop.wanted > 0) {
                val inner = this
                layer.record { inner.drawContent() }
                drawLayer(layer)
                Backdrop.valid = true
            } else {
                Backdrop.valid = false
                drawContent()
            }
        }
}
