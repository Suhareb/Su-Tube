package com.decio.skipii

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One choice of a post's poll, with the request that votes for it (YouTube's own endpoint, kept as sent). */
data class PollChoice(
    val text: String,
    val endpoint: String?,
    val selected: Boolean,
    val percentIfSelected: String?,
    val percentIfNot: String?,
)

/**
 * What can be done to a post: like it, vote in its poll. The requests are YouTube's own, taken from the post's
 * buttons as they arrived; changes show at once and roll back if the request fails.
 */
object PostActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The person's like on a post, when changed here (else the post's own state). */
    val liked = mutableStateMapOf<String, Boolean>()
    /** The poll choice voted for here, by post id. */
    val voted = mutableStateMapOf<String, Int>()
    /** A short message for the screen (a failed vote, say), shown once. */
    var message by androidx.compose.runtime.mutableStateOf<String?>(null)

    fun isLiked(post: PostItem): Boolean = liked[post.id] ?: post.liked

    fun toggleLike(post: PostItem) {
        if (!Account.signedIn) { message = "Sign in to like posts"; return }
        val now = !isLiked(post)
        liked[post.id] = now
        scope.launch {
            runCatching {
                val endpoint = (if (now) post.likeEndpoint else post.unlikeEndpoint)?.let { JSONObject(it) }
                if (endpoint != null) send(endpoint)
                else withContext(Dispatchers.IO) {
                    InnerTube.post(if (now) "like/like" else "like/removelike", JSONObject().put("target", JSONObject().put("postId", post.id)))
                }
            }.onFailure {
                liked[post.id] = !now
                message = "Couldn't update the like"
                Log.w("Skipii", "post like ${post.id}", it)
            }
        }
    }

    fun vote(post: PostItem, index: Int) {
        if (!Account.signedIn) { message = "Sign in to vote"; return }
        val choice = post.pollChoices.getOrNull(index) ?: return
        val endpoint = choice.endpoint?.let { runCatching { JSONObject(it) }.getOrNull() } ?: run { message = "This poll can't be voted in here"; return }
        val before = voted[post.id]
        voted[post.id] = index
        scope.launch {
            runCatching { send(endpoint) }.onFailure {
                if (before == null) voted.remove(post.id) else voted[post.id] = before
                message = "Couldn't send the vote"
                Log.w("Skipii", "poll vote ${post.id}", it)
            }
        }
    }

    /** Sends an endpoint object as YouTube gave it: its own address and its own body. */
    private suspend fun send(endpoint: JSONObject) = withContext(Dispatchers.IO) {
        endpoint.optJSONObject("performCommentActionEndpoint")?.optString("action")?.takeIf { it.isNotBlank() }?.let { action ->
            InnerTube.post("comment/perform_comment_action", JSONObject().put("actions", JSONArray().put(action)))
            return@withContext
        }
        val key = endpoint.keys().asSequence().firstOrNull { it != "clickTrackingParams" && it != "commandMetadata" }
        val inner = key?.let { endpoint.optJSONObject(it) } ?: JSONObject()
        var api = endpoint.optJSONObject("commandMetadata")?.optJSONObject("webCommandMetadata")?.optString("apiUrl").orEmpty()
            .removePrefix("/youtubei/v1/").removePrefix("/")
        if (api.isBlank() && key == "likeEndpoint") api = if (inner.optString("status") == "LIKE") "like/like" else "like/removelike"
        if (api.isBlank()) throw java.io.IOException("no address for ${key ?: "endpoint"}")
        InnerTube.post(api, JSONObject(inner.toString()))
    }
}
