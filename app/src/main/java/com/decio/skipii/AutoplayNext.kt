package com.decio.skipii

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * "Autoplay next": when a video ends with nothing queued, play the first of More videos. Off until switched on (the switch
 * is beside the More videos title on the video page); once on, it stays on across videos and restarts until switched off.
 */
object AutoplayNext {
    private var prefs: android.content.SharedPreferences? = null

    var on by mutableStateOf(false)
        private set

    fun init(context: Context) {
        val p = context.getSharedPreferences("autoplay_next", Context.MODE_PRIVATE)
        prefs = p
        on = p.getBoolean("on", false)
    }

    fun choose(value: Boolean) {
        on = value
        prefs?.edit()?.putBoolean("on", value)?.apply()
    }
}
