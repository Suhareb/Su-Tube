package com.decio.skipii

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.lang.ref.WeakReference

/**
 * The app's haptics, in one place. Everything calls [fire] from a real user action (a tap, a gesture's start, the
 * end of a download), never from a composable body or because some state changed.
 *
 * Ordinary feedback goes through View.performHapticFeedback, so Android's own "touch feedback" setting is honoured.
 * A Vibrator is used only where no standard constant says it well (the success, warning and error effects on strong),
 * and then only after the same system setting and the device's vibrator have been checked.
 *
 * Nothing fires while the app is off screen: [attach] and [detach] follow the activity's start and stop, and without a
 * window to feel it in, [fire] does nothing. Settings: a master switch (it overrides every category), an intensity
 * and five categories; all persisted, all applied at once.
 */
object Haptics {
    enum class Kind { TICK, TAP, CONFIRM, SUCCESS, WARNING, ERROR, LONG_PRESS }
    enum class Category { PLAYER, UI, SHORTS, DOWNLOADS, CONTENT }
    enum class Strength(val key: String) { Light("light"), Medium("medium"), Strong("strong") }

    private var prefs: android.content.SharedPreferences? = null
    private var window: WeakReference<View>? = null
    private var vibrator: Vibrator? = null

    var enabled by mutableStateOf(true)
        private set
    var strength by mutableStateOf(Strength.Medium)
        private set
    /** Play even where Android's touch feedback is switched off in system settings. */
    var ignoreSystem by mutableStateOf(false)
        private set
    private val categories = Category.entries.associateWith { mutableStateOf(true) }

    fun init(context: Context) {
        val p = context.getSharedPreferences("haptics", Context.MODE_PRIVATE)
        prefs = p
        enabled = p.getBoolean("enabled", true)
        strength = Strength.entries.firstOrNull { it.key == p.getString("strength", null) } ?: Strength.Medium
        ignoreSystem = p.getBoolean("ignore_system", false)
        Category.entries.forEach { categories.getValue(it).value = p.getBoolean("cat_${it.name}", true) }
        vibrator = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
    }

    fun chooseEnabled(on: Boolean) { enabled = on; prefs?.edit()?.putBoolean("enabled", on)?.apply() }
    fun chooseIgnoreSystem(on: Boolean) { ignoreSystem = on; prefs?.edit()?.putBoolean("ignore_system", on)?.apply() }
    fun chooseStrength(s: Strength) { strength = s; prefs?.edit()?.putString("strength", s.key)?.apply() }
    fun on(c: Category): Boolean = categories.getValue(c).value
    fun choose(c: Category, on: Boolean) { categories.getValue(c).value = on; prefs?.edit()?.putBoolean("cat_${c.name}", on)?.apply() }

    /** The activity's window, while it is on screen. */
    fun attach(view: View) { window = WeakReference(view) }
    fun detach(view: View) { if (window?.get() === view) window = null }

    private var lastAt = 0L
    private var lastKey = -1
    private var lastKeyAt = 0L

    /** The feedback for [kind], if haptics are on for [category]. Safe from any thread (it hops to the window's own). */
    fun fire(kind: Kind, category: Category) {
        if (!enabled || !on(category)) return
        val view = window?.get() ?: return
        val now = android.os.SystemClock.uptimeMillis()
        // Two events in a blink are one feel: a different one inside 35 ms, the same one inside 90 ms, is dropped.
        val key = kind.ordinal * 8 + category.ordinal
        if (now - lastAt < 35 || (key == lastKey && now - lastKeyAt < 90)) return
        lastAt = now; lastKey = key; lastKeyAt = now
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) play(view, kind, strength)
        else view.post { play(view, kind, strength) }
    }

    /** Settings' test button: ignores the categories (and the master switch is its own caller's business). */
    fun test(kind: Kind) {
        val view = window?.get() ?: return
        lastAt = 0L
        play(view, kind, strength, forced = true)
    }

    private fun systemOn(context: Context): Boolean =
        runCatching { Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 1 }.getOrDefault(true)

    /** Android's touch feedback is switched off in system settings (many phones ship it that way). */
    fun systemOff(context: Context): Boolean = !systemOn(context)

    private fun play(view: View, kind: Kind, s: Strength, forced: Boolean = false) {
        val ctx = view.context
        if (!systemOn(ctx)) {
            // The view's own haptics would be dropped: only play if the user asked for that (the switch, or the test button).
            if (forced || ignoreSystem) vibrate(ctx, kind, s)
            return
        }
        val sdk = Build.VERSION.SDK_INT
        val ok = view.performHapticFeedback(
            when (kind) {
                Kind.SUCCESS -> if (s == Strength.Strong) HapticFeedbackConstants.LONG_PRESS else if (sdk >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
                Kind.WARNING -> if (s == Strength.Light) HapticFeedbackConstants.CONTEXT_CLICK else HapticFeedbackConstants.LONG_PRESS
                Kind.ERROR -> if (sdk >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
                else -> constantFor(kind, s)
            },
        )
        // Some views and windows refuse: the vibrator itself is the safety net.
        if (!ok) vibrate(ctx, kind, s)
    }

    /** The vibrator directly, for when the view's haptics are off or refused. Predefined effects where there are some. */
    private fun vibrate(context: Context, kind: Kind, s: Strength) {
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        val step = when (s) { Strength.Light -> -1; Strength.Medium -> 0; Strength.Strong -> 1 }
        val effect: VibrationEffect = if (Build.VERSION.SDK_INT >= 29) {
            val ladder = intArrayOf(VibrationEffect.EFFECT_TICK, VibrationEffect.EFFECT_CLICK, VibrationEffect.EFFECT_HEAVY_CLICK)
            val base = when (kind) { Kind.TICK -> 0; Kind.TAP -> 1; Kind.CONFIRM -> 1; Kind.LONG_PRESS -> 2; Kind.WARNING -> 2; else -> 1 }
            when (kind) {
                Kind.SUCCESS -> VibrationEffect.createPredefined(if (s == Strength.Light) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_DOUBLE_CLICK)
                Kind.ERROR ->
                    if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(longArrayOf(0, 30, 60, 40), intArrayOf(0, 200, 0, 255), -1)
                    else VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                else -> VibrationEffect.createPredefined(ladder[(base + step).coerceIn(0, 2)])
            }
        } else {
            val ms = when (kind) { Kind.TICK -> 8L; Kind.TAP, Kind.CONFIRM -> 14L; else -> 28L } + step * 6L
            VibrationEffect.createOneShot(ms.coerceAtLeast(6L), VibrationEffect.DEFAULT_AMPLITUDE)
        }
        runCatching {
            // Alarm usage: it is not dropped by the touch-feedback switch that brought us here.
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            else @Suppress("DEPRECATION") v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        }
    }

    private fun constantFor(kind: Kind, s: Strength): Int {
        val sdk = Build.VERSION.SDK_INT
        return when (kind) {
            Kind.TICK -> when (s) {
                Strength.Light -> if (sdk >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
                Strength.Medium -> HapticFeedbackConstants.CLOCK_TICK
                Strength.Strong -> HapticFeedbackConstants.CONTEXT_CLICK
            }
            Kind.TAP -> when (s) {
                Strength.Light -> if (sdk >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
                Strength.Medium -> HapticFeedbackConstants.CONTEXT_CLICK
                Strength.Strong -> HapticFeedbackConstants.KEYBOARD_TAP
            }
            Kind.CONFIRM -> when (s) {
                Strength.Light -> HapticFeedbackConstants.CONTEXT_CLICK
                Strength.Medium -> if (sdk >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
                Strength.Strong -> HapticFeedbackConstants.LONG_PRESS
            }
            Kind.LONG_PRESS -> when (s) {
                Strength.Light -> if (sdk >= 30) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.CONTEXT_CLICK
                else -> HapticFeedbackConstants.LONG_PRESS
            }
            // Handled in play(); here only as the fallback.
            Kind.SUCCESS, Kind.WARNING, Kind.ERROR -> HapticFeedbackConstants.LONG_PRESS
        }
    }
}
