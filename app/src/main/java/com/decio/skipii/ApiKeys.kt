package com.decio.skipii

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The person's own API keys (Settings › Captions & Dubbing): kept on this phone only, used for nothing but their own requests. */
object ApiKeys {
    private var prefs: android.content.SharedPreferences? = null

    /** Google AI (Gemini) key: with one, chapters for a video without any are written by Gemini. */
    var gemini by mutableStateOf("")
        private set

    /** GIPHY key: with one, comments get a GIF button. */
    var giphy by mutableStateOf("")
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        gemini = prefs?.getString("gemini_key", "").orEmpty()
        giphy = prefs?.getString("giphy_key", "").orEmpty()
    }

    fun chooseGemini(value: String) {
        gemini = value.trim()
        prefs?.edit()?.putString("gemini_key", gemini)?.apply()
    }

    fun chooseGiphy(value: String) {
        giphy = value.trim()
        prefs?.edit()?.putString("giphy_key", giphy)?.apply()
    }
}
