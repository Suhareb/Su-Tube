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
    private val categories = Category.entries.associateWith { mutableStateOf(true) }

    fun init(context: Context) {
        val p = context.getSharedPreferences("haptics", Context.MODE_PRIVATE)
        prefs = p
        enabled = p.getBoolean("enabled", true)
        strength = Strength.entries.firstOrNull { it.key == p.getString("strength", null) } ?: Strength.Medium
        Category.entries.forEach { categories.getValue(it).value = p.getBoolean("cat_${it.name}", true) }
        vibrator = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
    }

    fun chooseEnabled(on: Boolean) { enabled = on; prefs?.edit()?.putBoolean("enabled", on)?.apply() }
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
        play(view, kind, strength)
    }

    private fun play(view: View, kind: Kind, s: Strength) {
        val sdk = Build.VERSION.SDK_INT
        val strong = s == Strength.Strong
        // Standard constants first.
        val effect = when (kind) {
            Kind.SUCCESS -> if (strong) Effect.DoubleClick else if (sdk >= 30) Effect.Constant(HapticFeedbackConstants.CONFIRM) else Effect.Constant(HapticFeedbackConstants.KEYBOARD_TAP)
            Kind.WARNING -> if (strong) Effect.Heavy else if (s == Strength.Medium) Effect.Constant(HapticFeedbackConstants.LONG_PRESS) else Effect.Constant(HapticFeedbackConstants.CONTEXT_CLICK)
            Kind.ERROR -> if (strong) Effect.Buzz else if (sdk >= 30) Effect.Constant(HapticFeedbackConstants.REJECT) else Effect.Constant(HapticFeedbackConstants.LONG_PRESS)
            else -> Effect.Constant(constantFor(kind, s))
        }
        when (effect) {
            is Effect.Constant -> view.performHapticFeedback(effect.id)
            else -> if (!custom(view.context, effect)) view.performHapticFeedback(constantFor(Kind.CONFIRM, s))
        }
    }

    private sealed class Effect {
        class Constant(val id: Int) : Effect()
        object DoubleClick : Effect()
        object Heavy : Effect()
        object Buzz : Effect()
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

    /** A predefined or short waveform effect, only if touch feedback is on in system settings and the vibrator is there. */
    private fun custom(context: Context, effect: Effect): Boolean {
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return false
        val system = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 1 }.getOrDefault(true)
        if (!system) return true // the user turned touch feedback off: nothing to play, and nothing to fall back to either
        val e = when (effect) {
            Effect.DoubleClick -> if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK) else return false
            Effect.Heavy -> if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK) else return false
            Effect.Buzz -> if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(longArrayOf(0, 30, 60, 40), intArrayOf(0, 200, 0, 255), -1) else return false
            is Effect.Constant -> return false
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            else @Suppress("DEPRECATION") v.vibrate(e, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        }.isSuccess
    }
}
