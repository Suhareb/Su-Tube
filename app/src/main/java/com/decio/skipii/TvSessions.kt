package com.decio.skipii

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Start TV sessions, for the Library's history: a session that played at least two of its videos shows there as one
 * entry (a playlist) in place of the separate videos; tapping it plays the whole line-up again.
 */
object TvSessions {
    private const val PREFS = "playback"
    private const val KEY = "tv_sessions"
    private const val MIX = "tvmix:"
    private const val KEEP = 30
    private const val MIN_PLAYED = 2

    private class Session(val id: String, val title: String, val videos: List<VideoItem>, val played: MutableList<String>)

    private var appContext: Context? = null
    private val sessions = ArrayList<Session>()
    private var active: Session? = null

    /** Counts up when a session changes, so the history draws again. */
    var version by mutableStateOf(0)
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        sessions.clear()
        runCatching {
            val arr = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val vs = o.getJSONArray("v")
                val played = o.getJSONArray("p")
                sessions += Session(
                    o.getString("id"), o.getString("t"),
                    (0 until vs.length()).map { videoOf(vs.getJSONObject(it)) },
                    (0 until played.length()).mapTo(ArrayList()) { played.getString(it) },
                )
            }
        }
    }

    private fun videoOf(o: JSONObject) = VideoItem(
        id = o.getString("i"), title = o.optString("t"), channel = o.optString("c"), channelUrl = o.optString("u").ifBlank { null },
        thumbnail = o.optString("th").ifBlank { null }, avatar = null, durationSec = o.optLong("d"), views = -1, uploaded = null,
    )

    private fun save() {
        val ctx = appContext ?: return
        val arr = JSONArray()
        sessions.takeLast(KEEP).forEach { s ->
            arr.put(
                JSONObject().put("id", s.id).put("t", s.title)
                    .put("v", JSONArray(s.videos.take(60).map { v ->
                        JSONObject().put("i", v.id).put("t", v.title).put("c", v.channel).put("u", v.channelUrl ?: "")
                            .put("th", v.thumbnail ?: "").put("d", v.durationSec)
                    }))
                    .put("p", JSONArray(s.played)),
            )
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    /** A TV session starts: [lineup] is what it will play, [seed] first. */
    fun begin(seed: VideoItem, lineup: List<VideoItem>) {
        val s = Session("tv" + System.currentTimeMillis(), seed.title, lineup, mutableListOf(seed.id))
        sessions += s
        active = s
        save()
        version++
    }

    /** A video is on screen: it counts for the session when it is one of its line-up, and any other video ends the session. */
    fun onShow(videoId: String) {
        val s = active ?: return
        if (s.videos.none { it.id == videoId }) { active = null; return }
        if (videoId !in s.played) { s.played += videoId; save(); version++ }
    }

    fun end() { active = null }

    fun isMix(id: String) = id.startsWith(MIX)

    fun videosOf(mixId: String): List<VideoItem> = sessions.firstOrNull { MIX + it.id == mixId }?.videos.orEmpty()

    /** One of the videos the session played (for finding the day it sat under in the history). */
    fun anchorOf(mixId: String): String? = sessions.firstOrNull { MIX + it.id == mixId }?.played?.firstOrNull()

    /**
     * [history] with each session that played two or more of its videos folded into one playlist entry, standing
     * where the session's most recent video stood.
     */
    fun collapse(history: List<VideoItem>): List<VideoItem> {
        val ctx = appContext ?: return history
        val real = sessions.filter { it.played.size >= MIN_PLAYED }
        if (real.isEmpty()) return history
        val owner = HashMap<String, Session>()
        // Newest session first: a video in two sessions goes with the later one.
        real.asReversed().forEach { s -> s.played.forEach { owner.putIfAbsent(it, s) } }
        val placed = HashSet<String>()
        val out = ArrayList<VideoItem>(history.size)
        for (v in history) {
            val s = owner[v.id]
            if (s == null) { out += v; continue }
            if (placed.add(s.id)) {
                val first = s.videos.firstOrNull { it.id == s.played.first() } ?: v
                out += VideoItem(
                    id = MIX + s.id,
                    title = ctx.getString(R.string.tv_mix_title, s.title),
                    channel = ctx.getString(R.string.tv_mix_count, s.played.size),
                    channelUrl = null, thumbnail = first.thumbnail ?: v.thumbnail, avatar = null,
                    durationSec = 0, views = -1, uploaded = null,
                )
            }
        }
        return out
    }
}
