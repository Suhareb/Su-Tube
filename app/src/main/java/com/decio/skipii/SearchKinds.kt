package com.decio.skipii

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * What a search (the Search tab, a channel's search, a playlist's search) can be narrowed to. YouTube has a real
 * filter for videos, shorts and live streams; music, podcasts and posts have none, so those are found the way a person
 * would: the search is steered with a word ("music", "podcast") and the results are kept only if they look like it.
 */
enum class SearchKind(val label: Int) {
    All(R.string.search_k_all),
    Videos(R.string.search_k_videos),
    Shorts(R.string.search_k_shorts),
    Music(R.string.search_k_music),
    Podcasts(R.string.search_k_podcasts),
    Live(R.string.search_k_live),
    Posts(R.string.search_k_posts),
}

/** A page of a typed search: videos (shorts included, for [SearchKind.Shorts]) or posts, and the next page's token. */
@Immutable
data class KindPage(val videos: List<VideoItem>, val posts: List<PostItem>, val next: String?)

object SearchKinds {
    private val MUSIC_TITLE = Regex(
        "(?i)(official (music )?video|official audio|lyric video|\\blyrics?\\b|\\(audio\\)|music video|full album|soundtrack|\\bremix\\b|acoustic|\\bfeat\\.|\\bft\\.|\\bmv\\b|\\bsong\\b)",
    )
    private val MUSIC_CHANNEL = Regex("(?i)(- topic$|vevo\\b|\\bmusic\\b|\\brecords\\b|\\brecordings\\b)")
    private val PODCAST = Regex("(?i)(\\bpodcasts?\\b|\\bepisode\\b|\\bep\\.? ?#?\\d+|#\\d{2,}\\b|\\binterviews?\\b|\\bthe .* show\\b)")
    private val LIVE_TITLE = Regex("(?i)(live ?stream(ed)?|streamed live|\\blive\\b.*\\bstream|\\bstream (vod|replay|archive)|\\blive:)")

    /** A short is up to a minute long (the cards carry no other mark). */
    fun isShort(v: VideoItem) = v.durationSec in 1..60
    fun looksLikeMusic(v: VideoItem) = MUSIC_CHANNEL.containsMatchIn(v.channel) || MUSIC_TITLE.containsMatchIn(v.title)
    fun looksLikePodcast(v: VideoItem) = PODCAST.containsMatchIn(v.title) || PODCAST.containsMatchIn(v.channel)
    /** A stream that has ended: YouTube words its age "Streamed 3 days ago". (A stream still running isn't played.) */
    fun wasLive(v: VideoItem) = v.uploaded?.startsWith("Streamed", ignoreCase = true) == true || LIVE_TITLE.containsMatchIn(v.title)

    /** Whether [v] belongs under [kind] (for a list already on screen: a playlist's videos, a channel's results). */
    fun matches(kind: SearchKind, v: VideoItem): Boolean = when (kind) {
        SearchKind.All -> true
        SearchKind.Videos -> !isShort(v)
        SearchKind.Shorts -> isShort(v)
        SearchKind.Music -> looksLikeMusic(v)
        SearchKind.Podcasts -> looksLikePodcast(v)
        SearchKind.Live -> wasLive(v)
        SearchKind.Posts -> false
    }

    /** The kinds a list of [videos] has something under (the chips a playlist offers). */
    fun presentIn(videos: List<VideoItem>): List<SearchKind> =
        listOf(SearchKind.Videos, SearchKind.Shorts, SearchKind.Music, SearchKind.Podcasts, SearchKind.Live).filter { k -> videos.any { matches(k, it) } }

    private fun biased(kind: SearchKind, q: String) = when (kind) {
        SearchKind.Music -> "$q music"
        SearchKind.Podcasts -> "$q podcast"
        SearchKind.Live -> "$q live stream"
        else -> q
    }

    /**
     * The `sp` value of [InnerTube.searchParams] with the result type free: 1 video, 9 short (as YouTube's web
     * search sends it). Fields: sort (1) then a message of date (1), type (2), length (3).
     */
    fun kindParams(type: Int, date: Int?, length: Int?, sort: Int?): String {
        val inner = java.io.ByteArrayOutputStream()
        if (date != null) { inner.write(0x08); inner.write(date) }
        inner.write(0x10); inner.write(type)
        if (length != null) { inner.write(0x18); inner.write(length) }
        val bytes = inner.toByteArray()
        val out = java.io.ByteArrayOutputStream()
        if (sort != null) { out.write(0x08); out.write(sort) }
        out.write(0x12); out.write(bytes.size)
        out.write(bytes, 0, bytes.size)
        return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }

    private class Parsed(val videos: List<VideoItem>, val shorts: List<VideoItem>, val posts: List<PostItem>, val next: String?)

    /** Everything a search or channel-search answer holds: videos, shorts, posts. */
    private fun parse(root: JSONObject): Parsed {
        val feed = InnerTube.parseFeed(root)
        val shorts = LinkedHashMap<String, VideoItem>()
        val posts = LinkedHashMap<String, PostItem>()
        root.walk { key, obj ->
            when (key) {
                "shortsLockupViewModel", "reelItemRenderer" -> InnerTube.parseShort(obj)?.let { shorts.putIfAbsent(it.id, it) }
                "backstagePostRenderer" -> parsePost(obj, "", "", null)?.let { posts.putIfAbsent(it.id, it) }
            }
        }
        return Parsed(feed.videos, shorts.values.toList(), posts.values.toList(), feed.next)
    }

    private suspend fun fetchOne(q: String, kind: SearchKind, date: Int?, length: Int?, sort: Int?, token: String?): Parsed = withContext(Dispatchers.IO) {
        val body = if (token != null) JSONObject().put("continuation", token)
        else JSONObject().put("query", biased(kind, q)).apply {
            when (kind) {
                SearchKind.Shorts -> put("params", kindParams(9, null, null, null))
                SearchKind.Posts -> Unit
                SearchKind.All -> if (date != null || length != null || sort != null) put("params", kindParams(1, date, length, sort))
                else -> put("params", kindParams(1, date, length, sort))
            }
        }
        parse(InnerTube.postAny("search", body))
    }

    /**
     * A page of a typed search. A kind that is only recognised after the fact (music, podcasts, streams, shorts that
     * the web filter missed) reads on up to four pages until it has a handful, so a filter doesn't come back nearly empty.
     */
    suspend fun search(q: String, kind: SearchKind, date: Int?, length: Int?, sort: Int?, token: String?): KindPage {
        return collect(kind,
            first = { fetchOne(q, kind, date, length, sort, token) },
            more = { t -> fetchOne(q, kind, date, length, sort, t) },
            // The web filter for shorts gave nothing: short videos found by the word instead.
            fallback = if (kind == SearchKind.Shorts && token == null) suspend { fetchOne("$q #shorts", SearchKind.Videos, null, 1, null, null) } else null,
        )
    }

    /** A channel's own search (its Search tab): the same typed filtering over what it finds. Null [token] starts it. */
    suspend fun channelSearch(channelId: String, q: String, kind: SearchKind, token: String?): KindPage = collect(kind,
        first = { channelFetch(channelId, q, token) },
        more = { t -> channelFetch(channelId, q, t) },
        fallback = null,
    )

    private suspend fun channelFetch(channelId: String, q: String, token: String?): Parsed = withContext(Dispatchers.IO) {
        val body = if (token != null) JSONObject().put("continuation", token)
        else JSONObject().put("browseId", channelId).put("params", CHANNEL_SEARCH_TAB).put("query", q)
        parse(InnerTube.postAny("browse", body))
    }

    /** The channel page's Search tab selector ("search", like the Videos tab's own, 2026). */
    private const val CHANNEL_SEARCH_TAB = "EgZzZWFyY2jyBgQKAjoA"

    private suspend fun collect(
        kind: SearchKind,
        first: suspend () -> Parsed,
        more: suspend (String) -> Parsed,
        fallback: (suspend () -> Parsed)?,
    ): KindPage {
        val videos = LinkedHashMap<String, VideoItem>()
        val posts = LinkedHashMap<String, PostItem>()
        fun take(p: Parsed) {
            when (kind) {
                SearchKind.Posts -> p.posts.forEach { posts.putIfAbsent(it.id, it) }
                SearchKind.Shorts -> (p.shorts + p.videos.filter(::isShort)).forEach { videos.putIfAbsent(it.id, it) }
                // A channel's or the web's mixed answer: shorts are their own kind, not videos.
                SearchKind.All -> { p.videos.forEach { videos.putIfAbsent(it.id, it) }; p.posts.forEach { posts.putIfAbsent(it.id, it) } }
                else -> p.videos.filter { matches(kind, it) }.forEach { videos.putIfAbsent(it.id, it) }
            }
        }
        var page = first()
        take(page)
        if (kind == SearchKind.Shorts && videos.isEmpty() && fallback != null) {
            runCatching { fallback() }.getOrNull()?.let { page = it; take(it) }
        }
        var rounds = 1
        var next = page.next
        while (next != null && rounds < 4 && videos.size + posts.size < 8) {
            val p = runCatching { more(next!!) }.getOrNull() ?: break
            take(p)
            next = p.next
            rounds++
        }
        return KindPage(videos.values.toList(), posts.values.toList(), next)
    }
}

// ── Shared UI ──────────────────────────────────────────────────────────────────

/** The kind chips: one row, one tap each (the picked one filled). */
@Composable
fun KindChips(kinds: List<SearchKind>, picked: SearchKind, modifier: Modifier = Modifier, onPick: (SearchKind) -> Unit) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(kinds, key = { "kind-" + it.name }) { k -> SearchFilterPill(stringResource(k.label), picked == k) { onPick(k) } }
    }
}

/** A search box for a list (a playlist, a channel): a pill with the glass, a clear button once it has words. */
@Composable
fun ListSearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onSearch: () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .height(48.dp)
            .clip(CircleShape)
            .background(c.surfaceContainerHigh)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, color = c.onSurfaceVariant, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = OwnDirectionText.merge(TextStyle(color = c.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch() }, onDone = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Box(Modifier.size(40.dp).pressable { onChange("") }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, stringResource(R.string.ui_clear_search), tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Shorts as rows of 9:16 tiles; [onOpen] gets the tapped one's place in [shorts]. */
fun LazyListScope.shortRows(shorts: List<VideoItem>, perRow: Int, onOpen: (Int) -> Unit) {
    val rows = shorts.withIndex().chunked(perRow)
    items(rows, key = { "short-row-" + it.first().value.id }) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { (i, s) -> ShortTile(s, Modifier.weight(1f)) { onOpen(i) } }
            repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Posts found by a search, as the Posts tab shows them. */
fun LazyListScope.postRows(posts: List<PostItem>, onOpen: (VideoItem) -> Unit, openChannel: (String) -> Unit) {
    items(posts, key = { "post-" + it.id }) { post ->
        PostCard(post, onOpen = onOpen, onChannel = { if (post.channelId.isNotBlank()) openChannel(post.channelId) })
    }
}
