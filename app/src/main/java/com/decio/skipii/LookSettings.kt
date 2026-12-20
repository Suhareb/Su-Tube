package com.decio.skipii

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.zIndex
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.SolidColor
import kotlinx.coroutines.launch

/**
 * Settings › Customize: colours, gradient, animated effects, a background picture, saved themes.
 * Every change applies to the whole app at once, which is the live preview; the strip at the top
 * shows the same layers in miniature.
 */
@Composable
fun CustomizePage(scroll: androidx.compose.foundation.ScrollState) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val k = Look.cfg
    var note by remember { mutableStateOf<String?>(null) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val statusTop = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(density)
    val pinTop: Float = statusTop + with(density) { BarHeight.toPx() }

    Spacer(Modifier.height(14.dp))
    // The preview rides along under the title bar as the page scrolls, so every change can be watched.
    var naturalTop by remember { mutableStateOf(0f) }
    Box(
        Modifier
            .onGloballyPositioned { naturalTop = it.positionInParent().y }
            .zIndex(2f)
            .graphicsLayer { translationY = maxOf(0f, scroll.value + pinTop - naturalTop) },
    ) { LookPreview() }
    Spacer(Modifier.height(14.dp))

    Joined(1) { _, shape ->
        SwitchSetting(
            "look_master", shape, "Customize",
            if (k.enabled) "On: Customize's colours and layers replace Appearance's theme. Light and dark still follow Appearance."
            else "Off: the app uses Appearance's theme. Your Customize settings are kept.",
            k.enabled, icon = Icons.Rounded.Tune,
        ) { v -> Look.update { it.copy(enabled = v) } }
    }
    if (!k.enabled) {
        Note("Turn Customize on to change colours, gradients, effects and pictures.")
        return
    }
    Spacer(Modifier.height(14.dp))

    // ── Themes ──
    GroupTitle("Themes")
    var name by remember { mutableStateOf("") }
    Joined(3) { i, shape ->
        when (i) {
            0 -> SettingBox("look_presets", shape) {
                Text("Ready-made", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Look.presets.forEach { p -> Pill(p.name, false) { Look.apply(p); note = null } }
                }
            }
            1 -> SettingBox("look_saved", shape) {
                Text("Your themes", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                if (Look.saved.isEmpty()) {
                    Text("Nothing saved yet. Set the app up the way you like and save it below.", color = c.onSurfaceVariant, fontSize = 13.sp)
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Look.saved.toList().forEach { t ->
                            Row(
                                Modifier.clip(RoundedCornerShape(12.dp)).background(c.surfaceContainerHighest).padding(start = 14.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(t.name, Modifier.pressable { Look.apply(t); note = null }.padding(vertical = 10.dp), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, softWrap = false)
                                Box(Modifier.size(36.dp).pressable { Look.delete(t) }, contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Close, "Delete ${t.name}", tint = c.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextBox(name, "Name this theme", Modifier.weight(1f)) { name = it }
                    Spacer(Modifier.width(8.dp))
                    Pill("Save", true) { Look.saveCurrent(name.ifBlank { "My theme" }); name = ""; note = "Saved." }
                }
            }
            else -> SettingBox("look_share", shape) {
                Text("Share and reset", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Copy theme", false) {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Skipii theme", Look.export()))
                        note = "Theme copied. Paste it anywhere to share it (the background picture isn't included)."
                    }
                    Pill("Paste theme", false) {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        note = if (Look.import(text)) "Theme applied." else "The clipboard doesn't hold a Skipii theme."
                    }
                    Pill("Reset Customize", false) { Look.restoreOriginal(); note = "Customize reset and turned off." }
                }
            }
        }
    }
    note?.let { Note(it) }

    // ── Colours ──
    Spacer(Modifier.height(18.dp))
    GroupTitle("Colours")
    Joined(4) { i, shape ->
        when (i) {
            0 -> ChipsSetting(
                "look_variant", shape, "Palette style", "Vibrant pushes colour up, Muted calms it, Tonal tints the surfaces.",
                listOf("standard" to "Standard", "vibrant" to "Vibrant", "muted" to "Muted", "tonal" to "Tonal"),
                k.variant, icon = Icons.Rounded.Palette,
            ) { v -> Look.update { it.copy(variant = v) } }
            1 -> SettingBox("look_palettes", shape) {
                Text("Palettes", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text("Customize has its own palette: it replaces the one in Appearance while Customize is on.", color = c.onSurfaceVariant, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ThemeSettings.wallpaperAvailable) Pill("Wallpaper", k.seed == null) { Look.update { it.copy(seed = null) } }
                    (SKIPII_THEMES.map { it.name to it.hex } + Look.extraPalettes).forEach { (n, hex) ->
                        Pill(n, k.seed.equals(hex, true), swatch = LookColors.parse(hex)) { Look.update { it.copy(seed = hex) } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HexField("Start colour (HEX)", k.seed?.takeIf { LookColors.parse(it) != null }) { v -> Look.update { it.copy(seed = v) } }
            }
            2 -> SwitchSetting(
                "look_image_colors", shape, "Colours from the picture",
                if (Look.hasImage) "Builds the palette from your background picture." else "Pick a background picture below first.",
                k.imageColors && k.imageOn, icon = Icons.Rounded.AutoAwesome, enabled = Look.hasImage && k.imageOn,
            ) { v -> Look.update { it.copy(imageColors = v) } }
            else -> SettingBox("look_roles", shape) {
                Text("Your own colours", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text("Leave a colour empty to keep the palette's. Text colours are chosen automatically so everything stays readable.", color = c.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(12.dp))
                HexField("Primary", k.primary) { v -> Look.update { it.copy(primary = v) } }
                HexField("Secondary", k.secondary) { v -> Look.update { it.copy(secondary = v) } }
                HexField("Tertiary", k.tertiary) { v -> Look.update { it.copy(tertiary = v) } }
                HexField("Accent (selected chips, highlights)", k.accent) { v -> Look.update { it.copy(accent = v) } }
                HexField("Surface (cards and sheets)", k.surface) { v -> Look.update { it.copy(surface = v) } }
                HexField("Background (the page)", k.background) { v -> Look.update { it.copy(background = v) } }
                HexField("Text", k.text) { v -> Look.update { it.copy(text = v) } }
                val ratio = LookColors.contrast(c.onSurface, c.surface)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Text contrast on the page: ${"%.1f".format(ratio)}:1" + if (ratio >= 4.5) " — readable" else " — low, try another colour",
                    color = if (ratio >= 4.5) c.onSurfaceVariant else c.error, fontSize = 12.5.sp,
                )
            }
        }
    }

    // ── Gradient ──
    Spacer(Modifier.height(18.dp))
    GroupTitle("Gradient background")
    Joined(if (k.gradientOn) 4 else 1) { i, shape ->
        when (i) {
            0 -> SwitchSetting(
                "look_gradient", shape, "Gradient background", "A colour blend behind the whole app.",
                k.gradientOn, icon = Icons.Rounded.Gradient,
            ) { v -> Look.update { it.copy(gradientOn = v) } }
            1 -> SettingBox("look_gradient_style", shape) {
                Text("Style", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("linear" to "Linear", "radial" to "Radial", "sweep" to "Sweep").forEach { (id, label) ->
                        Pill(label, k.gradientType == id) { Look.update { it.copy(gradientType = id) } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Presets", color = c.onSurfaceVariant, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Look.gradientPresets.forEach { colors ->
                        val on = colors == k.gradientColors
                        Box(
                            Modifier.size(44.dp).clip(CircleShape)
                                .background(Brush.linearGradient(colors.mapNotNull(LookColors::parse)))
                                .pressable { Look.update { it.copy(gradientColors = colors) } },
                            contentAlignment = Alignment.Center,
                        ) { if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                    }
                }
            }
            2 -> SettingBox("look_gradient_stops", shape) {
                Text("Colours", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                k.gradientColors.forEachIndexed { n, hex ->
                    HexField("Stop ${n + 1}", hex, clearable = false) { v ->
                        if (v != null) Look.update { it.copy(gradientColors = it.gradientColors.toMutableList().also { l -> l[n] = v }) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (k.gradientColors.size < 5) Pill("Add colour", false) {
                        Look.update { it.copy(gradientColors = it.gradientColors + it.gradientColors.last()) }
                    }
                    if (k.gradientColors.size > 2) Pill("Remove last", false) {
                        Look.update { it.copy(gradientColors = it.gradientColors.dropLast(1)) }
                    }
                }
            }
            else -> SettingBox("look_gradient_tune", shape) {
                SliderRow("Direction", k.gradientAngle.toFloat(), 0f, 360f, "${k.gradientAngle}°") { v -> Look.update { it.copy(gradientAngle = v.toInt()) } }
                SliderRow("Intensity", k.gradientIntensity, 0.05f, 1f, "${(k.gradientIntensity * 100).toInt()}%", enabled = !k.gradientReplace) { v -> Look.update { it.copy(gradientIntensity = v) } }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Blend with page colour", !k.gradientReplace) { Look.update { it.copy(gradientReplace = false) } }
                    Pill("Replace page colour", k.gradientReplace) { Look.update { it.copy(gradientReplace = true) } }
                }
            }
        }
    }

    // ── Motion ──
    Spacer(Modifier.height(18.dp))
    GroupTitle("Motion")
    Joined(1) { _, shape ->
        SwitchSetting(
            "look_reduce_motion", shape, "Reduce motion",
            "Skips the decorative movement (page slides, icon morphs, pop-ins) and keeps what shows a change. Android's own animation setting still applies.",
            MotionPrefs.reduced, icon = Icons.Rounded.AutoAwesome,
        ) { MotionPrefs.choose(it) }
    }

    // ── Effects ──
    Spacer(Modifier.height(18.dp))
    GroupTitle("Animated effects")
    Joined(if (k.effectsOn) 5 else 1) { i, shape ->
        when (i) {
            0 -> SwitchSetting(
                "look_effects", shape, "Animated effects", "Soft particles, stars, glitter and glow behind the content.",
                k.effectsOn, icon = Icons.Rounded.AutoAwesome,
            ) { v -> Look.update { it.copy(effectsOn = v) } }
            1 -> SettingBox("look_effect_kinds", shape) {
                Text("Combine any of these", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Particles", k.particles) { Look.update { it.copy(particles = !it.particles) } }
                    Pill("Stars", k.stars) { Look.update { it.copy(stars = !it.stars) } }
                    Pill("Glitter", k.glitter) { Look.update { it.copy(glitter = !it.glitter) } }
                    Pill("Glow", k.glow) { Look.update { it.copy(glow = !it.glow) } }
                    Pill("Moving gradient", k.flow) { Look.update { it.copy(flow = !it.flow) } }
                    Pill("Rain", k.rain) { Look.update { it.copy(rain = !it.rain) } }
                    Pill("Snow", k.snow) { Look.update { it.copy(snow = !it.snow) } }
                    Pill("Petals", k.petals) { Look.update { it.copy(petals = !it.petals) } }
                }
                if (k.performance && (k.glow || k.flow)) {
                    Spacer(Modifier.height(8.dp))
                    Text("Glow and the moving gradient are off while performance mode is on.", color = c.onSurfaceVariant, fontSize = 12.5.sp)
                }
            }
            2 -> SwitchSetting(
                "look_effects_over", shape, "Show over the app",
                if (k.effectsOver) "Falling effects drift over the screens, not just behind them." else "Behind the content only.",
                k.effectsOver,
            ) { v -> Look.update { it.copy(effectsOver = v) } }
            3 -> if (k.effectsOver) SwitchSetting(
                "look_effects_media", shape, "Keep clear of videos and thumbnails",
                "Effects vanish where they would cross a video or a thumbnail, and never appear on one.",
                k.avoidMedia,
            ) { v -> Look.update { it.copy(avoidMedia = v) } }
            else SwitchSetting(
                "look_effects_settings", shape, "Show in Settings",
                "Also animate the Settings pages.",
                k.effectsInSettings,
            ) { v -> Look.update { it.copy(effectsInSettings = v) } }
            else -> SettingBox("look_effect_tune", shape) {
                SliderRow("Speed", k.speed, 0.2f, 3f, "%.1fx".format(k.speed)) { v -> Look.update { it.copy(speed = v) } }
                SliderRow("Density", k.density, 0f, 1f, "${(k.density * 100).toInt()}%") { v -> Look.update { it.copy(density = v) } }
                SliderRow("Intensity", k.intensity, 0f, 1f, "${(k.intensity * 100).toInt()}%") { v -> Look.update { it.copy(intensity = v) } }
                SliderRow("Opacity", k.effectOpacity, 0.1f, 1f, "${(k.effectOpacity * 100).toInt()}%") { v -> Look.update { it.copy(effectOpacity = v) } }
            }
        }
    }

    if (k.effectsOn && k.effectsOver) {
        Joined(1) { _, shape ->
            SwitchSetting(
                "look_effects_settings", shape, "Show in Settings", "Also animate the Settings pages.",
                k.effectsInSettings,
            ) { v -> Look.update { it.copy(effectsInSettings = v) } }
        }
    }

    // ── Panels ──
    Spacer(Modifier.height(18.dp))
    GroupTitle("Panels")
    Joined(if (k.panels) 3 else 1) { i, shape ->
        if (i == 0) SwitchSetting(
            "look_panels", shape, "Theme the panels",
            "The comments panel, the video page, the tab bar and the video cards let the gradient or picture show through. Other windows stay as they are.",
            k.panels,
        ) { v -> Look.update { it.copy(panels = v) } }
        else if (i == 2) SettingBox("look_panel_blur", shape) {
            SliderRow("Panel blur", k.panelBlur, 0f, 40f, if (k.panelBlur < 1f) "Off" else "${k.panelBlur.toInt()} dp") { v -> Look.update { it.copy(panelBlur = v) } }
            Text(
                if (android.os.Build.VERSION.SDK_INT >= 31) "Frosts the picture, gradient and effects showing through a panel, so a see-through panel stays readable."
                else "Needs Android 12 or newer.",
                color = c.onSurfaceVariant, fontSize = 12.5.sp,
            )
        }
        else SettingBox("look_panel_opacity", shape) {
            SliderRow("Panel opacity", k.panelOpacity, 0f, 1f, if (k.panelOpacity <= 0.01f) "Clear" else "${(k.panelOpacity * 100).toInt()}%") { v -> Look.update { it.copy(panelOpacity = v) } }
            Text("Clear shows the background fully; 100% is the plain panel colour.", color = c.onSurfaceVariant, fontSize = 12.5.sp)
        }
    }
    if (!Look.panelsOn) Note("Panels only change while a gradient or picture is on.")

    // ── Picture ──
    Spacer(Modifier.height(18.dp))
    GroupTitle("Background picture")
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { note = if (Look.importImage(context, uri)) null else "That file couldn't be used as a picture." }
    }
    Joined(if (k.imageOn && Look.hasImage) 5 else if (Look.hasImage) 2 else 1) { i, shape ->
        when (i) {
            0 -> LinkSetting(
                "look_image_pick", shape, Icons.Rounded.Image, if (Look.hasImage) "Change picture" else "Choose from gallery",
                "Any picture from your phone; kept on this phone only.",
            ) { pick.launch("image/*") }
            1 -> SwitchSetting(
                "look_image", shape, "Use the picture", "Show it behind the app.",
                k.imageOn, icon = Icons.Rounded.Image,
            ) { v -> Look.update { it.copy(imageOn = v) } }
            2 -> SettingBox("look_image_frame", shape) {
                Text("Crop and position", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                SliderRow("Zoom", k.imageZoom, 1f, 3f, "%.1fx".format(k.imageZoom)) { v -> Look.update { it.copy(imageZoom = v) } }
                SliderRow("Left / right", k.imageX, -1f, 1f, "%+d".format((k.imageX * 100).toInt())) { v -> Look.update { it.copy(imageX = v) } }
                SliderRow("Up / down", k.imageY, -1f, 1f, "%+d".format((k.imageY * 100).toInt())) { v -> Look.update { it.copy(imageY = v) } }
                Text("Zoom in to give left/right and up/down room to move the picture.", color = c.onSurfaceVariant, fontSize = 12.5.sp)
            }
            3 -> SettingBox("look_image_look", shape) {
                Text("Look", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                SliderRow("Opacity", k.imageOpacity, 0.1f, 1f, "${(k.imageOpacity * 100).toInt()}%") { v -> Look.update { it.copy(imageOpacity = v) } }
                SliderRow("Dimming", k.imageDim, 0f, 0.85f, "${(k.imageDim * 100).toInt()}%") { v -> Look.update { it.copy(imageDim = v) } }
                Text("Blur", color = c.onSurfaceVariant, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "None", 1 to "Soft", 2 to "Strong").forEach { (v, label) ->
                        Pill(label, k.imageBlur == v) { Look.update { it.copy(imageBlur = v) } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HexField("Colour overlay (HEX)", k.imageTint) { v -> Look.update { it.copy(imageTint = v) } }
                if (k.imageTint != null) SliderRow("Overlay strength", k.imageTintAmount, 0f, 0.8f, "${(k.imageTintAmount * 100).toInt()}%") { v -> Look.update { it.copy(imageTintAmount = v) } }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Keep text readable", k.readable) { Look.update { it.copy(readable = !it.readable) } }
                }
                Text("On: the picture is never dimmed below 20%.", color = c.onSurfaceVariant, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))
            }
            else -> SettingBox("look_image_where", shape) {
                Text("Show it on", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("home" to "Home and subscriptions", "search" to "Search", "video" to "Video page", "other" to "Everything else").forEach { (id, label) ->
                        val on = id in k.imageSections
                        Pill(label, on) { Look.update { it.copy(imageSections = if (on) it.imageSections - id else it.imageSections + id) } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Pill("Remove picture", false) { Look.removeImage() }
            }
        }
    }

    // ── Performance ──
    Spacer(Modifier.height(18.dp))
    GroupTitle("Performance")
    Joined(1) { _, shape ->
        SwitchSetting(
            "look_performance", shape, "Reduced effects",
            "For slower phones and battery: fewer particles, no glow or moving gradient, 30 frames a second.",
            k.performance, icon = Icons.Rounded.Speed,
        ) { v -> Look.update { it.copy(performance = v) } }
    }
    Note("Effects stop on their own when the app isn't on screen, or when your phone's animations are turned off.")
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp,
        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
    )
}

/** The look in miniature: the page layers and a couple of cards in the current colours. */
@Composable
private fun LookPreview() {
    val c = MaterialTheme.colorScheme
    val k = Look.cfg
    Box(
        Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(24.dp)).pageBackground(c.surface, "home", effects = true),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(c.primary))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.height(10.dp).width(90.dp).clip(RoundedCornerShape(5.dp)).background(c.onSurface.copy(alpha = 0.8f)))
                Spacer(Modifier.weight(1f))
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(c.primaryContainer).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text("Chip", color = c.onPrimaryContainer, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) { n ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHigh).padding(10.dp)) {
                        Box(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(8.dp)).background(if (n == 0) c.secondaryContainer else c.tertiaryContainer))
                        Spacer(Modifier.height(4.dp))
                        Text("Video title", color = c.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(label: String, on: Boolean, swatch: Color? = null, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (on) c.primary else c.surfaceContainerHighest)
            .pressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (swatch != null) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(swatch))
            Spacer(Modifier.width(7.dp))
        }
        Text(
            label, color = if (on) c.onPrimary else c.onSurfaceVariant, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            maxLines = 1, softWrap = false,
        )
    }
}

@Composable
private fun TextBox(value: String, hint: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(c.surfaceContainerHighest).padding(horizontal = 14.dp, vertical = 10.dp)) {
        if (value.isEmpty()) Text(hint, color = c.onSurfaceVariant, fontSize = 14.sp)
        BasicTextField(
            value, { onChange(it.take(40)) }, singleLine = true,
            textStyle = TextStyle(color = c.onSurface, fontSize = 14.sp),
            cursorBrush = SolidColor(c.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A colour: swatch, label, a HEX box and a strip of quick colours. Empty clears it (when [clearable]). */
@Composable
private fun HexField(label: String, value: String?, clearable: Boolean = true, onChange: (String?) -> Unit) {
    val c = MaterialTheme.colorScheme
    var text by remember(value) { mutableStateOf(value.orEmpty()) }
    val parsed = LookColors.parse(value)
    Column(Modifier.padding(bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(parsed ?: c.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) { if (parsed == null) Text("–", color = c.onSurfaceVariant, fontSize = 14.sp) }
            Spacer(Modifier.width(10.dp))
            Text(label, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Box(Modifier.width(112.dp).clip(RoundedCornerShape(10.dp)).background(c.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (text.isEmpty()) Text("#RRGGBB", color = c.onSurfaceVariant, fontSize = 13.sp)
                BasicTextField(
                    text,
                    { raw ->
                        val v = raw.filter { it == '#' || it.isLetterOrDigit() }.take(7)
                        text = v
                        if (v.isEmpty() && clearable) onChange(null)
                        else LookColors.parse(v)?.let { onChange(LookColors.normal(v)) }
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = c.onSurface, fontSize = 13.sp),
                    cursorBrush = SolidColor(c.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SWATCHES.forEach { hex ->
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(LookColors.parse(hex) ?: Color.Gray)
                        .pressable { text = hex; onChange(hex) },
                )
            }
        }
    }
}

private val SWATCHES = listOf(
    "#F44336", "#E91E63", "#9C27B0", "#673AB7", "#3F51B5", "#2196F3", "#03A9F4", "#00BCD4",
    "#009688", "#4CAF50", "#8BC34A", "#FFEB3B", "#FF9800", "#795548", "#607D8B", "#FFFFFF", "#000000",
)

@Composable
private fun SliderRow(label: String, value: Float, from: Float, to: Float, shown: String, enabled: Boolean = true, onChange: (Float) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(shown, color = c.onSurfaceVariant, fontSize = 13.sp)
    }
    Slider(value.coerceIn(from, to), onChange, valueRange = from..to, enabled = enabled)
}
