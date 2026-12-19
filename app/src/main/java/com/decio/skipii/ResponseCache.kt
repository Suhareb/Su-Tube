package com.decio.skipii

import android.os.SystemClock
import org.json.JSONObject

/**
 * A short memory of YouTube's answers to the pages that don't change by the minute (a channel's pages, a playlist,
 * a search, a video's details), so going back to one within [TTL_MS] shows it at once and asks YouTube nothing.
 *
 * Kept in memory only, on purpose: the answers are tied to the signed-in account, so they never reach the disk, and
 * a start of the app after more than a few minutes would find them out of date anyway.
 *
 * Never cached: Home, Subscriptions, History, Watch later and every "next page" request (their lists change as you
 * watch and are held by the screens themselves). Any request that isn't a plain read (like, subscribe, save to a
 * playlist, comment, ...) empties it, and so does a pull to refresh, so a page is never older than your last action.
 */
object ResponseCache {
    private const val TTL_MS = 5 * 60_000L
    private const val MAX = 60

    private class Entry(val at: Long, val text: String)

    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MAX
    }

    /** Endpoints that only read; they leave the cache as it is. Everything else is a change and clears it. */
    private val reads = setOf("browse", "search", "next", "player")

    /** The cache key for this request, or null when its answer must not be kept. */
    fun keyFor(endpoint: String, body: JSONObject, anonymous: Boolean): String? {
        if (body.has("continuation")) return null
        val ok = when (endpoint) {
            "browse" -> body.optString("browseId").let { it.startsWith("UC") || (it.startsWith("VL") && it != "VLWL") }
            "search", "next" -> true
            else -> false
        }
        return if (ok) "${Account.currentId()}|$anonymous|$endpoint|$body" else null
    }

    @Synchronized fun get(key: String): String? {
        val e = entries[key] ?: return null
        if (SystemClock.elapsedRealtime() - e.at > TTL_MS) { entries.remove(key); return null }
        return e.text
    }

    @Synchronized fun put(key: String, text: String) { entries[key] = Entry(SystemClock.elapsedRealtime(), text) }

    @Synchronized fun clear() = entries.clear()

    /** After a successful request: a change empties the cache. */
    fun afterRequest(endpoint: String) { if (endpoint !in reads) clear() }
}
