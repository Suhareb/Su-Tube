package com.decio.skipii

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

/**
 * Where the account says each recently watched video stopped (the share watched, from the progress bar on its history card),
 * so a video left half-watched on another device carries on from there. Read from the first page of the account's history
 * when the app comes to the front; a video opened from a card also carries its own share ([VideoItem.watchedPercent]).
 * This device's own saved position wins unless the account is well ahead of it.
 */
object RemoteProgress {
    private val percents = ConcurrentHashMap<String, Int>()
    @Volatile private var at = 0L
    @Volatile private var refreshing = false

    /** Reads the account's history for progress; at most once a minute. Blocking: call on IO. */
    fun refresh(force: Boolean = false) {
        if (!Account.signedIn || Incognito.on || refreshing) return
        val now = System.currentTimeMillis()
        if (!force && now - at < 60_000L) return
        refreshing = true
        at = now
        try {
            // The page is read here, not through InnerTube.history(): that one also rewrites the History screen's day headings.
            val page = InnerTube.parseFeed(InnerTube.post("browse", JSONObject().put("browseId", "FEhistory")))
            for (v in page.videos) {
                val p = v.watchedPercent
                if (p != null) percents[v.id] = p else percents.remove(v.id)
            }
        } catch (_: Exception) {
            at = 0L
        } finally {
            refreshing = false
        }
    }

    /**
     * Where to start [item]: [local] (this device's saved position), or the account's if that is more than a tenth of the video
     * ahead of it (the other device went further).
     */
    fun startFor(item: VideoItem, local: Long): Long {
        if (!Account.signedIn || Incognito.on) return local
        val percent = percents[item.id] ?: item.watchedPercent ?: return local
        val seconds = item.durationSec.takeIf { it > 0 } ?: StreamCache.get(item.id)?.duration?.takeIf { it > 0 } ?: return local
        if (percent !in 3..94) return local
        val remote = seconds * 10L * percent // ms
        return if (remote > local + seconds * 100L) remote else local
    }
}
