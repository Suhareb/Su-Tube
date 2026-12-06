package com.decio.skipii

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import coil.compose.AsyncImage
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** A GIF from GIPHY: a small [preview] for the picker and the [url] that goes into the comment. */
class GifResult(val preview: String, val url: String)

/** GIFs in comments: finding them (GIPHY, with the person's own key) and recognising them in a comment's text. */
object CommentGifs {
    private val link = Regex("(?:https?://)?(?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,}/[^\\s<>\"]+")

    suspend fun search(query: String): List<GifResult> = withContext(Dispatchers.IO) {
        val key = ApiKeys.giphy.ifBlank { throw IOException("no GIPHY key") }
        val q = query.trim()
        val url = if (q.isEmpty()) "https://api.giphy.com/v1/gifs/trending?api_key=$key&limit=36&rating=pg-13"
        else "https://api.giphy.com/v1/gifs/search?api_key=$key&q=${URLEncoder.encode(q, "UTF-8")}&limit=36&rating=pg-13"
        val request = Request.Builder().url(url).header("User-Agent", Net.USER_AGENT).build()
        val json = Net.client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("GIPHY HTTP ${r.code}")
            JSONObject(r.body?.string().orEmpty())
        }
        val data = json.optJSONArray("data") ?: return@withContext emptyList()
        (0 until data.length()).mapNotNull { i ->
            val images = data.optJSONObject(i)?.optJSONObject("images") ?: return@mapNotNull null
            val preview = images.optJSONObject("fixed_width_small")?.optString("url").orEmpty().ifBlank { return@mapNotNull null }
            val full = (images.optJSONObject("downsized")?.optString("url") ?: images.optJSONObject("original")?.optString("url")).orEmpty()
                .ifBlank { return@mapNotNull null }
            // Without the tracking query, so it posts as a clean link.
            GifResult(preview, full.substringBefore('?'))
        }
    }

    /** The picture behind [url] when it is a GIF link, else null. */
    private fun asGif(url: String): String? {
        val raw = url.trimEnd('.', ',', ')', '!', '?')
        val clean = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"
        val lower = clean.lowercase()
        return when {
            "giphy.com/media/" in lower || "i.giphy.com/" in lower || "media.tenor.com/" in lower -> if (lower.substringBefore('?').let { it.endsWith(".gif") || it.endsWith(".webp") }) clean else null
            "giphy.com/gifs/" in lower -> clean.substringBefore('?').trimEnd('/').substringAfterLast('-').substringAfterLast('/')
                .takeIf { it.length in 8..30 }?.let { "https://media.giphy.com/media/$it/giphy.gif" }
            "tenor.com/view/" in lower -> clean
            lower.substringBefore('?').endsWith(".gifv") -> clean.substringBefore('?').dropLast(1)
            else -> if (lower.substringBefore('?').endsWith(".gif")) clean else null
        }
    }

    fun isTenorPage(url: String) = "tenor.com/view/" in url

    /** A Tenor share link is a web page: the GIF's own address is read from it (no key needed). Null when it can't be found. */
    suspend fun tenorPicture(page: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(page).header("User-Agent", Net.USER_AGENT).build()
            val html = Net.client.newCall(request).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
            Regex("https://media\\.tenor\\.com/[A-Za-z0-9_/\\-]+\\.gif").find(html)?.value
        }.getOrNull()
    }

    /** [text] without its GIF links, and the GIFs they point to. */
    fun split(text: String): Pair<String, List<String>> {
        if ('/' !in text) return text to emptyList()
        val gifs = ArrayList<String>()
        val rest = link.replace(text) { m ->
            val gif = asGif(m.value)
            if (gif != null) { gifs += gif; "" } else m.value
        }
        return if (gifs.isEmpty()) text to emptyList() else rest.trim() to gifs.distinct().take(3)
    }
}

/** A GIF inside a comment: animated, sized to sit under the words. */
@Composable
fun CommentGif(url: String) {
    val c = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    var picture by remember(url) { mutableStateOf<String?>(if (CommentGifs.isTenorPage(url)) null else url) }
    var failed by remember(url) { mutableStateOf(false) }
    var ratio by remember(url) { mutableStateOf(1.4f) }
    LaunchedEffect(url) {
        if (CommentGifs.isTenorPage(url)) CommentGifs.tenorPicture(url)?.let { picture = it } ?: run { failed = true }
    }
    val shown = picture
    when {
        // A picture that can't be fetched or drawn stays reachable as the link it was.
        failed -> Text(
            url, color = c.primary, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).pressable {
                runCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
        )
        shown == null -> Box(Modifier.padding(top = 6.dp).width(200.dp).aspectRatio(1.4f).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainerHighest))
        else -> AsyncImage(
            model = shown,
            contentDescription = stringResource(R.string.comments_gif),
            contentScale = ContentScale.Fit,
            onSuccess = { s ->
                val d = s.result.drawable
                if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) ratio = (d.intrinsicWidth.toFloat() / d.intrinsicHeight).coerceIn(0.4f, 3f)
            },
            onError = { failed = true },
            modifier = Modifier
                .padding(top = 6.dp)
                .width(if (ratio < 0.8f) 150.dp else 220.dp)
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(12.dp))
                .background(c.surfaceContainerHighest),
        )
    }
}

/** The GIF picker: GIPHY's trending GIFs, or the search typed; a tap hands back the GIF's link. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GifPickerSheet(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<GifResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val noKey = ApiKeys.giphy.isBlank()
    LaunchedEffect(query, ApiKeys.giphy) {
        if (noKey) return@LaunchedEffect
        delay(if (query.isEmpty()) 0 else 450)
        loading = true
        error = null
        runCatching { CommentGifs.search(query) }
            .onSuccess { results = it }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = it.message }
        loading = false
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).heightIn(min = 320.dp, max = 560.dp)) {
            if (noKey) {
                Text(stringResource(R.string.comments_gif_needs_key), color = c.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))
                return@Column
            }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surfaceContainerHighest).padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (query.isEmpty()) Text(stringResource(R.string.comments_gif_search), color = c.onSurfaceVariant, fontSize = 15.sp)
                BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = TextStyle(color = c.onSurface, fontSize = 15.sp), cursorBrush = SolidColor(c.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.size(10.dp))
            when {
                loading && results.isEmpty() -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
                    CircularProgressIndicator(color = c.primary, strokeWidth = 3.dp, modifier = Modifier.size(26.dp))
                }
                error != null -> Text(error.orEmpty(), color = c.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
                results.isEmpty() -> Text(stringResource(R.string.comments_gif_none), color = c.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(results, key = { it.url }) { gif ->
                        AsyncImage(
                            model = gif.preview, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(c.surfaceContainerHighest)
                                .pressable(pressedScale = 0.95f) { onPick(gif.url) },
                        )
                    }
                }
            }
            Text("GIPHY", color = c.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 10.dp))
        }
    }
}
