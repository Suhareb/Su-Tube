package com.decio.skipii

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap

/** A short in the history, with the day heading it sat under. */
@Immutable
data class DatedShort(val item: VideoItem, val date: String)

/**
 * The day headings of YouTube's history ("Today", "Yesterday", "Monday", a date…): which one each video sat under,
 * the order they came in, and the shorts under each (the history feed itself carries videos only). Filled as history
 * pages load (see InnerTube.history); the expanded history in the Library groups by it.
 */
object HistorySections {
    private val dayOf = ConcurrentHashMap<String, String>()
    private val days = ArrayList<String>()
    private val seenShorts = HashSet<String>()

    /** Counts up when more arrives, so what shows the history draws again. */
    var version by mutableStateOf(0)
        private set
    var order by mutableStateOf<List<String>>(emptyList())
        private set
    var shorts by mutableStateOf<List<DatedShort>>(emptyList())
        private set

    fun dateOf(videoId: String): String? = dayOf[videoId]

    @Synchronized
    fun reset() {
        dayOf.clear(); days.clear(); seenShorts.clear()
        order = emptyList()
        shorts = emptyList()
        version++
    }

    @Synchronized
    fun add(date: String, videos: List<VideoItem>, newShorts: List<VideoItem>) {
        if (date !in days) days += date
        videos.forEach { dayOf.putIfAbsent(it.id, date) }
        val fresh = newShorts.filter { seenShorts.add(it.id) }
        if (fresh.isNotEmpty()) shorts = shorts + fresh.map { DatedShort(it, date) }
        order = days.toList()
        version++
    }
}
