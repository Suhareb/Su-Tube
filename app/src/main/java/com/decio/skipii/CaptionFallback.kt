package com.decio.skipii

import java.io.IOException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * A caption file the web link wouldn't give (YouTube answers it with 429/403 or nothing when it wants a token): the same
 * track asked for again through the iOS client's own player answer, whose caption links don't need one.
 */
object CaptionFallback {
    private const val AGENT = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
    private const val VERSION = "20.10.4"

    /** The text of [track]'s caption file (srv3), or throws. */
    fun fetch(track: CaptionTrack): String {
        val videoId = Regex("[?&]v=([^&]+)").find(track.url)?.groupValues?.get(1) ?: throw IOException("no video id in the caption link")
        val client = JSONObject().put("clientName", "IOS").put("clientVersion", VERSION).put("deviceMake", "Apple")
            .put("deviceModel", "iPhone16,2").put("osName", "iPhone").put("osVersion", "18.3.2.22D82")
            .put("hl", "en").put("gl", "US")
        val body = JSONObject().put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true)
            .put("context", JSONObject().put("client", client))
        val ask = Request.Builder().url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", AGENT)
            .header("X-Youtube-Client-Name", "5")
            .header("X-Youtube-Client-Version", VERSION)
            .build()
        val answer = Net.client.newCall(ask).execute().use { r ->
            if (!r.isSuccessful) throw IOException("player HTTP ${r.code}")
            JSONObject(r.body?.string().orEmpty())
        }
        val list = answer.optJSONObject("captions")?.optJSONObject("playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks")
            ?: throw IOException("no caption tracks from the iOS client")
        val tracks = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        val wanted = tracks.firstOrNull { it.optString("languageCode").equals(track.language, true) && (it.optString("kind") == "asr") == track.auto }
            ?: tracks.firstOrNull { it.optString("languageCode").substringBefore('-').equals(track.base, true) && (it.optString("kind") == "asr") == track.auto }
            ?: throw IOException("track ${track.language} not in the iOS answer")
        val link = wanted.optString("baseUrl").ifBlank { throw IOException("no link for ${track.language}") }
            .replace(Regex("([?&])fmt=[^&]*"), "$1fmt=srv3")
            .let { if (it.contains("fmt=")) it else "$it&fmt=srv3" }
        val file = Request.Builder().url(link).header("User-Agent", AGENT).build()
        return Net.client.newCall(file).execute().use { r ->
            if (!r.isSuccessful) throw IOException("fallback HTTP ${r.code}")
            r.body?.string().orEmpty().ifBlank { throw IOException("empty caption file (fallback)") }
        }
    }
}
