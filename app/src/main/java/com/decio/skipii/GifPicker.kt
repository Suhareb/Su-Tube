package com.decio.skipii

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * GIFs in comments, shown (not sent). A GIF comment is its words plus a link to the picture (Giphy, Tenor, or a plain .gif),
 * so nothing needs a key: the link is read out of the text, taken out of the words and drawn under them, animated.
 * Giphy's page links give their picture's address directly (the id is in the link); a Tenor page link is opened once to read
 * its picture's address.
 */
data class GifLink(
    /** The link as written in the comment (removed from the words). */
    val raw: String,
    /** The picture's address when the link tells it. */
    val direct: String?,
    /** A page to read the picture's address from (Tenor), when [direct] is null. */
    val page: String?,
)

object GifLinks {
    private val URL = Regex("""https?://[^\s<>"')]+""")
    private val DIRECT = Regex("""\.(gif|webp)(\?[^\s]*)?$""", RegexOption.IGNORE_CASE)
    private val GIPHY_PAGE = Regex("""giphy\.com/(?:gifs|stickers|clips|embed)/(?:[A-Za-z0-9_-]*-)?([A-Za-z0-9]+)/?(?:[?#].*)?$""")
    private val OG_IMAGE = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']|<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:image["']""")

    /** The first GIF link in [text], or null. */
    fun find(text: String): GifLink? {
        for (m in URL.findAll(text)) {
            val raw = m.value.trimEnd('.', ',', '!', '?', ';')
            val url = raw.lowercase()
            when {
                DIRECT.containsMatchIn(url) && (isGifHost(url) || url.substringBefore('?').endsWith(".gif")) -> return GifLink(raw, raw, null)
                "giphy.com/" in url -> GIPHY_PAGE.find(raw)?.groupValues?.get(1)?.let { return GifLink(raw, "https://media.giphy.com/media/$it/giphy.gif", null) }
                "tenor.com/view/" in url -> return GifLink(raw, null, raw)
            }
        }
        return null
    }

    private fun isGifHost(url: String) = "giphy.com" in url || "tenor.com" in url || "gstatic.com" in url || "imgur.com" in url

    /** A Tenor page's picture, from its og:image tag (only the first part of the page is read). */
    suspend fun resolve(page: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(page).header("User-Agent", Net.USER_AGENT).build()
            Net.client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val source = r.body?.source() ?: return@use null
                source.request(64 * 1024L)
                val head = source.buffer.readByteString(minOf(source.buffer.size, 64 * 1024L)).utf8()
                OG_IMAGE.find(head)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }
                    ?.replace("&amp;", "&")?.takeIf { it.startsWith("http") }
            }
        }.getOrNull()
    }
}

/** The GIF under a comment's words, playing; nothing shows while it loads or if it can't be found. */
@Composable
fun CommentGif(gif: GifLink, modifier: Modifier = Modifier) {
    val url by produceState(gif.direct, gif) {
        if (gif.direct == null && gif.page != null) value = GifLinks.resolve(gif.page)
    }
    val shown = url ?: return
    Box(modifier.fillMaxWidth().padding(top = 6.dp)) {
        AsyncImage(
            model = shown,
            contentDescription = "GIF",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .widthIn(max = 260.dp)
                .heightIn(max = 220.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
    }
}
