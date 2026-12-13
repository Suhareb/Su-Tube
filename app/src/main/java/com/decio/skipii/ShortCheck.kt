package com.decio.skipii

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Whether a video is a Short. YouTube keeps /shorts/<id> for Shorts and sends any other video on from there to
 * its watch page, so a request that doesn't follow redirects tells the two apart: 200 is a Short. Answers are kept.
 */
object ShortCheck {
    private val answers = ConcurrentHashMap<String, Boolean>()
    private val client by lazy { Net.client.newBuilder().followRedirects(false).followSslRedirects(false).build() }

    /** Counts up as answers arrive, so what waits on them draws again. */
    var version by androidx.compose.runtime.mutableStateOf(0)
        private set
    private val asked = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** Finds out in the background (once each) whether these are Shorts. */
    fun warm(ids: List<String>) {
        ids.filter { answers[it] == null && asked.add(it) }.forEach { id ->
            scope.launch {
                isShort(id)
                if (answers[id] == null) asked.remove(id) else version++
            }
        }
    }

    /** What an earlier check found for [id], or null when it hasn't been asked. */
    fun known(id: String): Boolean? = answers[id]

    /** False too when it can't be told (offline, a consent page): the video then opens in the player as usual. */
    suspend fun isShort(id: String): Boolean {
        answers[id]?.let { return it }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("https://www.youtube.com/shorts/$id").head()
                    .header("User-Agent", Net.USER_AGENT).build()
                client.newCall(request).execute().use { it.code == 200 }
            }.getOrNull()
        }
        if (result != null) answers[id] = result
        return result ?: false
    }
}
