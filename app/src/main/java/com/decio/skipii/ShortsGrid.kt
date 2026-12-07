package com.decio.skipii

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** The Shorts tab's grid: YouTube's short feed as a page of covers to look through first (the Shorts setting "Grid first"). */
class ShortsGridState(private val scope: CoroutineScope) {
    var items by mutableStateOf<List<VideoItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var next: String? = null
    private var started = false
    private var job: Job? = null
    val hasMore: Boolean get() = next != null

    /** Titles of the shorts the feed gave without one (it carries only ids and covers), read as the rows come on screen. */
    val titles = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private val asked = HashSet<String>()
    private val gate = kotlinx.coroutines.sync.Semaphore(4)

    fun resolveTitles(shorts: List<VideoItem>) {
        shorts.filter { it.title.isBlank() && asked.add(it.id) }.forEach { short ->
            scope.launch {
                gate.withPermit {
                    val title = runCatching {
                        withContext(Dispatchers.IO) {
                            val url = "https://www.youtube.com/oembed?format=json&url=https://www.youtube.com/shorts/" + short.id
                            val request = okhttp3.Request.Builder().url(url).header("User-Agent", Net.USER_AGENT).build()
                            Net.client.newCall(request).execute().use { r ->
                                if (r.isSuccessful) org.json.JSONObject(r.body?.string().orEmpty()).optString("title") else ""
                            }
                        }
                    }.onFailure { if (it is CancellationException) throw it }.getOrDefault("")
                    if (title.isNotBlank()) titles[short.id] = title else asked.remove(short.id)
                }
            }
        }
    }

    /** Where the page after these starts (null when there is none): a Shorts list opened from the grid carries on from it. */
    val nextToken: String? get() = next

    fun ensureLoaded() { if (!started) refresh() }

    fun refresh() {
        job?.cancel()
        started = true
        next = null
        error = null
        loading = true
        job = scope.launch {
            try {
                val page = InnerTube.shorts()
                items = page.videos.distinctBy { it.id }
                next = page.next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
                started = false
            } finally {
                loading = false
            }
        }
    }

    fun loadMore() {
        val token = next ?: return
        if (loading) return
        loading = true
        job = scope.launch {
            try {
                val page = InnerTube.shorts(token)
                val seen = items.mapTo(HashSet()) { it.id }
                items = items + page.videos.filter { seen.add(it.id) }
                next = page.next?.takeIf { page.videos.isNotEmpty() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                next = null
            } finally {
                loading = false
            }
        }
    }
}

/** A short in the grid: its tall cover, then its title (and views when known) underneath. */
@Composable
internal fun ShortGridTile(short: VideoItem, title: String, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(modifier.pressable(pressedScale = 0.97f, onClick = onClick).lookMask()) {
        Thumbnail(short.thumbnail, Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(16.dp)), radius = 16)
        // The title sits on the thumbnail, at its foot, over a soft dark fade so it reads on any picture.
        if (title.isNotBlank() || short.views > 0) Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
                .padding(start = 10.dp, end = 10.dp, top = 28.dp, bottom = 10.dp),
        ) {
            if (title.isNotBlank()) Text(
                title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (short.views > 0) Text(viewsLine(short.views), color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
fun ShortsGridScreen(
    state: ShortsGridState,
    contentPadding: androidx.compose.foundation.layout.PaddingValues,
    onOpen: (VideoItem) -> Unit,
    onAccount: () -> Unit,
    scrollToTop: Int = 0,
) {
    LaunchedEffect(Unit) { state.ensureLoaded() }
    CollapsingHeaderLayout(
        resetKey = scrollToTop,
        header = { ScreenHeader(title = stringResource(R.string.app_tab_shorts)) { AccountAction(onAccount) } },
    ) { top ->
        PullToRefresh(enabled = true, refreshing = state.loading && state.items.isEmpty(), onRefresh = { state.refresh() }, topPadding = top) {
            val rows = state.items.chunked(2)
            LazyColumn(state = rememberScrollToTop(scrollToTop), contentPadding = contentPadding.withTop(top)) {
                items(rows.size, key = { rows[it].first().id }) { index ->
                    val row = rows[index]
                    LaunchedEffect(row.map { it.id }) { state.resolveTitles(row) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { short -> ShortGridTile(short, short.title.ifBlank { state.titles[short.id].orEmpty() }, Modifier.weight(1f)) { onOpen(short) } }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                    if (index >= rows.size - 3) LaunchedEffect(rows.size) { state.loadMore() }
                }
                if (state.loading) item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 4.dp, modifier = Modifier.size(28.dp))
                    }
                } else if (state.items.isEmpty()) item(key = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.SlowMotionVideo,
                        title = stringResource(R.string.app_tab_shorts),
                        body = state.error ?: stringResource(R.string.shorts_grid_empty),
                        action = { PillButton(stringResource(R.string.shorts_grid_retry), { state.refresh() }) },
                    )
                }
            }
        }
    }
}

/** Shorts as the Shorts tab's two-column grid, inside any LazyColumn; [onOpen] gets the tapped one's place in [shorts]. */
fun androidx.compose.foundation.lazy.LazyListScope.shortTiles(shorts: List<VideoItem>, onOpen: (Int) -> Unit) {
    val rows = shorts.chunked(2)
    items(rows.size, key = { "st-" + rows[it].first().id }) { index ->
        val row = rows[index]
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEachIndexed { n, short -> ShortGridTile(short, short.title, Modifier.weight(1f)) { onOpen(index * 2 + n) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}
