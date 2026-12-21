package com.decio.skipii

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material3.Icon
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A pageable list of videos (the account's home, subscriptions, history; a playlist; a channel's tab). */
@Stable
/**
 * The videos opened on this phone lately, newest first. YouTube's history can lag behind what was just
 * watched, so the Library's history puts these on top until YouTube lists them itself.
 */
object RecentWatched {
    private val items = ArrayList<Pair<VideoItem, Long>>()
    /** Counts up with every video opened; the Library reads its history again when it changes. */
    var version by mutableStateOf(0)
        private set

    fun record(item: VideoItem) {
        if (Incognito.on) return
        items.removeAll { it.first.id == item.id }
        items.add(0, item to System.currentTimeMillis())
        while (items.size > 20) items.removeAt(items.size - 1)
        version++
    }

    fun has(id: String) = items.any { it.first.id == id }

    /** [server] with the lately opened videos YouTube hasn't listed yet put in front. */
    fun mergeInto(server: List<VideoItem>): List<VideoItem> {
        val cutoff = System.currentTimeMillis() - 12L * 60 * 60 * 1000
        val listed = server.mapTo(HashSet()) { it.id }
        val local = items.filter { it.second > cutoff && it.first.id !in listed }.map { it.first }
        return local + server
    }
}

/**
 * Videos already watched, hidden from Home and Subscriptions. The first switch (on to begin with) hides the ones
 * watched past 80%; the second hides everything with any watching on it. Progress is what this phone knows,
 * else what YouTube reports for the account.
 */
/** Home's swipe-right "Not interested" (a switch in Settings; on by default). */
object SwipeNotInterested {
    internal var prefs: android.content.SharedPreferences? = null
    var enabled by mutableStateOf(true)
        internal set

    fun choose(on: Boolean) {
        enabled = on
        prefs?.edit()?.putBoolean("swipe_not_interested", on)?.apply()
    }
}

/** Runs "Not interested" for a card (provided by the shell, which owns the player's account calls). */
val LocalNotInterested = androidx.compose.runtime.staticCompositionLocalOf<(VideoItem) -> Unit> { {} }

/** A card that slides away to the left into "Not interested" (only where YouTube sent that action for the card). */
@Composable
private fun SwipeAway(video: VideoItem, modifier: Modifier, content: @Composable (Modifier) -> Unit) {
    val act = LocalNotInterested.current
    if (!SwipeNotInterested.enabled || video.feedback?.notInterested == null) {
        content(modifier)
        return
    }
    val c = MaterialTheme.colorScheme
    val offset = remember(video.id) { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var width by remember { mutableStateOf(1f) }
    var armed by remember(video.id) { mutableStateOf(false) }
    Box(modifier.onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }) {
        val progress = (-offset.value / (width * 0.4f)).coerceIn(0f, 1f)
        if (offset.value < 0f) {
            Box(
                Modifier.matchParentSize().clip(RoundedCornerShape(20.dp)).background(c.errorContainer.copy(alpha = 0.35f + 0.65f * progress)),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(Modifier.padding(end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.DoNotDisturbOn, null, tint = c.onErrorContainer)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.ui_not_interested), color = c.onErrorContainer, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
        content(
            Modifier
                .graphicsLayer { translationX = offset.value; alpha = 1f - 0.4f * progress }
                .pointerInput(video.id) {
                    // Looks at touches before the card's own swipe-right (queue) and tap handlers, and only takes a
                    // clear leftward drag; everything else passes through untouched.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var dx = 0f
                        var dy = 0f
                        var taking = false
                        armed = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val move = ch.positionChange()
                            dx += move.x
                            dy += move.y
                            if (!taking) {
                                if (kotlin.math.abs(dy) > viewConfiguration.touchSlop && kotlin.math.abs(dy) > kotlin.math.abs(dx)) return@awaitEachGesture
                                if (dx > viewConfiguration.touchSlop) return@awaitEachGesture
                                if (dx < -viewConfiguration.touchSlop) taking = true else continue
                            }
                            ch.consume()
                            val next = (offset.value + move.x).coerceAtMost(0f)
                            val past = next < -width * 0.4f
                            if (past != armed) { armed = past; Haptics.fire(Haptics.Kind.TICK, Haptics.Category.UI) }
                            scope.launch { offset.snapTo(next) }
                        }
                        if (taking) scope.launch {
                            if (offset.value < -width * 0.4f) {
                                offset.animateTo(-width, androidx.compose.animation.core.tween(180))
                                Dismissed.hide(video, false)
                                act(video)
                            } else offset.animateTo(0f, androidx.compose.animation.core.spring(stiffness = 600f))
                        }
                    }
                },
        )
    }
}

object WatchedFilter {
    private var prefs: android.content.SharedPreferences? = null
    var hideMostlyWatched by mutableStateOf(true)
        private set
    var hideAllWatched by mutableStateOf(false)
        private set

    fun init(context: android.content.Context) {
        val p = context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE).also { prefs = it }
        hideMostlyWatched = p.getBoolean("hide_mostly_watched", true)
        hideAllWatched = p.getBoolean("hide_all_watched", false)
        SwipeNotInterested.enabled = p.getBoolean("swipe_not_interested", true)
        SwipeNotInterested.prefs = p
    }

    fun chooseMostly(on: Boolean) {
        hideMostlyWatched = on
        prefs?.edit()?.putBoolean("hide_mostly_watched", on)?.apply()
    }

    fun chooseAll(on: Boolean) {
        hideAllWatched = on
        prefs?.edit()?.putBoolean("hide_all_watched", on)?.apply()
    }

    /** How much of [video] has been watched, 0..1, or null when nothing is known. */
    fun fraction(video: VideoItem): Float? =
        ResumeStore.progress(video.id) ?: video.watchedPercent?.takeIf { it > 0 }?.let { (it / 100f).coerceIn(0f, 1f) }

    fun hides(video: VideoItem): Boolean {
        if (!hideMostlyWatched && !hideAllWatched) return false
        val fraction = fraction(video)
        return if (hideAllWatched) fraction != null || RecentWatched.has(video.id) else fraction != null && fraction > 0.8f
    }
}

/** Whether the video keeps playing once the app is left or the screen goes off (audio only always does). */
object BackgroundPlay {
    private var prefs: android.content.SharedPreferences? = null
    var enabled by mutableStateOf(true)
        private set

    fun init(context: android.content.Context) {
        val p = context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE).also { prefs = it }
        enabled = p.getBoolean("background_play", true)
    }

    fun choose(on: Boolean) {
        enabled = on
        prefs?.edit()?.putBoolean("background_play", on)?.apply()
    }
}

/** The playlist page that is open, so a video's options can offer "Remove from …" for it. */
class PlaylistRemoval(val playlist: PlaylistRef, val feed: FeedState) {
    /** Watch later and the account's own playlists; Liked videos is removed by unliking. */
    val canRemove get() = playlist.id == "WL" || playlist.id.startsWith("PL")
}

object PlaylistContext {
    var current by mutableStateOf<PlaylistRemoval?>(null)
}

/**
 * How Home refreshes. Off (the default): a refresh shows what YouTube picked for the account, in its own
 * order. On: it reads further into YouTube's list, for videos not shown yet this session.
 */
object HomeFeed {
    private var prefs: android.content.SharedPreferences? = null
    var deepRefresh by mutableStateOf(false)
        private set

    fun init(context: android.content.Context) {
        val p = context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE).also { prefs = it }
        deepRefresh = p.getBoolean("home_deep_refresh", false)
    }

    fun choose(on: Boolean) {
        deepRefresh = on
        prefs?.edit()?.putBoolean("home_deep_refresh", on)?.apply()
    }
}

class FeedState(
    private val scope: CoroutineScope,
    /** Warm up the stream data of the first videos once a page lands (Home, Subscriptions). */
    private val prefetchTop: Int = 0,
    /**
     * Home: every refresh should bring different suggestions, as in the YouTube app. The
     * signed-in web feed returns much the same first page each time, so a refresh reads
     * on into the recommendation stream and keeps only videos not yet shown this session.
     */
    private val freshOnRefresh: Boolean = false,
    private val loader: suspend (next: String?) -> FeedPage,
) {
    var videos by mutableStateOf<List<VideoItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Bumped when a refresh lands; lists scroll back to the top on it. */
    var generation by mutableStateOf(0)
        private set
    /** A pull/button refresh is running (the first load shows its own spinner). */
    var refreshing by mutableStateOf(false)
        private set
    /** The category chips YouTube put over the feed's first page (Home); empty when it sent none. */
    var chips by mutableStateOf<List<FeedChip>>(emptyList())
        private set
    /** The chip whose feed is shown; null = the plain feed (the chip without a token, "All"). */
    var chip by mutableStateOf<FeedChip?>(null)
        private set
    private var next: String? = null
    private var loaded = false
    private var retries = 0
    private var retryJob: Job? = null
    init { FeedRetry.add(this) }

    /** After a failure (no connection, say) tries again by itself: 3, 6, 12, 20 then 30 seconds on; not for a signed-out account. */
    private fun scheduleRetry(t: Throwable) {
        if (t is NotSignedInException || retries >= 6) return
        retryJob?.cancel()
        val wait = longArrayOf(3000, 6000, 12000, 20000, 30000, 30000)[retries++]
        retryJob = scope.launch { kotlinx.coroutines.delay(wait); retryNow() }
    }

    /** Asks again for whatever last failed (the first page, or the next one). */
    fun retryNow() {
        if (error == null || loading) return
        if (videos.isEmpty()) load(fresh = false)
        else if (next != null) { error = null; loadMore() }
    }

    /** The connection is back: a failed load goes again right away, with its tries counted afresh. */
    fun connectionBack() { retries = 0; retryJob?.cancel(); retryNow() }

    /** When the first page shown last landed (elapsedRealtime); 0 before. */
    private var landedAt = 0L
    /** Ids already put in front of the user this session (fresh-refresh feeds only). */
    private val shown = HashSet<String>()
    private var job: Job? = null
    val hasMore get() = next != null
    /** The next page's token (for a pager that pages on by itself, like Shorts over a channel's list). */
    val nextToken get() = next
    /** Not asked for yet: about to load (a list shows its spinner from the first frame, never nothing). */
    val waiting get() = !loaded
    /** Loaded, and YouTube sent no videos at all (no error either). */
    val loadedEmpty get() = loaded && !loading && error == null && videos.isEmpty()

    fun ensureLoaded() { if (!loaded && !loading) refresh() }

    /** Takes [id] out of the list showing (it was removed from the playlist this list is). */
    fun removeVideo(id: String) { videos = videos.filter { it.id != id } }

    /** The first page shown landed more than [ms] ago (false while nothing has). */
    fun olderThan(ms: Long) = landedAt != 0L && android.os.SystemClock.elapsedRealtime() - landedAt > ms

    /** Pull/button refresh: reloads what's shown, the chosen chip's feed included. */
    fun refresh() = load(fresh = true)

    /**
     * Shows [pick]'s feed from its first page. The plain chip ("All"), or the chip already
     * shown, goes back to the plain feed. The chips row stays as it is meanwhile.
     */
    fun selectChip(pick: FeedChip) {
        chip = if (pick.token == null || pick.title == chip?.title) null else pick
        videos = emptyList(); next = null
        load(fresh = false)
    }

    /**
     * Loads the first page of what's chosen. The plain feed takes its chips from the answer;
     * [fresh]: a refresh of a fresh-on-refresh feed reads on to unseen videos. A chip's feed is
     * a continuation of the plain one, so its first page is the loader's page for its token.
     */
    private fun load(fresh: Boolean) {
        if (fresh) ResponseCache.clear()
        loaded = true
        loading = true
        refreshing = videos.isNotEmpty()
        error = null
        job?.cancel()
        val pick = chip
        job = scope.launch {
            val result = runCatching {
                when {
                    pick?.token != null -> loader(pick.token)
                    fresh && freshOnRefresh && HomeFeed.deepRefresh && shown.isNotEmpty() -> loadFresh()
                    else -> loader(null)
                }
            }
            if (!isActive) return@launch // a newer load (another chip) took over
            result
                .onSuccess {
                    videos = it.videos; next = it.next; generation++
                    landedAt = android.os.SystemClock.elapsedRealtime()
                    if (pick == null) {
                        chips = it.chips
                        if (freshOnRefresh) it.videos.forEach { v -> shown += v.id }
                    }
                    it.videos.take(prefetchTop).forEach { v -> StreamCache.prefetch(v.id) }
                }
                .onFailure { error = friendly(it); scheduleRetry(it) }
            if (result.isSuccess) retries = 0
            loading = false
            refreshing = false
        }
    }

    fun loadMore() {
        val token = next ?: return
        if (loading) return
        loading = true
        val pick = chip
        job = scope.launch {
            val result = runCatching { loader(token) }
            if (!isActive) return@launch
            result
                .onSuccess { page ->
                    val seen = videos.mapTo(HashSet()) { it.id }
                    val added = page.videos.filter { seen.add(it.id) }
                    videos = videos + added
                    if (freshOnRefresh && pick == null) added.forEach { v -> shown += v.id }
                    next = page.next
                }
                .onFailure { error = friendly(it); scheduleRetry(it) }
            if (result.isSuccess) retries = 0
            loading = false
        }
    }

    /**
     * Unseen videos only: reads up to [FRESH_PAGES] pages into the feed until there are
     * [FRESH_TARGET]. If YouTube has nothing new at all, falls back to the plain first page.
     */
    private suspend fun loadFresh(): FeedPage {
        val first = loader(null)
        val fresh = LinkedHashMap<String, VideoItem>()
        var token = first.next
        first.videos.filter { it.id !in shown }.forEach { fresh[it.id] = it }
        var pages = 1
        while (fresh.size < FRESH_TARGET && token != null && pages < FRESH_PAGES) {
            val page = loader(token)
            page.videos.filter { it.id !in shown }.forEach { fresh.putIfAbsent(it.id, it) }
            token = page.next
            pages++
        }
        if (fresh.isEmpty()) return first
        return FeedPage(fresh.values.toList(), token, first.chips)
    }

    fun reset() {
        job?.cancel()
        shown.clear()
        videos = emptyList(); next = null; loaded = false; loading = false; error = null
        chips = emptyList(); chip = null; landedAt = 0L
    }

    private companion object {
        const val FRESH_TARGET = 16
        const val FRESH_PAGES = 5
    }

    private fun friendly(t: Throwable) = when (t) {
        is NotSignedInException -> str(R.string.ui_signed_out_error)
        is YouTubeRefusedException -> t.localizedMessage
        is UserMessageException -> t.message
        else -> t.message?.takeIf { it.startsWith("YouTube") } ?: YouTube.friendlyError(t)
    }
}

/** Every list that exists, so a returning connection (or the app coming back) can set the failed ones going again. */
object FeedRetry {
    private val live = java.util.Collections.newSetFromMap(java.util.WeakHashMap<FeedState, Boolean>())
    @Synchronized fun add(state: FeedState) { live += state }
    @Synchronized fun connectionBack() = live.toList().forEach { it.connectionBack() }
}

/**
 * Everything the signed-in tabs show, kept above the tab switcher so it survives tab changes.
 * Subscriptions and its channel row are read ahead in the background once Home is in
 * ([warmUp]), and the row is kept on disk ([CHANNELS_PREFS]) so it's there from the first frame
 * on the next start: both used to wait for the tab, the row a few seconds after the videos.
 */
@Stable
class LibraryData(scope: CoroutineScope, context: Context) {
    val home = FeedState(scope, prefetchTop = 2, freshOnRefresh = true) { InnerTube.home(it) }
    /** Home when nobody is signed in (or in Incognito): public videos. */
    val publicHome = FeedState(scope, prefetchTop = 2, freshOnRefresh = true) { InnerTube.publicHome(it) }
    /** Trending, one feed per topic ([HomeMode.categories]). */
    val trending = List(HomeMode.categories.size) { cat -> FeedState(scope, prefetchTop = 2) { InnerTube.trending(cat, it) } }
    /** The same topics for the chosen region ([Region]). */
    val regional = List(HomeMode.categories.size) { cat -> FeedState(scope, prefetchTop = 2) { InnerTube.trending(cat, it, regional = true) } }
    val subscriptions = FeedState(scope, prefetchTop = 2) { InnerTube.subscriptionsFeed(it) }
    // YouTube can take a while to list what was just watched, so the first page also carries what this phone played.
    val history = FeedState(scope) { token ->
        val page = InnerTube.history(token)
        if (token == null) page.copy(videos = RecentWatched.mergeInto(page.videos)) else page
    }
    /** The Library's Watch later and Liked videos rows (their full lists open as playlists). */
    val watchLater = FeedState(scope) { InnerTube.playlist("WL", it) }
    val liked = FeedState(scope) { InnerTube.playlist("LL", it) }
    private val prefs = context.getSharedPreferences(CHANNELS_PREFS, Context.MODE_PRIVATE)
    var channels by mutableStateOf(readChannels())
        private set
    var playlists by mutableStateOf<List<PlaylistRef>>(emptyList())
        private set
    private val scope = scope
    private var channelsJob: Job? = null
    /** Subscriptions has been on screen since it was last (re)loaded. */
    private var subscriptionsShown = false

    /** Once per session (the kept row shows meanwhile); again only after [reset]. */
    fun ensureChannels() {
        if (channelsJob != null) return
        channelsJob = scope.launch {
            runCatching { InnerTube.channels() }
                .onSuccess { channels = it; writeChannels(it) }
                .onFailure { channelsJob = null } // the next look at the tab tries again
        }
    }
    fun loadPlaylists() = scope.launch { runCatching { InnerTube.playlists() }.onSuccess { playlists = it } }

    /**
     * Signed in: reads Subscriptions and its channel row ahead, once Home's first page is in (so
     * it never competes with what's on screen), or after [WARM_UP_WAIT_MS] if Home isn't asked for.
     */
    suspend fun warmUp() {
        withTimeoutOrNull(WARM_UP_WAIT_MS) { snapshotFlow { home.waiting || home.loading }.first { !it } }
        if (!Account.signedIn) return
        subscriptions.ensureLoaded()
        ensureChannels()
    }

    /**
     * The Subscriptions tab is on screen. A page read ahead long ago is reloaded before it's seen,
     * and so is one whose read-ahead failed (a blip at start shouldn't greet the tab with an error).
     */
    fun showSubscriptions() {
        val failedAhead = subscriptions.error != null && subscriptions.videos.isEmpty() && !subscriptions.loading
        if (!subscriptionsShown && (failedAhead || subscriptions.olderThan(STALE_AHEAD_MS))) subscriptions.refresh()
        else subscriptions.ensureLoaded()
        subscriptionsShown = true
        ensureChannels()
    }

    fun playlistFeed(id: String) =
        if (id == "DL") FeedState(scope) { FeedPage(Downloads.sortedVideos(), null) } else FeedState(scope) { InnerTube.playlist(id, it) }

    /** The region changed: everything that came from the old one is read again. */
    fun regionChanged() {
        home.reset(); publicHome.reset(); trending.forEach { it.reset() }; regional.forEach { it.reset() }
    }

    fun reset() {
        home.reset(); subscriptions.reset(); history.reset(); watchLater.reset(); liked.reset()
        channelsJob?.cancel(); channelsJob = null; subscriptionsShown = false
        channels = emptyList(); playlists = emptyList()
        prefs.edit().remove(KEY_CHANNELS).apply()
    }

    private fun readChannels(): List<ChannelRef> = runCatching {
        val arr = JSONArray(prefs.getString(KEY_CHANNELS, null) ?: return emptyList())
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ChannelRef(o.getString("id"), o.optString("name"), o.optString("avatar").ifBlank { null })
        }
    }.getOrElse { prefs.edit().remove(KEY_CHANNELS).apply(); emptyList() }

    private fun writeChannels(list: List<ChannelRef>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("avatar", it.avatar ?: "")) }
        prefs.edit().putString(KEY_CHANNELS, arr.toString()).apply()
    }

    private companion object {
        const val CHANNELS_PREFS = "library"
        const val KEY_CHANNELS = "channels"
        const val WARM_UP_WAIT_MS = 6_000L
        /** A Subscriptions page read ahead this long before the tab is first opened is read again. */
        const val STALE_AHEAD_MS = 10 * 60_000L
    }
}

/**
 * A list state that animates back to the top whenever [signal] changes (tapping the
 * already-selected tab). The value it was created with is ignored, so merely showing a
 * tab never scrolls it.
 */
@Composable
fun rememberScrollToTop(signal: Int): LazyListState {
    val state = rememberLazyListState()
    val initial = remember { signal }
    LaunchedEffect(signal) { if (signal != initial) state.animateScrollToItem(0) }
    return state
}

/** The narrowest a card gets in a grid: one a row on a phone, two on an open Fold, four on a landscape tablet. */
private val GridCardMin = 280.dp

/**
 * Cards a row on this window (Rail 3 grids): the page's width (right of the rail) over [GridCardMin], at most four.
 * A wide window always gets two: an upright 600–643 dp tablet (Galaxy Tab A, Lenovo Tab M8) has under 560 dp
 * right of the rail and showed one phone card stretched across it (a Threads report, 2026-11-04).
 */
@Composable
fun gridColumns(): Int {
    val window = LocalWindowLayout.current
    val width = LocalConfiguration.current.screenWidthDp.dp - if (window.wide) RailWidth else 0.dp
    // A TV is seen from across the room at 960 dp: four a row, as TV apps do (three at 280 looked like a tablet's).
    return (width / if (window.tv) TvCardMin else GridCardMin).toInt().coerceIn(if (window.wide) 2 else 1, 4)
}

/** A TV's narrowest card (Android TV, Tv.kt). */
private val TvCardMin = 200.dp

/**
 * Video cards, [columns] a row: a grid kept inside the page's LazyColumn, so headers and the
 * trailing loader stay ordinary items. One column is exactly the phone's list.
 */
fun LazyListScope.videoCards(
    videos: List<VideoItem>,
    columns: Int,
    onOpen: (VideoItem) -> Unit,
    /** A card of its own in the grid's second spot (Home's Shorts card); grids only. */
    extra: (@Composable (Modifier) -> Unit)? = null,
    /** Given to the first card, so a TV remote can be put there (fresh search results). */
    firstFocus: FocusRequester? = null,
    /** Cards can be swiped right into "Not interested" (Home). */
    swipeAway: Boolean = false,
) {
    val videos = videos.filterNot(Dismissed::hides)
    @Composable
    fun Card(video: VideoItem, modifier: Modifier) {
        if (swipeAway) SwipeAway(video, modifier) { m -> VideoCard(video, onClick = { onOpen(video) }, modifier = m) }
        else VideoCard(video, onClick = { onOpen(video) }, modifier = modifier)
    }
    fun Modifier.first(video: VideoItem) = if (firstFocus != null && video === videos.firstOrNull()) focusRequester(firstFocus) else this
    if (columns <= 1) {
        items(videos, key = { it.id }) { video -> Card(video, Modifier.first(video).animateItem()) }
        return
    }
    val cells: List<Any> = if (extra != null && videos.isNotEmpty()) videos.take(1) + ExtraCell + videos.drop(1) else videos
    // A row keeps its first video's key (always a video), so rows already shown stay put as more load.
    items(cells.chunked(columns), key = { row -> "row-" + (row.first() as VideoItem).id }) { row ->
        Row(Modifier.animateItem().fillMaxWidth().padding(horizontal = 5.dp)) {
            row.forEach { cell ->
                if (cell is VideoItem) Card(cell, Modifier.weight(1f).first(cell))
                else extra?.invoke(Modifier.weight(1f))
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Where [videoCards]' extra card goes among the videos. */
private object ExtraCell

/**
 * Cards taken out with "Not interested" / "Don't recommend channel" (#16), gone from every feed at once.
 * Kept for this run of the app only: the account remembers, so the next load leaves them out itself.
 */
object Dismissed {
    private val videos = mutableStateMapOf<String, Unit>()
    private val channels = mutableStateMapOf<String, Unit>()

    fun hides(video: VideoItem) = video.id in videos || (video.channelUrl?.let { it in channels } == true)

    fun hide(video: VideoItem, channel: Boolean) {
        if (channel) video.channelUrl?.let { channels[it] = Unit } else videos[video.id] = Unit
    }

    fun restore(video: VideoItem, channel: Boolean) {
        if (channel) video.channelUrl?.let(channels::remove) else videos.remove(video.id)
    }
}

/** A feed as a column of video cards with infinite scroll and designed loading/error states. */
@Composable
fun FeedList(
    feed: FeedState,
    contentPadding: PaddingValues,
    onOpen: (VideoItem) -> Unit,
    header: LazyListScope.() -> Unit = {},
    scrollToTop: Int = 0,
    pullToRefresh: Boolean = true,
    /** Collapsing header height: the refresh spinner appears just below it. */
    indicatorTop: Dp = 0.dp,
    /** A card of its own in a grid's second spot (wide windows only). */
    gridExtra: (@Composable (Modifier) -> Unit)? = null,
    /** Shows only the videos this accepts (a playlist's chips); null shows them all. */
    filter: ((VideoItem) -> Boolean)? = null,
    /** Set: the videos are shorts, shown as the Shorts tab's grid, and a tap opens Shorts at that one. */
    shortsOpen: ((List<VideoItem>, Int) -> Unit)? = null,
    /** Cards swipe right into "Not interested" (Home). */
    swipeAway: Boolean = false,
    /** The video in focus plays muted in its card (Home and Trending; HomePreview.kt). */
    autoplay: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    val list = rememberScrollToTop(scrollToTop)
    if (autoplay) HomeAutoplay(list)
    // Fresh content always starts at the top (first load and every refresh).
    LaunchedEffect(feed.generation) { list.scrollToItem(0) }
    val nearEnd by remember {
        derivedStateOf {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, feed.videos.size) { if (nearEnd && feed.videos.isNotEmpty()) feed.loadMore() }
    val columns = gridColumns()
    val shown = if (filter == null) feed.videos else feed.videos.filter(filter)
    PullToRefresh(enabled = pullToRefresh, refreshing = feed.refreshing, onRefresh = feed::refresh, topPadding = indicatorTop) {
    LazyColumn(state = list, contentPadding = contentPadding) {
        header()
        if (shortsOpen != null) shortTiles(shown) { i -> shortsOpen(shown, i) } else videoCards(shown, columns, onOpen, extra = gridExtra, swipeAway = swipeAway)
        if (filter != null && shown.isEmpty() && feed.videos.isNotEmpty() && !feed.hasMore && !feed.loading) item {
            Text(
                stringResource(R.string.ui_filter_no_match),
                color = c.onSurfaceVariant, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
        }
        when {
            // No keys on these trailing items: a keyed loader at index 0 makes LazyColumn
            // hold it in view when videos arrive above it, landing at the bottom of the page.
            feed.error != null && feed.videos.isEmpty() -> item {
                EmptyState(
                    icon = Icons.Rounded.CloudOff,
                    title = stringResource(R.string.ui_feed_error_title),
                    body = feed.error.orEmpty(),
                    action = { PillButton(stringResource(R.string.ui_try_again), { feed.refresh() }) },
                )
            }
            feed.loading || feed.hasMore -> item {
                Box(Modifier.fillMaxWidth().padding(28.dp), Alignment.Center) {
                    MorphLoader(color = c.primary, strokeWidth = 4.dp, modifier = Modifier.size(32.dp))
                }
            }
        }
    }
    }
}

/**
 * Swipe down at the top to reload (replaces the old refresh button). The indicator uses
 * the theme's colors and sits just under the screen header.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PullToRefresh(enabled: Boolean, refreshing: Boolean, onRefresh: () -> Unit, topPadding: Dp = 0.dp, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    val c = MaterialTheme.colorScheme
    val pull = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        state = pull,
        indicator = {
            // The app's own loader instead of the system arrow.
            val f = pull.distanceFraction
            if (refreshing || f > 0f) {
                val k = if (refreshing) 1f else f.coerceIn(0f, 1f)
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = topPadding + 8.dp)
                        .graphicsLayer { translationY = (k - 1f) * 40.dp.toPx(); alpha = k; scaleX = 0.6f + 0.4f * k; scaleY = 0.6f + 0.4f * k }
                        .size(44.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(c.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { MorphLoader(color = c.onPrimaryContainer, modifier = Modifier.size(26.dp)) }
            }
        },
    ) { content() }
}
