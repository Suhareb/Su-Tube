package com.decio.skipii

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Posting comments and replies (signed in). Comments are *read* by [CommentFeed]; posting
 * needs per-video and per-thread parameters that only the signed-in web
 * response carries:
 *  - `createCommentParams` in the comments header, for a new top-level comment;
 *  - `createReplyParams` inside each thread's toolbar entity, which the thread's
 *    commentViewModel points to by `toolbarSurfaceKey` (signed out, the same slot holds a
 *    "Sign in to continue" prompt).
 * Pages are walked lazily and cached per video until a reply target is found.
 */
object CommentPosting {
    private class VideoParams(
        var createComment: String? = null,
        val reply: MutableMap<String, String> = HashMap(),
        /** commentId → (like action, unlike action), from each thread's toolbar. */
        val like: MutableMap<String, Pair<String?, String?>> = HashMap(),
        var next: String? = null,
        var started: Boolean = false,
    )

    private val cache = HashMap<String, VideoParams>()
    private val lock = Mutex()
    private const val MAX_PAGES = 8

    fun forget(videoId: String) { cache.remove(videoId) }

    suspend fun comment(videoId: String, text: String) = withContext(Dispatchers.IO) {
        val params = lock.withLock {
            val vp = synchronized(cache) { cache.getOrPut(videoId) { VideoParams() } }
            if (!vp.started && vp.createComment == null) loadFirstPage(videoId, vp)
            vp.createComment
        } ?: throw IOException(str(R.string.comments_error_cant_post))
        checkPosted(
            InnerTube.post("comment/create_comment", JSONObject().put("commentText", text).put("createCommentParams", params)),
        )
    }

    suspend fun reply(videoId: String, threadId: String, text: String) = withContext(Dispatchers.IO) {
        val params = knownReplyParams[threadId] ?: lock.withLock {
            val vp = cache.getOrPut(videoId) { VideoParams() }
            if (!vp.started) loadFirstPage(videoId, vp)
            var pages = 1
            while (vp.reply[threadId] == null && vp.next != null && pages < MAX_PAGES) {
                loadPage(vp, vp.next!!)
                pages++
            }
            vp.reply[threadId]
        } ?: throw IOException(str(R.string.comments_error_reply_not_found))
        checkPosted(
            InnerTube.post("comment/create_comment_reply", JSONObject().put("commentText", text).put("createReplyParams", params)),
        )
    }

    /**
     * The like and unlike actions of every comment the app has shown, from the very pages it showed them from
     * (any sort, any reply thread), so a like never has to hunt for its comment in the default order again.
     */
    private val knownLikes = java.util.concurrent.ConcurrentHashMap<String, Pair<String?, String?>>()

    /** What changing a comment of the account's own needs, by comment id (only its author's copy of YouTube's data carries it). */
    private val knownEdits = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Counts up when one is learnt, so the Edit buttons appear when they can work. */
    var editVersion by androidx.compose.runtime.mutableStateOf(0)
        private set

    fun canEdit(commentId: String) = knownEdits.containsKey(commentId)

    /** Changes the text of one of the account's own comments (or replies). */
    suspend fun edit(commentId: String, text: String) = withContext(Dispatchers.IO) {
        val params = knownEdits[commentId] ?: throw IOException("This comment can't be edited right now.")
        val reply = commentId.contains('.')
        val response = InnerTube.post(
            if (reply) "comment/update_comment_reply" else "comment/update_comment",
            JSONObject().put("commentText", text).put(if (reply) "updateReplyParams" else "updateCommentParams", params),
        )
        val body = response.toString()
        if ("STATUS_FAILED" in body || "error" in response.keys().asSequence().toList()) {
            Log.w("Skipii", "comment edit response: ${body.take(600)}")
            throw IOException("YouTube didn't accept the change.")
        }
        Unit
    }

    private fun rememberEdit(id: String, params: String) {
        if (knownEdits.put(id, params) != params) editVersion++
    }

    /** Reply parameters of every thread the app has shown, by thread id. */
    private val knownReplyParams = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Remembers what a comments page the app is about to show carries: the like actions, the reply parameters of its
     * threads and, from a video's first page, the parameters for a new comment. Posting then uses the very page the
     * person is looking at, not a second read of it.
     */
    internal fun absorb(page: JSONObject, videoId: String? = null) {
        runCatching {
            val parsed = parsePage(page)
            parsed.editParams.forEach { (id, p) -> rememberEdit(id, p) }
            knownLikes.putAll(parsed.likeActions)
            knownReplyParams.putAll(parsed.replyParams)
            val create = parsed.createComment
            if (videoId != null && create != null) {
                synchronized(cache) { cache.getOrPut(videoId) { VideoParams() }.createComment = create }
            }
        }
    }

    /** Likes or unlikes a comment. Uses the actions seen with it; else looks further into the thread pages. */
    suspend fun setLiked(videoId: String, commentId: String, liked: Boolean) = withContext(Dispatchers.IO) {
        knownLikes[commentId]?.let { (likeAction, unlikeAction) ->
            val known = if (liked) likeAction else unlikeAction
            if (known != null) {
                InnerTube.post("comment/perform_comment_action", JSONObject().put("actions", JSONArray().put(known)))
                return@withContext Unit
            }
        }
        val action = lock.withLock {
            val vp = cache.getOrPut(videoId) { VideoParams() }
            if (!vp.started) loadFirstPage(videoId, vp)
            var pages = 1
            while (vp.like[commentId] == null && vp.next != null && pages < MAX_PAGES) {
                loadPage(vp, vp.next!!)
                pages++
            }
            val (likeAction, unlikeAction) = vp.like[commentId] ?: (null to null)
            if (liked) likeAction else unlikeAction
        } ?: throw IOException(str(R.string.comments_error_like_not_found))
        InnerTube.post("comment/perform_comment_action", JSONObject().put("actions", JSONArray().put(action)))
        Unit
    }

    private fun loadFirstPage(videoId: String, vp: VideoParams) {
        vp.started = true
        val next = if (PostThreads.isPost(videoId)) PostThreads.page(videoId) else InnerTube.post("next", JSONObject().put("videoId", videoId))
        var token: String? = null
        next.forEachObject { obj ->
            if (token == null && obj.optString("sectionIdentifier") == "comment-item-section") {
                token = obj.collectStrings("token").firstOrNull()
            }
        }
        if (token == null && PostThreads.isPost(videoId)) token = PostThreads.commentsToken(next)
        token?.let { loadPage(vp, it) }
    }

    private fun loadPage(vp: VideoParams, token: String) {
        val parsed = parsePage(InnerTube.post("next", JSONObject().put("continuation", token)))
        if (vp.createComment == null) vp.createComment = parsed.createComment
        vp.reply.putAll(parsed.replyParams)
        vp.like.putAll(parsed.likeActions)
        vp.next = parsed.next
    }

    internal class ParsedPage(
        val createComment: String?,
        val replyParams: Map<String, String>,
        /** Every thread id whose toolbar entity was found (reply params present only signed in). */
        val threadsWithToolbar: Set<String>,
        val likeActions: Map<String, Pair<String?, String?>> = emptyMap(),
        val next: String?,
        val editParams: Map<String, String> = emptyMap(),
    )

    internal fun parsePage(page: JSONObject): ParsedPage {
        // Entity payloads by key, then each thread's toolbar → its reply params.
        val entities = HashMap<String, JSONObject>()
        // Mutations are array elements, so this needs forEachObject (walk skips those).
        page.forEachObject { obj ->
            val key = obj.optString("entityKey")
            val payload = obj.optJSONObject("payload")
            if (key.isNotEmpty() && payload != null) entities[key] = payload
        }
        val replies = HashMap<String, String>()
        val toolbars = HashSet<String>()
        val likes = HashMap<String, Pair<String?, String?>>()
        val edits = HashMap<String, String>()
        page.walk { key, obj ->
            if (key == "commentViewModel" && obj.has("commentId")) {
                val id = obj.optString("commentId")
                // Only the author's own comments carry edit parameters: in the view model or in an entity it points to.
                var edit = obj.collectStrings("updateCommentParams").firstOrNull() ?: obj.collectStrings("updateCommentReplyParams").firstOrNull()
                if (edit == null) {
                    for (k in obj.keys()) {
                        val linked = entities[obj.optString(k)] ?: continue
                        edit = linked.collectStrings("updateCommentParams").firstOrNull() ?: linked.collectStrings("updateCommentReplyParams").firstOrNull()
                        if (edit != null) break
                    }
                }
                if (edit != null) edits[id] = edit
                val toolbar = entities[obj.optString("toolbarSurfaceKey")] ?: return@walk
                toolbars += id
                toolbar.collectStrings("createReplyParams").firstOrNull()?.let { replies[id] = it }
                // Signed in, likeCommand/unlikeCommand carry performCommentActionEndpoint.action.
                val likeAction = toolbar.optJSONObject("likeCommand")?.collectStrings("action")?.firstOrNull()
                val unlikeAction = toolbar.optJSONObject("unlikeCommand")?.collectStrings("action")?.firstOrNull()
                if (likeAction != null || unlikeAction != null) likes[id] = likeAction to unlikeAction
            }
        }
        // The page's own "more comments" token: the trailing item of the list that holds
        // the comment threads (thread-level reply loaders also use continuationItemRenderer).
        var next: String? = null
        page.walk { key, obj ->
            if (key == "reloadContinuationItemsCommand" || key == "appendContinuationItemsAction") {
                val items = obj.optJSONArray("continuationItems") ?: return@walk
                if (!items.hasThreads()) return@walk
                items.optJSONObject(items.length() - 1)?.optJSONObject("continuationItemRenderer")
                    ?.collectStrings("token")?.firstOrNull()?.let { next = it }
            }
        }
        return ParsedPage(
            createComment = page.collectStrings("createCommentParams").firstOrNull(),
            replyParams = replies, threadsWithToolbar = toolbars, likeActions = likes, next = next, editParams = edits,
        )
    }

    private fun JSONArray.hasThreads() = (0 until length()).any { optJSONObject(it)?.has("commentThreadRenderer") == true }

    /** The id YouTube gave the comment just posted (and what's needed to edit it), when the response says. */
    private fun postedId(response: JSONObject): String? {
        absorb(response)
        val id = response.collectStrings("commentId").firstOrNull() ?: return null
        val edit = response.collectStrings("updateCommentParams").firstOrNull() ?: response.collectStrings("updateCommentReplyParams").firstOrNull()
        if (edit != null) rememberEdit(id, edit)
        return id
    }

    private fun checkPosted(response: JSONObject): String? {
        val text = response.toString()
        if ("STATUS_FAILED" in text || !(text.contains("createCommentAction") || text.contains("createCommentReplyAction") || text.contains("STATUS_SUCCEEDED"))) {
            Log.w("Skipii", "comment post response: ${text.take(600)}")
            throw IOException(str(R.string.comments_error_not_accepted))
        }
        return postedId(response)
    }
}
