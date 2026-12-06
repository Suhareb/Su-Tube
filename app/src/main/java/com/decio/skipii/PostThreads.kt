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

    /** The post's page, with its comments section and the parameters for a new comment (blocking: call off the main thread). */
    fun page(key: String): JSONObject {
        val p = params[key.removePrefix(PREFIX)] ?: throw java.io.IOException("no page for this post")
        return InnerTube.postAny("browse", JSONObject().put("browseId", "FEpost_detail").put("params", p))
    }

    /** The post's comments, loaded once and kept while the feed is scrolled. */
    fun stateFor(postId: String): CommentsState = synchronized(states) {
        states.getOrPut(postId) { CommentsState(scope).also { it.load(key(postId)) } }
    }

    /** After an account change: the comments (and what can be written) were read for the other account. */
    fun reset() = synchronized(states) { states.clear() }
}
