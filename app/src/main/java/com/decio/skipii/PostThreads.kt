package com.decio.skipii

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Semaphore
import org.json.JSONObject

/**
 * Comments on a post. A post's comments are read, liked, replied to and written exactly as a video's are: the
 * comments machinery is keyed by an id, and a post's id is "post:" + its own, which [CommentFeed] and
 * [CommentPosting] open through the post's own page (`FEpost_detail`) in place of a video's watch page.
 */
object PostThreads {
    private const val PREFIX = "post:"
    private const val KEEP = 40

    /** Each post's page parameters (from the post's reply button), by post id. */
    private val params = ConcurrentHashMap<String, String>()
    private val states = object : LinkedHashMap<String, CommentsState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CommentsState>?) = size > KEEP
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Posts' first pages load a couple at a time, so a long feed doesn't fire dozens of requests at once. */
    val gate = Semaphore(2)

    fun key(postId: String) = PREFIX + postId
    fun isPost(key: String) = key.startsWith(PREFIX)

    fun remember(postId: String, pageParams: String) { params[postId] = pageParams }
    fun has(postId: String) = params.containsKey(postId)

    /**
     * The post's page, with its comments section (blocking: call off the main thread). Its own page request first (the
     * post's reply button gives the address); when that is missing or has no comments section, the post's web page.
     */
    fun page(key: String): JSONObject {
        val id = key.removePrefix(PREFIX)
        params[id]?.let { p ->
            runCatching { InnerTube.postAny("browse", JSONObject().put("browseId", "FEpost_detail").put("params", p)) }
                .getOrNull()?.takeIf { commentsToken(it) != null }?.let { return it }
        }
        return webPage(id)
    }

    internal fun webPage(id: String): JSONObject {
        val request = okhttp3.Request.Builder().url("https://www.youtube.com/post/$id")
            .header("User-Agent", Net.USER_AGENT).header("Accept-Language", "en-US,en;q=0.9").header("Cookie", "SOCS=CAI").build()
        val html = Net.client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("post page HTTP ${r.code}")
            r.body?.string().orEmpty()
        }
        val marker = html.indexOf("ytInitialData")
        val start = if (marker < 0) -1 else html.indexOf('{', marker)
        val end = if (start < 0) -1 else html.indexOf(";</script>", start)
        if (start < 0 || end < 0) throw java.io.IOException("no comments on the post page")
        return JSONObject(html.substring(start, end))
    }

    /** Where a post page's comments start: the comments section's token, or failing that any continuation on the page. */
    fun commentsToken(page: JSONObject): String? {
        var token: String? = null
        page.forEachObject { o ->
            if (token == null && o.optString("sectionIdentifier") == "comment-item-section") token = o.collectStrings("token").firstOrNull()
        }
        if (token == null) page.forEachObject { o ->
            if (token == null) o.optJSONObject("continuationItemRenderer")?.collectStrings("token")?.firstOrNull()?.let { token = it }
        }
        return token
    }

    /** Every loader token on a post page worth trying, the comments section's first. */
    fun commentTokens(page: JSONObject): List<String> {
        val found = LinkedHashSet<String>()
        page.forEachObject { o ->
            if (o.optString("sectionIdentifier") == "comment-item-section") o.collectStrings("token").firstOrNull()?.let(found::add)
        }
        page.forEachObject { o ->
            o.optJSONObject("continuationItemRenderer")?.collectStrings("token")?.firstOrNull()?.let(found::add)
        }
        return found.take(4)
    }

    /** The post's comments, loaded once and kept while the feed is scrolled. */
    fun stateFor(postId: String): CommentsState = synchronized(states) {
        states.getOrPut(postId) { CommentsState(scope).also { it.load(key(postId)) } }
    }

    /** After an account change: the comments (and what can be written) were read for the other account. */
    fun reset() = synchronized(states) { states.clear() }
}
