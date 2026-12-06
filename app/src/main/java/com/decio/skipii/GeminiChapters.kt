package com.decio.skipii

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Chapters written by Gemini from a video's captions, when the person has given a Google AI key (ApiKeys.gemini).
 * The transcript goes to Google with that key; without a key nothing is sent anywhere and AutoChapters.kt works the
 * chapters out on the phone. Any failure here (no network, a bad key, a reply that isn't chapters) throws, and the
 * caller falls back to the on-phone ones.
 */
object GeminiChapters {
    private const val URL = "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent"
    private const val MAX_CHARS = 90_000

    suspend fun generate(cues: List<CaptionCue>, durationMs: Long, intro: String): List<Chapter> = withContext(Dispatchers.IO) {
        val key = ApiKeys.gemini.ifBlank { throw IOException("no Gemini key") }
        val end = maxOf(durationMs, cues.lastOrNull()?.endMs ?: 0L)
        if (end < 4 * 60_000L) return@withContext emptyList()

        // The transcript as timed lines (about every 15 s), trimmed to fit.
        val lines = StringBuilder()
        var lineStart = -1L
        val line = StringBuilder()
        fun flush() {
            if (line.isNotBlank()) lines.append('[').append(formatDuration(lineStart)).append("] ").append(line.toString().take(220)).append('\n')
            line.clear()
        }
        for (cue in cues) {
            if (cue.sound || cue.text.isBlank()) continue
            if (lineStart < 0 || cue.startMs - lineStart >= 15_000L) { flush(); lineStart = cue.startMs }
            line.append(cue.text.replace('\n', ' ').trim()).append(' ')
        }
        flush()
        if (lines.length < 400) return@withContext emptyList()
        val transcript = if (lines.length > MAX_CHARS) lines.substring(0, MAX_CHARS) else lines.toString()

        val prompt = "Split this video's transcript into chapters, the way YouTube chapters read. " +
            "Reply with only a JSON array of objects {\"start\": seconds as an integer, \"title\": a title of 2 to 6 words in the transcript's own language}. " +
            "The first chapter starts at 0. Use between 3 and 12 chapters, each at least 60 seconds long. " +
            "The video lasts ${end / 1000} seconds. Transcript lines look like [m:ss] text.\n\n$transcript"
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.2))
        val request = Request.Builder().url(URL)
            .header("x-goog-api-key", key)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val reply = Net.client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Gemini HTTP ${r.code}")
            JSONObject(r.body?.string().orEmpty())
        }
        val text = reply.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?.optJSONObject(0)?.optString("text").orEmpty()
        val array = JSONArray(text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val chapters = (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val start = o.optLong("start", -1)
            val title = o.optString("title").trim()
            if (start < 0 || start * 1000 >= end || title.isEmpty()) null else Chapter(start * 1000, title)
        }.sortedBy { it.startMs }.distinctBy { it.startMs }
        val withStart = if (chapters.firstOrNull()?.startMs == 0L) chapters else listOf(Chapter(0, intro)) + chapters
        if (withStart.size < 3) throw IOException("Gemini gave too few chapters")
        withStart
    }
}
