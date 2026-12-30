package com.decio.skipii

import android.content.ComponentName
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The UI's view of playback. Holds the MediaController plus everything the player
 * screens render, as snapshot state so only readers recompose.
 */
@Stable
class PlayerState(private val scope: CoroutineScope) {
    var controller by mutableStateOf<MediaController?>(null)
        internal set

    /** What's loaded (or loading). Null means nothing — no mini-player. */
    var current by mutableStateOf<VideoItem?>(null)
        private set
    var details by mutableStateOf<VideoDetails?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** [error] is YouTube's bot check: the panel adds its own advice and Open in YouTube. */
    var botCheck by mutableStateOf(false)
        private set

    var isPlaying by mutableStateOf(false)
    /** What plays is a live stream: no length, no seeking, the time shows LIVE, and a tap on it jumps to the live edge. */
    var live by mutableStateOf(false)
    /** Playing well behind the live edge (more than 10 seconds). */
    var liveBehind by mutableStateOf(false)
    /** How far behind the live edge playback is, in milliseconds (0 at the edge). */
    var liveOffsetMs by mutableLongStateOf(0L)
        private set
    var isBuffering by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var bufferedMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    /** The player's playback speed (see [PlaybackSpeed]). */
    var speed by mutableFloatStateOf(1f)
        private set

    init {
        // The service's stream recovery has no player event for its outcome: follow its state.
        scope.launch {
            snapshotFlow { StreamRecovery.recovering to StreamRecovery.failed }.collect { (_, failed) ->
                syncFromPlayer()
                if (failed != null && failed.first == current?.id) {
                    fail(failed.second)
                    isBuffering = false
                }
            }
        }
    }
    var videoAspect by mutableFloatStateOf(16f / 9f)
        private set
    /** Set once real frames have reported their size; the stream's own numbers no longer apply. */
    private var aspectFromFrames = false

    /**
     * The portrait player's shape: the video's own, within [StageMinAspect]..[StageMaxAspect].
     * Audio only keeps it too (Derek, 2026-10-14), so switching never moves the page.
     */
    val stageAspect: Float get() = videoAspect.coerceIn(StageMinAspect, StageMaxAspect).coerceAtLeast(stageFloor)
    /**
     * The flattest the stage may be for the window, so it stays within [StageMaxHeightShare]
     * of its height (a short split-screen pane); set by the shell from the window's size.
     */
    var stageFloor by mutableFloatStateOf(StageMinAspect)
    var firstFrameRendered by mutableStateOf(false)
        private set
    /**
     * The shared video surface still holds the frame from when audio only began. Turning video
     * back on switches straight away, so the picture stays hidden (thumbnail + spinner) until
     * the renderer draws a fresh frame, instead of showing that frozen one. Starting in audio
     * only, the surface has no frame of this video yet either.
     */
    var videoStale by mutableStateOf(AudioOnly.enabled)
        private set
    /** Only once video is wanted again: going into audio only, the last frame stays as the audio stage fades over it. */
    val hidesStaleVideo: Boolean get() = videoStale && !AudioOnly.enabled
    /** What the decoder is really producing, e.g. "1920×1080 · H.264 · itag 299". */
    var playingFormat by mutableStateOf<String?>(null)
        private set
    /** Height of the frames actually decoded; the quality label shows this when known. */
    var decodedHeight by mutableStateOf<Int?>(null)
        private set

    var expanded by mutableStateOf(false)
    /** Fullscreen: requested (button, swipe up; upright for a vertical video) or entered (rotation). */
    var fullscreen by mutableStateOf(false)
    /** Which bottom sheet is open over the player, if any. */
    var sheet by mutableStateOf<PlayerSheet?>(null)

    val comments = CommentsState(scope).apply {
        // NewPipe only knows chapters typed into the description; YouTube's auto chapters come
        // from the watch page the comments load from.
        onChapters = { id, chapters ->
            val d = details
            // The creator's or YouTube's chapters always win over the ones worked out here.
            if (d != null && d.item.id == id && (d.chapters.isEmpty() || d.autoChapters)) details = d.copy(chapters = chapters, autoChapters = false)
        }
    }

    /** The open video's captions (Captions.kt). */
    val captions = CaptionsState(scope) { controller?.currentPosition ?: positionMs }

    // ── Signed-in account state for the open video (full sync) ──
    /** Like/subscribe state from the account; null while loading or signed out. */
    /** Whether the open video is in Watch later (null: not known / signed out). */
    var inWatchLater by mutableStateOf<Boolean?>(null)
        private set
    private var watchLaterBusy = false

    var accountState by mutableStateOf<VideoAccountState?>(null)
        private set
    private var originalLike = LikeStatus.None
    /** A short message after an account action fails (shown briefly over the player). */
    var actionMessage by mutableStateOf<String?>(null)

    private var loadJob: Job? = null
    /** A video picked before the service connection finished; started on connect. */
    private var pendingStart: VideoItem? = null

    // ── Queue ──
    // The player's playlist is always [current, ...queue]: opening a video swaps the
    // current item, auto-advancing drops the finished one. Items carry only an id across
    // the controller boundary, so the full VideoItems are remembered here.
    private val known = HashMap<String, VideoItem>()
    /** Videos after the current one, in play order. */
    var queue by mutableStateOf<List<VideoItem>>(emptyList())
        private set

    /** Videos that join the queue once the one being opened starts (Play all / Shuffle). */
    private var pendingQueue: List<VideoItem> = emptyList()

    /** Plays [videos] from the first (shuffled first when [shuffle]); the rest of them go in the queue. */
    fun playAll(videos: List<VideoItem>, shuffle: Boolean) {
        val list = videos.distinctBy { it.id }.let { if (shuffle) it.shuffled() else it }
        val first = list.firstOrNull() ?: return
        val rest = list.drop(1)
        pendingQueue = emptyList()
        clearQueue()
        if (current?.id == first.id && error == null) {
            expanded = true
            addAll(rest)
            return
        }
        open(first)
        pendingQueue = rest
    }

    private fun addAll(items: List<VideoItem>) {
        val player = controller ?: return
        items.forEach { known[it.id] = it; player.addMediaItem(mediaItemFor(it)) }
    }

    /** Pauses (leaving the app with background play switched off). */
    fun pausePlayback() { controller?.pause() }

    /** Takes [video] out of [playlist] on the account; [onDone] runs once it has gone. */
    fun removeFromPlaylist(playlist: PlaylistRef, video: VideoItem, onDone: () -> Unit) {
        scope.launch {
            runCatching { InnerTube.setInPlaylist(playlist.id, video.id, false) }
                .onSuccess { onDone(); actionMessage = str(R.string.ui_removed_from, playlist.title) }
                .onFailure { actionMessage = it.message ?: str(R.string.player_error_no_stream) }
        }
    }

    /**
     * A video with no chapters gets some worked out from its captions (AutoChapters.kt), shown in the bar and the
     * chapter list like any others. They give way if YouTube's or the creator's turn up.
     */
    private fun makeChapters(d: VideoDetails) {
        // The language the video is spoken in: its auto-generated track's, else the creator's only / English track. Never an
        // arbitrary first track (that was sometimes Arabic, and the chapters came out in it).
        val spoken = d.captions.firstOrNull { it.auto }?.base
        val tracks = listOfNotNull(
            if (spoken != null) d.captions.firstOrNull { !it.auto && it.base == spoken } else null,
            d.captions.firstOrNull { it.auto },
            d.captions.singleOrNull(),
            d.captions.firstOrNull { it.base == "en" },
        ).distinct().take(3)
        if (tracks.isEmpty()) return
        // The words of the transcript must be in the same writing as the video's own title: a transcript in another
        // script (an Arabic one under an English title) is the wrong track, and is passed over rather than used.
        val titleScript = AutoChapters.script(d.item.title + " " + d.description.orEmpty().take(300))
        scope.launch {
            val chapters = runCatching {
                val intro = str(R.string.auto_chapter_intro)
                val ms = d.item.durationSec * 1000L
                var made = emptyList<Chapter>()
                for (track in tracks) {
                    val cues = CaptionFiles.load(track)
                    val said = AutoChapters.script(cues.filter { !it.sound }.take(200).joinToString(" ") { it.text })
                    if (titleScript != null && said != null && said != titleScript) continue
                    made = AutoChapters.generate(cues, ms, intro)
                    break
                }
                made
            }.onFailure { if (it is CancellationException) throw it }.getOrNull().orEmpty()
            val now = details
            if (chapters.isNotEmpty() && now != null && now.item.id == d.item.id && now.chapters.isEmpty()) {
                details = now.copy(chapters = chapters, autoChapters = true)
            }
        }
    }

    /** The stream info gave no view count: asks the watch data for it, and shows it when it comes. */
    private fun fillViews(d: VideoDetails) {
        scope.launch {
            val views = runCatching { InnerTube.viewCount(d.item.id) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(-1L)
            val now = details
            if (views > 0 && now != null && now.item.id == d.item.id) details = now.copy(item = now.item.copy(views = views))
        }
    }

    /** Starts YouTube's Mix for the open video (or, failing that, what it recommends next): TV-style endless play. */
    fun startTv() {
        val item = current ?: return
        scope.launch {
            actionMessage = str(R.string.player_start_tv_loading)
            val mix = runCatching { InnerTube.mix(item.id) }.getOrDefault(emptyList())
                .ifEmpty { details?.related.orEmpty() }
            val rest = mix.filter { it.id != item.id }
            if (rest.isEmpty()) { actionMessage = str(R.string.player_start_tv_none); return@launch }
            TvSessions.begin(item, listOf(item) + rest)
            playAll(listOf(item) + rest, shuffle = false)
            actionMessage = str(R.string.player_start_tv_started, rest.size)
        }
    }

    /** A stream that hasn't started, tapped: nothing to play, so [UpcomingDialog] says when it starts. */
    var upcoming by mutableStateOf<VideoItem?>(null)

    fun open(item: VideoItem, expand: Boolean = true) {
        if (item.upcomingAtMs != null) { upcoming = item; return }
        // A playlist that was still waiting to start (Play all, Catch up) ends with whatever is opened instead.
        pendingQueue = emptyList()
        if (expand) expanded = true
        if (current?.id == item.id && error == null) return
        known[item.id] = item
        RecentWatched.record(item)
        show(item, startPlayback = true)
    }

    /**
     * Shows [item] as the current video: details, comments and account state load; with
     * [startPlayback] it also becomes the playing item (otherwise the player already moved
     * to it, e.g. the queue advanced).
     */
    private var openedAt = 0L

    private fun show(item: VideoItem, startPlayback: Boolean) {
        openedAt = android.os.SystemClock.elapsedRealtime()
        if (loop) { loop = false; controller?.repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF }
        TvSessions.onShow(item.id)
        Log.i("SkipiiTime", "open ${item.id}")
        if (startPlayback) Net.prewarmMediaConnection()
        current = item
        details = null
        error = null
        botCheck = false
        firstFrameRendered = false
        videoAspect = 16f / 9f
        aspectFromFrames = false
        decodedHeight = null
        playingFormat = null
        loading = true
        sheet = null
        comments.clearFor(item.id)
        captions.clear()
        accountState = null
        inWatchLater = null
        CommentTranslation.reset()
        loadAccountState(item.id)
        loadJob?.cancel()
        loadJob = scope.launch {
            runCatching { YouTube.details(item.id) }
                .onSuccess { d ->
                    Log.i("SkipiiTime", "details +${android.os.SystemClock.elapsedRealtime() - openedAt}ms")
                    details = d
                    // The player takes the video's shape before its first frame arrives.
                    if (!aspectFromFrames) d.aspect?.let { videoAspect = it }
                    // Comments wait for the stream data: their request duplicates the video
                    // page fetch and only slowed down the critical path.
                    comments.load(item.id)
                    known[item.id] = d.item
                    captions.useTracks(d.captions)
                    if (d.chapters.isEmpty()) makeChapters(d)
                    if (d.item.views <= 0) fillViews(d)
                    if (!d.playable) error = str(R.string.player_error_no_stream)
                    else if (startPlayback) startPlayback(d.item)
                }
                .onFailure {
                    // Cancelled by the next open (a bot-check wait can last ~40 s): this
                    // video's outcome no longer matters, and the new load owns the state.
                    if (it is CancellationException) throw it
                    Log.w(TAG, "details failed for ${item.id}", it)
                    // Saved on the phone: it plays without the details (no connection needed).
                    Downloads.item(item.id)?.let { d ->
                        if (startPlayback) {
                            val saved = d.toVideo()
                            details = VideoDetails(item = saved, description = "", likes = 0, subscribers = 0, related = emptyList(), playable = true, quality = d.height?.let { h -> "${h}p" }, qualities = emptyList())
                            known[item.id] = saved
                            comments.load(item.id)
                            startPlayback(item)
                        }
                        loading = false
                        return@launch
                    }
                    fail(it)
                    // Comments wait for details; without this their spinner never stopped.
                    comments.load(item.id)
                }
            loading = false
        }
    }

    private fun loadAccountState(id: String) {
        if (!Account.signedIn) return
        scope.launch {
            runCatching { InnerTube.videoState(id) }
                .onSuccess { if (current?.id == id) { accountState = it; originalLike = it.like } }
                .onFailure { Log.w(TAG, "account state for $id", it) }
        }
        loadWatchLater(id)
    }

    private fun loadWatchLater(id: String) {
        scope.launch {
            runCatching { InnerTube.saveChoices(id) }
                .onSuccess { list ->
                    val wl = list.firstOrNull { it.id == "WL" }?.contains
                    if (current?.id == id && !watchLaterBusy && wl != null) inWatchLater = wl
                }
                .onFailure { Log.w(TAG, "watch later state for $id", it) }
        }
    }

    private fun mediaItemFor(item: VideoItem) = MediaItem.Builder()
        .setMediaId(item.id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.title)
                .setArtist(item.channel)
                .setArtworkUri(item.thumbnail?.toUri())
                .build(),
        )
        .build()

    private fun startPlayback(item: VideoItem) {
        val player = controller ?: run { pendingStart = item; return }
        // Pick up where this video was left off (ResumeStore; written by the service).
        replaceCurrent(player, item, positionMs = HomePreview.takeHandOff(item.id) ?: RemoteProgress.startFor(item, ResumeStore.startPosition(item.id)))
        player.play()
        if (pendingQueue.isNotEmpty()) {
            val rest = pendingQueue
            pendingQueue = emptyList()
            addAll(rest)
        }
    }

    /**
     * Puts [item] in the current slot, keeping the queue behind it: insert after, jump to
     * it, drop the old one. (setMediaItem would wipe the queue; replaceMediaItem with the
     * same id would keep the old media source, so a quality change wouldn't apply.)
     */
    private fun replaceCurrent(player: MediaController, item: VideoItem, positionMs: Long) {
        applyQualityPin(player)
        if (player.mediaItemCount == 0) {
            player.setMediaItem(mediaItemFor(item), positionMs)
        } else {
            // The controller reports the transition synchronously inside seekTo; the flag
            // stops onPlayerMovedTo from trimming while this swap is half done.
            swapping = true
            try {
                val index = player.currentMediaItemIndex
                player.addMediaItem(index + 1, mediaItemFor(item))
                player.seekTo(index + 1, positionMs)
                player.removeMediaItem(index)
            } finally {
                swapping = false
            }
        }
        player.prepare()
    }

    /** Plays right after the current video. Nothing playing: starts it in the mini-player. */
    fun playNext(item: VideoItem) {
        val player = controller ?: return
        known[item.id] = item
        if (current == null || player.mediaItemCount == 0) { open(item, expand = false); return }
        player.addMediaItem(player.currentMediaItemIndex + 1, mediaItemFor(item))
        actionMessage = str(R.string.player_playing_next)
        continueIfEnded(player)
    }

    /** Queued after the current video already finished: carry on into it, as YouTube does. */
    private fun continueIfEnded(player: MediaController) {
        if (player.playbackState == Player.STATE_ENDED && player.currentMediaItemIndex + 1 < player.mediaItemCount) {
            player.seekTo(player.currentMediaItemIndex + 1, 0L)
            player.play()
        }
    }

    fun addToQueue(item: VideoItem) {
        val player = controller ?: return
        known[item.id] = item
        if (current == null || player.mediaItemCount == 0) { open(item, expand = false); return }
        player.addMediaItem(mediaItemFor(item))
        actionMessage = str(R.string.player_added_to_queue)
        continueIfEnded(player)
    }

    /** The bar's Next: the queue's first video (the bar only offers it while the queue has one). */
    fun playNextUp() {
        if (queue.isNotEmpty()) { Haptics.fire(Haptics.Kind.TAP, Haptics.Category.PLAYER); playFromQueue(0) }
    }

    /** The chapter playing at [ms], or null when the video has none. */
    fun chapterAt(ms: Long): String? =
        details?.chapters?.lastOrNull { it.startMs <= ms }?.title?.takeIf { it.isNotBlank() }

    /** [index] into [queue]. */
    fun playFromQueue(index: Int) {
        val player = controller ?: return
        player.seekTo(player.currentMediaItemIndex + 1 + index, 0L)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    /** Moves the queued video at [from] to [to] (both counted in [queue]). */
    fun moveInQueue(from: Int, to: Int) {
        val player = controller ?: return
        val base = player.currentMediaItemIndex + 1
        if (from == to || from !in queue.indices || to !in queue.indices) return
        player.moveMediaItem(base + from, base + to)
    }

    /** The video whose end should stop playback rather than roll into the queue (Up next's Cancel). */
    private var stopAfter: String? = null
    private var lastItemId: String? = null

    fun cancelUpNext() { stopAfter = current?.id }

    /** Repeats the open video until switched off; opening another video switches it off (as on YouTube). */
    var loop by mutableStateOf(false)
        private set

    fun toggleLoop() {
        loop = !loop
        controller?.repeatMode = if (loop) androidx.media3.common.Player.REPEAT_MODE_ONE else androidx.media3.common.Player.REPEAT_MODE_OFF
        Haptics.fire(Haptics.Kind.TICK, Haptics.Category.PLAYER)
    }

    /** What Autoplay next rolls into when nothing is queued: the first of More videos (null when it's off). */
    val autoplayCandidate: VideoItem?
        get() = if (!AutoplayNext.on || queue.isNotEmpty() || live) null
        else details?.related?.firstOrNull { it.id != current?.id && !it.live && it.upcomingAtMs == null && !looksLikeShort(it) }

    private fun autoplayRelated() {
        val item = autoplayCandidate ?: return
        if (stopAfter != null && stopAfter == current?.id) { stopAfter = null; return }
        open(item, expand = false)
    }

    fun removeFromQueue(index: Int) {
        val player = controller ?: return
        player.removeMediaItem(player.currentMediaItemIndex + 1 + index)
    }

    fun clearQueue() {
        val player = controller ?: return
        val from = player.currentMediaItemIndex + 1
        if (from < player.mediaItemCount) player.removeMediaItems(from, player.mediaItemCount)
    }

    private fun rebuildQueue() {
        val player = controller ?: return
        val from = player.currentMediaItemIndex + 1
        queue = (from until player.mediaItemCount).map { i -> itemFor(player.getMediaItemAt(i)) }
    }

    private fun itemFor(media: MediaItem): VideoItem = known[media.mediaId] ?: VideoItem(
        id = media.mediaId,
        title = media.mediaMetadata.title?.toString().orEmpty(),
        channel = media.mediaMetadata.artist?.toString().orEmpty(),
        channelUrl = null,
        thumbnail = media.mediaMetadata.artworkUri?.toString(),
        avatar = null,
        durationSec = 0,
        views = -1,
        uploaded = null,
    ).also { known[media.mediaId] = it }

    /** The player moved on by itself (queue advanced, notification "next"): follow it. */
    private var swapping = false

    private fun onPlayerMovedTo(media: MediaItem) {
        val player = controller ?: return
        if (swapping || media.mediaId.isBlank()) return
        // Keep the playlist as [current, ...queue]: finished items fall off the front.
        if (player.currentMediaItemIndex > 0) player.removeMediaItems(0, player.currentMediaItemIndex)
        if (media.mediaId != current?.id) show(itemFor(media), startPlayback = false)
    }

    // ── SponsorBlock (segments fetched by the service; read here for the UI) ──
    val segments: List<SponsorBlock.Segment>
        get() = current?.id?.let { SponsorBlock.forUi[it] }.orEmpty()

    /** The "Ask" segment playback is inside right now, if any — drives the Skip pill. */
    val askSegment: SponsorBlock.Segment?
        get() = if (!SponsorBlock.enabled) null else segments.firstOrNull {
            it.action == SponsorBlock.Action.Button && positionMs in it.startMs until it.endMs - 500
        }

    fun skipSegment(segment: SponsorBlock.Segment) = seekTo(segment.endMs)

    fun undoSkip(skip: SponsorBlock.Skip) {
        if (skip.videoId == current?.id) seekTo(skip.segment.startMs)
        SponsorBlock.lastSkip = null
    }

    /** After sign-in or sign-out: reload (or drop) the open video's account state. */
    fun refreshAccountState() {
        val item = current ?: return
        accountState = null
        inWatchLater = null
        if (!Account.signedIn) return
        loadWatchLater(item.id)
        scope.launch {
            runCatching { InnerTube.videoState(item.id) }
                .onSuccess { if (current?.id == item.id) { accountState = it; originalLike = it.like } }
                .onFailure { Log.w(TAG, "account state for ${item.id}", it) }
        }
    }

    /** Like count adjusted for the user's own change since the video opened. */
    val displayLikes: Long
        get() {
            val base = details?.likes ?: return -1
            val now = accountState?.like ?: return base
            return base + when {
                now == LikeStatus.Like && originalLike != LikeStatus.Like -> 1
                now != LikeStatus.Like && originalLike == LikeStatus.Like -> -1
                else -> 0
            }
        }

    fun setLike(target: LikeStatus) {
        val id = current?.id ?: return
        val before = accountState ?: return
        val next = if (before.like == target) LikeStatus.None else target
        accountState = before.copy(like = next)
        Haptics.fire(Haptics.Kind.CONFIRM, Haptics.Category.CONTENT)
        scope.launch {
            runCatching { InnerTube.setLike(id, next) }
                .onFailure {
                    if (it is CancellationException) throw it
                    // Only undo what this tap did: not on another video, and not over a newer like change.
                    if (current?.id == id && accountState?.like == next) accountState = accountState?.copy(like = before.like)
                    actionMessage = str(R.string.player_like_failed)
                    Haptics.fire(Haptics.Kind.ERROR, Haptics.Category.CONTENT)
                }
        }
    }

    fun toggleSubscribe() {
        val before = accountState ?: return
        val channelId = before.channelId
            ?: details?.item?.channelUrl?.substringAfter("/channel/", "")?.takeIf { it.startsWith("UC") }
            ?: return
        val subscribe = before.subscribed != true
        accountState = before.copy(subscribed = subscribe, channelId = channelId)
        Haptics.fire(Haptics.Kind.CONFIRM, Haptics.Category.CONTENT)
        scope.launch {
            runCatching { InnerTube.setSubscribed(channelId, subscribe) }
                .onSuccess { if (!subscribe) Bells.forget(channelId) }
                .onFailure { accountState = before; actionMessage = str(R.string.player_subscribe_failed); Haptics.fire(Haptics.Kind.ERROR, Haptics.Category.CONTENT) }
        }
    }

    /** Long-press Save. Runs here, not in the sheet: closing the sheet would cancel its scope mid-request. */
    fun saveToWatchLater(video: VideoItem) {
        scope.launch {
            runCatching { InnerTube.setInWatchLater(video.id, true) }
                .onSuccess { if (current?.id == video.id) inWatchLater = true; actionMessage = str(R.string.player_saved_watch_later); Haptics.fire(Haptics.Kind.SUCCESS, Haptics.Category.CONTENT) }
                .onFailure { actionMessage = str(R.string.player_watch_later_failed); Haptics.fire(Haptics.Kind.ERROR, Haptics.Category.CONTENT); Log.w(TAG, "watch later ${video.id}", it) }
        }
    }

    /** The Watch later button: lights up when saved, a second tap takes the video out again. */
    fun toggleWatchLater(video: VideoItem) {
        if (watchLaterBusy) return
        val add = inWatchLater != true
        val before = inWatchLater
        watchLaterBusy = true
        inWatchLater = add
        Haptics.fire(Haptics.Kind.CONFIRM, Haptics.Category.CONTENT)
        scope.launch {
            runCatching { InnerTube.setInWatchLater(video.id, add) }
                .onSuccess { actionMessage = str(if (add) R.string.player_saved_watch_later else R.string.player_removed_watch_later) }
                .onFailure {
                    Haptics.fire(Haptics.Kind.ERROR, Haptics.Category.CONTENT)
                    if (current?.id == video.id) inWatchLater = before
                    actionMessage = str(R.string.player_watch_later_failed)
                    Log.w(TAG, "watch later ${video.id}", it)
                }
            watchLaterBusy = false
        }
    }

    /** "Not interested" on a card (#16): it leaves the feeds now, and YouTube learns from it. */
    fun notInterested(video: VideoItem) = sendFeedback(video, video.feedback?.notInterested, channel = false)

    /** "Don't recommend channel" (#16): every card of that channel leaves the feeds. */
    fun dontRecommendChannel(video: VideoItem) = sendFeedback(video, video.feedback?.dontRecommend, channel = true)

    private fun sendFeedback(video: VideoItem, token: String?, channel: Boolean) {
        token ?: return
        Dismissed.hide(video, channel)
        scope.launch {
            runCatching { InnerTube.sendFeedback(token) }
                .onSuccess { actionMessage = str(if (channel) R.string.player_channel_not_recommended else R.string.player_not_interested_done) }
                .onFailure {
                    Dismissed.restore(video, channel)
                    actionMessage = str(R.string.player_feedback_failed)
                    Log.w(TAG, "feedback for ${video.id} (channel: $channel)", it)
                }
        }
    }

    // ── Save to playlist (GitHub issue #12) ──
    /** The video the "Save to playlist" sheet is open for; null = closed. */
    var playlistTarget by mutableStateOf<VideoItem?>(null)
        private set
    /** Its playlists (Watch later first); null while loading. */
    var playlistChoices by mutableStateOf<List<PlaylistChoice>?>(null)
        private set
    var playlistError by mutableStateOf<String?>(null)
        private set
    private var choicesJob: Job? = null

    fun openPlaylists(video: VideoItem) {
        playlistTarget = video
        playlistChoices = null
        playlistError = null
        choicesJob?.cancel()
        choicesJob = scope.launch {
            runCatching { InnerTube.saveChoices(video.id) }
                .onSuccess { choices -> if (playlistTarget?.id == video.id) playlistChoices = choices }
                .onFailure {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "playlists for ${video.id}", it)
                    if (playlistTarget?.id == video.id) playlistError = YouTube.friendlyError(it)
                }
        }
    }

    fun closePlaylists() {
        choicesJob?.cancel()
        playlistTarget = null
    }

    /** Runs here, not in the sheet: closing the sheet mid-request would cancel it. */
    fun setInPlaylist(video: VideoItem, choice: PlaylistChoice, add: Boolean) {
        fun mark(value: Boolean?) {
            playlistChoices = playlistChoices?.map { if (it.id == choice.id) it.copy(contains = value) else it }
            if (choice.id == "WL" && current?.id == video.id) inWatchLater = value ?: inWatchLater
        }
        mark(add)
        scope.launch {
            runCatching { InnerTube.setInPlaylist(choice.id, video.id, add) }
                .onSuccess { actionMessage = if (add) str(R.string.player_saved_to, choice.title) else str(R.string.player_removed_from, choice.title) }
                .onFailure {
                    mark(choice.contains)
                    actionMessage = str(R.string.player_playlist_update_failed, choice.title)
                    Log.w(TAG, "playlist ${choice.id} ${video.id}", it)
                }
        }
    }

    fun createPlaylist(video: VideoItem, title: String, privacy: String) {
        scope.launch {
            runCatching { InnerTube.createPlaylist(title, privacy, video.id) }
                .onSuccess { id ->
                    val made = PlaylistChoice(id, title, contains = true, privacy = privacy)
                    playlistChoices = playlistChoices?.let { list ->
                        val wl = list.takeWhile { it.id == "WL" }
                        wl + made + list.drop(wl.size)
                    }
                    actionMessage = str(R.string.player_saved_to, title)
                }
                .onFailure { actionMessage = str(R.string.player_create_playlist_failed); Log.w(TAG, "create playlist", it) }
        }
    }

    /**
     * Switches quality (null = Auto). The media source is rebuilt from the cached stream
     * info at the same position, keeping play/pause as it was.
     */
    fun setQuality(height: Int?) {
        val before = QualityPreference.height
        QualityPreference.set(height)
        val player = controller ?: return
        val item = details?.item ?: current ?: return
        if (switchesSeamlessly(player, item, before, height)) {
            // One rung up or down (or back to Auto): the adaptive source stays, only the pin moves. What is buffered keeps
            // playing and the new quality arrives with the next segments, so playback never stops.
            applyQualityPin(player)
            details = details?.copy(quality = (height ?: decodedHeight)?.let { "${it}p" })
            return
        }
        val position = player.currentPosition
        val playWhenReady = player.playWhenReady
        replaceCurrent(player, item, position)
        player.playWhenReady = playWhenReady
        val info = StreamCache.get(item.id) ?: return
        details = details?.copy(quality = StreamSelection.pick(info).playedHeight?.let { "${it}p" })
    }

    /** Pins the adaptive video set to the chosen height (or frees it for Auto) with the player's video size limits. */
    private fun applyQualityPin(player: MediaController) {
        val h = QualityPreference.height
        val params = player.trackSelectionParameters.buildUpon().apply {
            if (h == null) {
                setMinVideoSize(0, 0)
                setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            } else {
                setMinVideoSize(0, h)
                setMaxVideoSize(Int.MAX_VALUE, h)
            }
        }.build()
        if (params != player.trackSelectionParameters) player.trackSelectionParameters = params
    }

    /**
     * Whether a change from [before] to [after] can be made on the playing adaptive source: it must really hold several
     * qualities, and the new one must be at most one rung of the ladder from what is on screen (Auto always can).
     * Further jumps rebuild the source, so playback waits for the new quality.
     */
    private fun switchesSeamlessly(player: MediaController, item: VideoItem, before: Int?, after: Int?): Boolean {
        val info = StreamCache.get(item.id) ?: return false
        val ladder = StreamSelection.autoLadder(info).map { it.height }
        if (ladder.size < 2 || (before != null && before !in ladder)) return false
        val formats = player.currentTracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }.sumOf { it.length }
        if (formats < 2) return false
        if (after == null) return true
        if (after !in ladder) return false
        val shown = decodedHeight ?: return false
        val from = ladder.indices.minByOrNull { kotlin.math.abs(ladder[it] - shown) } ?: return false
        return kotlin.math.abs(ladder.indexOf(after) - from) <= 1
    }

    /**
     * Switches the audio track (a dub, the original, audio description) of the video playing. Like [setQuality] the media
     * source is rebuilt from the cached stream info at the same position, keeping play/pause as it was.
     */
    fun setAudioTrack(trackId: String) {
        val item = details?.item ?: current ?: return
        AudioTracks.choose(item.id, trackId)
        val player = controller ?: return
        val position = player.currentPosition
        val playWhenReady = player.playWhenReady
        replaceCurrent(player, item, position)
        player.playWhenReady = playWhenReady
        val info = StreamCache.get(item.id) ?: return
        details = details?.copy(audioTrackId = AudioTracks.resolve(info))
    }

    /** Tries made by themselves for a video YouTube refused (its bot check, a refused stream), before the error shows. */
    private val autoTries = HashMap<String, Int>()
    private var autoJob: kotlinx.coroutines.Job? = null

    /** After a refusal: waits a little and opens the video again with fresh links, twice, quietly; false when those are used up. */
    private fun scheduleAutoRetry(): Boolean {
        val item = current ?: return false
        val n = autoTries[item.id] ?: 0
        val delays = longArrayOf(5_000L, 15_000L)
        if (n >= delays.size) return false
        autoTries[item.id] = n + 1
        autoJob?.cancel()
        isBuffering = true
        autoJob = scope.launch {
            kotlinx.coroutines.delay(delays[n])
            if (current?.id == item.id && error == null) { StreamCache.invalidate(item.id); current = null; open(item, expand = false) }
        }
        return true
    }

    private fun fail(t: Throwable) {
        if (t is org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException && scheduleAutoRetry()) return
        error = YouTube.friendlyError(t)
        botCheck = t is org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
    }

    /** Fresh links too: the cached ones may be exactly what YouTube refused. */
    fun retry() = current?.let { item -> autoTries.remove(item.id); StreamCache.invalidate(item.id); current = null; open(item) }

    /**
     * The video in YouTube's own app (or the browser), from where it stopped: the way out when
     * YouTube's bot check refuses Skipii's requests ([botCheck]).
     */
    fun openInYouTube(context: android.content.Context) {
        val item = current ?: return
        val seconds = positionMs / 1000
        val url = YouTube.watchUrl(item.id) + if (seconds > 0) "&t=${seconds}s" else ""
        // The YouTube app first; else any app but this one (with YouTube links switched on for
        // Su Tube, a plain VIEW would come straight back here).
        val view = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(android.content.Intent(view).setPackage("com.google.android.youtube"))
            return
        } catch (_: android.content.ActivityNotFoundException) {
        }
        try {
            val chooser = android.content.Intent.createChooser(view, null)
                .putExtra(android.content.Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(context, MainActivity::class.java)))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (_: android.content.ActivityNotFoundException) {
            actionMessage = str(R.string.settings_no_app)
        }
    }

    /** Back to the live edge of a stream. */
    fun goLive() {
        val player = controller ?: return
        player.seekToDefaultPosition()
        if (!player.isPlaying) player.play()
    }

    // ── Sleep timer ──
    /** When the timer stops playback (wall clock, ms), or null when it isn't set for a time. */
    var sleepEndsAt by mutableStateOf<Long?>(null)
        private set
    /** The timer is set for the end of the video that is playing. */
    var sleepAtVideoEnd by mutableStateOf(false)
        private set
    private var sleepJob: Job? = null
    val sleepActive: Boolean get() = sleepEndsAt != null || sleepAtVideoEnd

    /** Sets the timer: [minutes] from now, the end of the video ([atVideoEnd]), or off (both empty). */
    fun setSleep(minutes: Int?, atVideoEnd: Boolean = false) {
        sleepJob?.cancel()
        sleepEndsAt = minutes?.let { System.currentTimeMillis() + it * 60_000L }
        sleepAtVideoEnd = atVideoEnd && minutes == null
        if (!sleepActive) return
        Haptics.fire(Haptics.Kind.CONFIRM, Haptics.Category.PLAYER)
        sleepJob = scope.launch {
            while (isActive) {
                val player = controller
                if (player == null || current == null) { clearSleep(); return@launch }
                val end = sleepEndsAt
                if (end != null) {
                    val left = end - System.currentTimeMillis()
                    if (left <= 0L) { stopForSleep(player, fade = true); return@launch }
                    // Last stretch: finer ticks, so the fade starts on time.
                    delay(if (left > 12_000L) 1_000L else 250L)
                } else {
                    val duration = player.duration
                    val left = if (duration > 0L && !player.isCurrentMediaItemLive) duration - player.currentPosition else Long.MAX_VALUE
                    if (player.isPlaying && left < 900L) { stopForSleep(player, fade = false); return@launch }
                    delay(400L)
                }
            }
        }
    }

    private fun clearSleep() { sleepEndsAt = null; sleepAtVideoEnd = false }

    /** Eases the volume down over a few seconds (the end of a video just stops), pauses, and puts the volume back. */
    private suspend fun stopForSleep(player: MediaController, fade: Boolean) {
        clearSleep()
        val volume = player.volume
        if (fade && player.isPlaying) {
            repeat(10) { step ->
                player.volume = volume * (1f - (step + 1) / 10f)
                delay(300L)
            }
        }
        player.pause()
        player.volume = volume
        actionMessage = "Sleep timer: playback paused"
    }

    fun togglePlay() {
        val player = controller ?: return
        Haptics.fire(Haptics.Kind.TAP, Haptics.Category.PLAYER)
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    /** Seeks by [deltaMs], clamped to the video; returns how far it actually moved. */
    fun seekBy(deltaMs: Long): Long {
        val player = controller ?: return 0L
        val from = player.currentPosition
        seekTo(from + deltaMs)
        return positionMs - from
    }

    fun seekTo(ms: Long) {
        val player = controller ?: return
        val max = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val to = ms.coerceIn(0L, max)
        // A restored, not-yet-prepared item isn't known to be seekable, so Media3 drops a plain
        // seek (scrubs and chapter taps did nothing until play); seeking to the item itself is allowed.
        if (player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) player.seekTo(to)
        else player.seekTo(player.currentMediaItemIndex, to)
        positionMs = player.currentPosition
    }

    /** The ruler is moving: play at [value] now (remembering waits for [commitSpeed]). */
    fun previewSpeed(value: Float) {
        val player = controller ?: return
        val s = PlaybackSpeed.snap(value)
        if (player.playbackParameters.speed != s) player.setPlaybackSpeed(s)
        speed = s
    }

    /**
     * The ruler has landed on [value]. While remembering, it becomes the remembered speed —
     * unless it is 1× coming from another speed, which ends remembering (Derek: "until the
     * user resets it back to 1×").
     */
    fun commitSpeed(value: Float) {
        previewSpeed(value)
        val s = PlaybackSpeed.snap(value)
        if (!PlaybackSpeed.remember) return
        if (PlaybackSpeed.isNormal(s) && !PlaybackSpeed.isNormal(PlaybackSpeed.saved)) PlaybackSpeed.setRemember(false, 1f)
        else PlaybackSpeed.save(s)
    }

    fun toggleRememberSpeed() = PlaybackSpeed.setRemember(!PlaybackSpeed.remember, speed)

    /** How the picture sits in the fullscreen screen, for one video: its id and the mode (a pinch or the aspect button). */
    private var aspectFor by mutableStateOf<Pair<String, AspectMode>?>(null)

    /** The current video's mode: its own choice, else [FullscreenZoom.fill] (Zoom) or Original. */
    val aspectMode: AspectMode
        get() = aspectFor?.takeIf { it.first == current?.id }?.second ?: if (FullscreenZoom.fill) AspectMode.Zoom else AspectMode.Original

    fun setAspectMode(mode: AspectMode) {
        aspectFor = current?.id?.let { it to mode }
    }

    /** The aspect button: Original, Fit, Zoom, Fill, and round again. */
    fun cycleAspect(): AspectMode {
        val next = AspectMode.entries[(aspectMode.ordinal + 1) % AspectMode.entries.size]
        setAspectMode(next)
        return next
    }

    /** Whether the picture is zoomed to cover the screen (the pinch's two states). */
    val zoomedToFill: Boolean get() = aspectMode == AspectMode.Zoom

    /** A pinch out ([fill]) or in: for this video only; the next one starts from the setting again. */
    fun setZoomedToFill(fill: Boolean) = setAspectMode(if (fill) AspectMode.Zoom else AspectMode.Original)

    /** The setting changed: it wins over a pinch made before, the playing video's too. */
    fun setZoomFillSetting(on: Boolean) {
        FullscreenZoom.set(on)
        aspectFor = null
    }

    /** A finger is held on the video's right side (GitHub #11/#26/#32/#36): playing at [PlaybackSpeed.HOLD]. */
    var holdingFast by mutableStateOf(false)
        private set
    private var heldFrom: HeldSpeed? = null
    private class HeldSpeed(val videoId: String?, val speed: Float, val wasPlaying: Boolean)

    /** Starts the hold: [PlaybackSpeed.HOLD], playing (a paused video plays while held). Never saved or remembered. */
    fun startFastHold(): Boolean {
        val player = controller ?: return false
        if (holdingFast || player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) return false
        heldFrom = HeldSpeed(current?.id, player.playbackParameters.speed, player.playWhenReady)
        player.setPlaybackSpeed(PlaybackSpeed.HOLD)
        if (!player.playWhenReady) player.play()
        holdingFast = true
        return true
    }

    /** Let go: the speed it had (and paused again if it was). */
    fun endFastHold() {
        val from = heldFrom ?: return
        heldFrom = null
        holdingFast = false
        val player = controller ?: return
        // The next video started mid-hold: SpeedKeeper already gave it its own speed.
        if (from.videoId != current?.id) return
        player.setPlaybackSpeed(from.speed)
        if (!from.wasPlaying) player.pause()
    }

    /** Audio only for the whole app: the video track goes off (or back on) right away. */
    fun setAudioOnly(on: Boolean) {
        Haptics.fire(Haptics.Kind.TAP, Haptics.Category.PLAYER)
        AudioOnly.set(on)
        if (on) videoStale = true
        applyVideoTrack()
    }

    /**
     * App left the screen: stop fetching video and keep only audio (saves data and battery);
     * back on screen, video resumes. Done through the player's track selection, so the
     * video stream simply stops loading.
     */
    fun setBackground(background: Boolean) {
        wantBackground = background
        applyVideoTrack()
    }

    /**
     * What the screen wants, remembered even before the player connection exists. The
     * service keeps its track settings across screens, so a rebuilt screen (dark-mode switch,
     * process trim) that came back while disconnected left video off for good; the state is
     * now applied on every connect too.
     */
    private var wantBackground = false

    /**
     * The Shorts tab is open: the paused video gives its decoder back (Shorts keeps four of
     * its own; with this one too the fourth failed to start on the emulator, 2026-10-28).
     */
    fun setVideoAside(aside: Boolean) {
        wantAside = aside
        applyVideoTrack()
    }

    private var wantAside = false

    /** Video is off in the background, while Shorts is open and whenever audio only is on. */
    private fun applyVideoTrack() {
        val off = wantBackground || wantAside || AudioOnly.enabled
        val player = controller ?: return
        if (player.trackSelectionParameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_VIDEO) == off) return
        Log.i(TAG, if (off) "video off (${if (AudioOnly.enabled) "audio only" else if (wantAside) "Shorts" else "background"})" else "video on")
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, off)
            .build()
    }

    fun close() {
        pendingQueue = emptyList()
        pendingStart = null
        TvSessions.end()
        loadJob?.cancel()
        controller?.run { stop(); clearMediaItems() }
        queue = emptyList()
        expanded = false
        fullscreen = false
        sheet = null
        current = null
        details = null
        captions.clear()
        error = null
        botCheck = false
        loading = false
    }

    /**
     * Called once the MediaController connects. Starts anything picked while connecting,
     * and if the service was already playing (app reopened mid-video), rebuilds the
     * mini-player from the session's current item.
     */
    internal fun onConnected() {
        syncFromPlayer()
        applyVideoTrack()
        controller?.videoSize?.let(::takeVideoSize)
        pendingStart?.let { pendingStart = null; startPlayback(it); return }
        val player = controller ?: return
        if (player.mediaItemCount == 0 && current == null) { restoreSession(player); return }
        rebuildQueue()
        val playing = player.currentMediaItem ?: return
        if (current != null || playing.mediaId.isBlank()) return
        val meta = playing.mediaMetadata
        val item = VideoItem(
            id = playing.mediaId,
            title = meta.title?.toString().orEmpty(),
            channel = meta.artist?.toString().orEmpty(),
            channelUrl = null,
            thumbnail = meta.artworkUri?.toString(),
            avatar = null,
            durationSec = player.duration.takeIf { it > 0 }?.div(1000) ?: 0L,
            views = -1,
            uploaded = null,
        )
        current = item
        // The rest of what show() loads: a window rebuilt by a fold reopens this video's page,
        // which had no comments or like state before.
        comments.clearFor(item.id)
        loadAccountState(item.id)
        loadJob = scope.launch {
            runCatching { YouTube.details(item.id) }.onSuccess { details = it; current = it.item; captions.useTracks(it.captions) }
            comments.load(item.id)
        }
    }

    /**
     * Fresh service after a crash, force stop or swipe from Recents: put back what was open
     * ([SavedSession]) as the mini-player, paused where it was left. Not prepared, so nothing
     * downloads until play (togglePlay / playFromQueue prepare an idle player).
     */
    private fun restoreSession(player: MediaController) {
        val saved = SavedSession.load().takeIf { it.isNotEmpty() } ?: return
        val items = saved.map {
            VideoItem(
                id = it.id, title = it.title, channel = it.channel, channelUrl = null, thumbnail = it.thumbnail,
                avatar = null, durationSec = it.durationSec, views = -1, uploaded = null,
            ).also { item -> known[item.id] = item }
        }
        Log.i(TAG, "restoring ${items.first().id} + ${items.size - 1} queued")
        player.setMediaItems(items.map(::mediaItemFor), 0, ResumeStore.startPosition(items.first().id))
        show(items.first(), startPlayback = false)
    }

    internal fun syncFromPlayer() {
        val player = controller ?: return
        isPlaying = player.isPlaying
        live = player.isCurrentMediaItemLive || current?.live == true
        liveOffsetMs = if (live) player.currentLiveOffset.takeIf { it != androidx.media3.common.C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L else 0L
        liveBehind = live && liveOffsetMs > 10_000L
        // While the service refetches refused links the player sits idle; show the spinner.
        isBuffering = player.playbackState == Player.STATE_BUFFERING || StreamRecovery.recovering == current?.id
        positionMs = player.currentPosition.coerceAtLeast(0L)
        bufferedMs = player.bufferedPosition.coerceAtLeast(0L)
        durationMs = player.duration.takeIf { it > 0 } ?: ((current?.durationSec ?: 0L) * 1000L)
        speed = player.playbackParameters.speed
    }

    internal val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromPlayer()
            if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_ENDED) autoplayRelated()
            if (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) rebuildQueue()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val previous = lastItemId
            lastItemId = mediaItem?.mediaId
            // Up next was cancelled for the video that just ended: the next one waits, paused.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && stopAfter != null && stopAfter == previous) {
                stopAfter = null
                controller?.pause()
            }
            if (mediaItem != null) onPlayerMovedTo(mediaItem)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) = takeVideoSize(videoSize)

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            controller?.videoSize?.height?.takeIf { it > 0 }?.let(::describeFormat)
        }

        override fun onRenderedFirstFrame() {
            Log.i("SkipiiTime", "first frame +${android.os.SystemClock.elapsedRealtime() - openedAt}ms")
            firstFrameRendered = true
            videoStale = false
            current?.id?.let { autoTries.remove(it) }
        }

        override fun onPlayerError(e: PlaybackException) {
            val status = (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
            Log.w(TAG, "playback error ${e.errorCodeName}${status?.let { " (HTTP $it)" } ?: ""} for ${current?.id}", e)
            // A refused or expired stream URL: the service is fetching fresh links (StreamRecoverer).
            if (e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && StreamRecovery.recovering == current?.id) return
            // Refused after the service's own second try: two more quiet tries before the error shows.
            if (e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && scheduleAutoRetry()) return
            botCheck = false
            error = when (e.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> str(R.string.player_error_connection)
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> str(R.string.player_error_refused)
                else -> str(R.string.player_error_unplayable)
            }
        }
    }

    private fun takeVideoSize(videoSize: VideoSize) {
        if (videoSize.width <= 0 || videoSize.height <= 0) return
        videoAspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
        aspectFromFrames = true
        // Auto switches resolution mid-play; the label follows the real frames.
        describeFormat(videoSize.height)
    }

    /** Fills the quality label and the "Playing …" line from the frames actually decoded. */
    private fun describeFormat(height: Int) {
        if (decodedHeight != height) Log.i("SkipiiTime", "now ${height}p at +${android.os.SystemClock.elapsedRealtime() - openedAt}ms")
        decodedHeight = height
        val formats = controller?.currentTracks?.groups.orEmpty()
            .filter { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }
            .flatMap { g -> (0 until g.length).map { g.getTrackFormat(it) } }
        val format = formats.firstOrNull { it.height == height }
        if (format == null) { playingFormat = "${height}p"; return }
        run {
            val codec = when {
                format.codecs?.startsWith("avc") == true -> "H.264"
                format.codecs?.startsWith("vp9") == true || format.codecs?.startsWith("vp09") == true -> "VP9"
                format.codecs?.startsWith("av01") == true -> "AV1"
                else -> format.codecs ?: format.sampleMimeType ?: "?"
            }
            val auto = if (formats.size > 1) str(R.string.player_quality_auto) else null
            playingFormat = listOfNotNull(auto, "${format.width}×${format.height}", codec, format.id?.substringAfterLast(":")?.let { "itag $it" }).joinToString(" · ")
        }
    }
}

@Composable
fun rememberPlayerState(): PlayerState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember { PlayerState(scope) }
    DisposableEffect(context) {
        // Bound through the APPLICATION, never the window: Media3 unbinds a released controller later
        // (a posted message, up to 30 s while a command is pending), after Android has already dropped
        // a destroyed window's bindings ("leaked ServiceConnection"), and that late unbind crashed with
        // "Service not registered" — Back out of the app, open it again, crash.
        val app = context.applicationContext
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            runCatching { future.get() }.getOrNull()?.let { controller ->
                state.controller = controller
                controller.addListener(state.listener)
                state.onConnected()
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            state.controller?.removeListener(state.listener)
            MediaController.releaseFuture(future)
            state.controller = null
        }
    }
    // Position isn't evented; poll it only while something is actually playing.
    LaunchedEffect(state.isPlaying) {
        while (isActive && state.isPlaying) {
            state.syncFromPlayer()
            delay(250)
        }
    }
    return state
}

enum class PlayerSheet { Quality, Speed, Comments, Queue, Captions, Transcript, Audio }

/** Comments and the transcript open as a panel inside the player (PlayerScreen), not a sheet. */
val PlayerSheet?.isPanel: Boolean get() = this == PlayerSheet.Comments || this == PlayerSheet.Transcript

private const val TAG = "Skipii"


/**
 * Fullscreen's picture modes, one per press of the aspect button: [Original] the video's own shape with bars where it doesn't fit;
 * [Fit] a gentle enlarge that trims at most a few percent of the edges to shrink the bars; [Zoom] covers the whole screen
 * (the overflow is cropped); [Fill] stretches the picture to the screen's shape (nothing cropped, but distorted).
 */
enum class AspectMode(val label: String) { Original("Original"), Fit("Fit"), Zoom("Zoom"), Fill("Fill") }
