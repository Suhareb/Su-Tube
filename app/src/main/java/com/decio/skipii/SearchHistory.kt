package com.decio.skipii

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray

/**
 * What was searched in Su Tube, newest first. A repeat moves to the top; matching ignores case, the latest
 * spelling wins. Signed in (and [sync] on), a search is also sent to the account's own search history, and the
 * account's recent searches are read back in when the app comes to the front.
 */
object SearchHistory {
    private const val KEY = "queries"
    private const val MAX = 50
    private var prefs: SharedPreferences? = null

    var entries by mutableStateOf<List<String>>(emptyList())
        private set

    /** Whether searches are shared with the signed-in account's history, and its history read back (on to begin with). */
    var sync by mutableStateOf(true)
        private set

    fun chooseSync(on: Boolean) {
        sync = on
        prefs?.edit()?.putBoolean("sync", on)?.apply()
    }

    /** Searches taken out here on purpose: the account's history doesn't bring them back. */
    private val hidden = HashSet<String>()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("search", Context.MODE_PRIVATE)
        sync = prefs?.getBoolean("sync", true) != false
        prefs?.getStringSet("hidden", null)?.let { hidden += it }
        val json = prefs?.getString(KEY, null) ?: return
        entries = runCatching {
            val array = JSONArray(json)
            List(array.length()) { array.getString(it) }
        }.getOrElse { emptyList() }
    }

    fun add(query: String) {
        if (Incognito.on) return
        val q = query.trim()
        if (q.isEmpty()) return
        hidden.remove(q.lowercase())
        save(listOf(q) + entries.filterNot { it.equals(q, ignoreCase = true) })
        recordInAccount(q)
    }

    fun remove(query: String) {
        hide(listOf(query))
        save(entries - query)
    }

    fun clear() {
        hide(entries)
        save(emptyList())
    }

    private fun hide(queries: List<String>) {
        hidden += queries.map { it.lowercase() }
        prefs?.edit()?.putStringSet("hidden", hidden.toSet())?.apply()
    }

    /**
     * The search goes to the account too: YouTube keeps the history of a signed-in search made with its web client, which is also
     * what its recommendations learn from. The answer is thrown away (the results are the app's own).
     */
    private fun recordInAccount(q: String) {
        if (!sync || !Account.signedIn || Incognito.on) return
        kotlin.concurrent.thread(name = "search-history-sync") {
            runCatching { InnerTube.post("search", org.json.JSONObject().put("query", q)) }
        }
    }

    /** Reads the account's recent searches (blocking: call on IO) and adds the ones this device doesn't have, after its own. */
    fun pullFromAccount() {
        if (!sync || !Account.signedIn || Incognito.on) return
        val found = runCatching {
            val root = InnerTube.post("search/get_search_suggestions", org.json.JSONObject().put("input", ""))
            val out = ArrayList<String>()
            fun walk(node: Any?) {
                when (node) {
                    is org.json.JSONObject -> {
                        node.optJSONObject("historySuggestionRenderer")?.let { r ->
                            val q = r.optJSONObject("navigationEndpoint")?.optJSONObject("searchEndpoint")?.optString("query")?.ifBlank { null }
                                ?: r.optJSONObject("suggestion")?.optJSONArray("runs")?.let { runs -> (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() } }
                            if (!q.isNullOrBlank()) out += q.trim()
                        }
                        node.keys().forEach { walk(node.opt(it)) }
                    }
                    is org.json.JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
                }
            }
            walk(root)
            out
        }.getOrNull() ?: return
        val known = entries.map { it.lowercase() }.toHashSet()
        val extra = found.filter { it.lowercase() !in known && it.lowercase() !in hidden }.distinctBy { it.lowercase() }
        if (extra.isNotEmpty()) save(entries + extra)
    }

    /** Entries containing [query] (all of them for a blank query). */
    fun matching(query: String): List<String> {
        val q = query.trim()
        return if (q.isEmpty()) entries else entries.filter { it.contains(q, ignoreCase = true) }
    }

    private fun save(list: List<String>) {
        entries = list.take(MAX)
        prefs?.edit()?.putString(KEY, JSONArray(entries).toString())?.apply()
    }
}
