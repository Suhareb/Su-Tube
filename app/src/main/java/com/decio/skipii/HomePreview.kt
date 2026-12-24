package com.decio.skipii

import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.ByteArrayInputStream
import android.net.Uri
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamType
import kotlin.math.abs

/**
 * Autoplay in the Home feed: the video in focus (the card nearest the middle of the screen once scrolling settles)
 * plays muted, a short while, right in its card. One small player of its own, separate from the real player: no audio
 * focus, no notification, and it never runs while the real player is playing or open, the app is in the background,
 * or Home isn't on screen. A Settings switch turns it off.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object HomePreview {
    private var prefs: android.content.SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var appContext: Context? = null
    private var texture: TextureView? = null
    private var job: Job? = null
    private var target: String? = null
    /** Set by a seek: the 25 s taste starts over, so someone scrubbing isn't cut off. */
    private var extend = false

    var enabled by mutableStateOf(true)
        private set
    /** The video whose preview is on screen (or about to be). */
    var showing by mutableStateOf<String?>(null)
        private set
    /** Its first frame has been drawn: the card shows the picture instead of the thumbnail. */
    var ready by mutableStateOf(false)
        private set
    /** Previews start muted, as YouTube's do; the speaker on the preview turns the sound on (and stays on for the next ones). */
    var muted by mutableStateOf(true)
        private set
    /** How far through the preview's video it is (0..1), for the thin bar along the bottom. */
    var progress by mutableStateOf(0f)
        private set
    /** The real player is playing or open: no previews. */
    var blocked by mutableStateOf(false)

    fun init(context: Context) {
        appContext = context.applicationContext
        val p = context.getSharedPreferences("home_preview", Context.MODE_PRIVATE)
        prefs = p
        enabled = p.getBoolean("enabled", true)
    }

    fun choose(on: Boolean) {
        enabled = on
        prefs?.edit()?.putBoolean("enabled", on)?.apply()
        if (!on) focus(null)
    }

    fun toggleMute() {
        muted = !muted
        applySound()
    }

    /** Seeks the preview to [fraction] (0..1) of its video. */
    fun seekFraction(fraction: Float) {
        val p = player ?: return
        val d = p.duration
        if (d <= 0L) return
        val f = fraction.coerceIn(0f, 1f)
        p.seekTo((d * f).toLong())
        progress = f
        extend = true
    }

    /** The video and position handed to the real player when its card is opened (see [handOff] and [takeHandOff]). */
    private var handId: String? = null
    private var handMs = 0L
    private var handAt = 0L

    /**
     * Called as a card is tapped: if its preview is playing, remembers where it is so the player continues from there,
     * and keeps the sound setting (a preview with sound on keeps its sound: the player starts unmuted anyway).
     */
    fun handOff(id: String) {
        val p = player
        if (showing == id && ready && p != null) {
            handId = id
            handMs = p.currentPosition.coerceAtLeast(0L)
            handAt = android.os.SystemClock.elapsedRealtime()
        } else handId = null
    }

    /** Where the preview of [id] had got to when it was tapped (once, and only for a few seconds); null if none. */
    fun takeHandOff(id: String): Long? {
        val ok = handId == id && android.os.SystemClock.elapsedRealtime() - handAt < 20_000L
        handId = null
        return if (ok) handMs else null
    }

    private fun applySound() {
        val p = player ?: return
        // Sound on takes audio focus like any playback; muted never does.
        p.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            !muted,
        )
        p.volume = if (muted) 0f else 1f
    }

    /** The feed says which video is in focus now (null: none, or scrolling). Starts it after a settled moment. */
    fun focus(id: String?) {
        if (id == target) return
        target = id
        job?.cancel()
        stopPlayback()
        if (id == null || !enabled || blocked) return
        job = scope.launch {
            delay(900L)
            if (target != id || !enabled || blocked) return@launch
            val source = withContext(Dispatchers.IO) {
                runCatching { build(StreamCache.getOrLoad(id)) }
                    .onFailure { Log.w("Skipii", "home preview $id: ${it.message}") }
                    .getOrNull()
            }
            if (source == null) { Log.i("Skipii", "home preview $id: nothing to play"); return@launch }
            if (target != id || !enabled || blocked) return@launch
            play(id, source)
            // A taste, not the whole video.
            var waited = 0L
            while (target == id && waited < 25_000L) {
                if (extend) { extend = false; waited = 0L }
                val p = player
                val d = p?.duration ?: 0L
                if (p != null && d > 0L) progress = (p.currentPosition.toFloat() / d).coerceIn(0f, 1f)
                delay(250L)
                waited += 250L
            }
            if (target == id) stopPlayback()
        }
    }

    /**
     * What the preview plays: the smallest picture near 360p, with the smallest audio (it is muted, but a tap on the speaker
     * should have something to turn on). Built the way the real player builds its sources, in ranged chunks; a whole
     * stream asked for in one go is throttled to a crawl.
     */
    private fun build(info: StreamInfo): MediaSource? {
        val context = appContext ?: return null
        if (info.streamType != StreamType.VIDEO_STREAM) return null
        val factory = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(Net.client).setUserAgent(Net.USER_AGENT))
        val duration = info.duration
        fun chunked(stream: Stream): MediaSource? {
            val itag = stream.itagItem ?: return null
            if (duration <= 0L) return null
            return runCatching {
                val xml = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(stream.content, itag, duration)
                val manifest = DashManifestParser().parse(Uri.parse(stream.content), ByteArrayInputStream(xml.toByteArray()))
                DashMediaSource.Factory(factory).createMediaSource(manifest, MediaItem.fromUri(stream.content))
            }.getOrNull()
        }
        fun plain(stream: Stream): MediaSource =
            ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(Uri.parse(stream.content)))
        fun usable(s: Stream) = s.isUrl && s.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP

        val video = info.videoOnlyStreams.filter { usable(it) && it.height in 140..480 }.minByOrNull { abs(it.height - 360) }
        // The video's own audio: never a dub or description track (the smallest one was sometimes a dub, in Arabic).
        val own = info.audioStreams.filter { usable(it) && (it.audioTrackType == null || it.audioTrackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL) }
        val audio = own.minByOrNull { it.averageBitrate.takeIf { b -> b > 0 } ?: Int.MAX_VALUE }
        if (video != null) {
            val v = chunked(video)
            val a = audio?.let { chunked(it) }
            if (v != null) return if (a != null) MergingMediaSource(true, true, v, a) else v
        }
        // No separate pictures to use: a combined stream, if YouTube offers one.
        val muxed = info.videoStreams.filter { usable(it) && it.height in 140..480 }.minByOrNull { abs(it.height - 360) } ?: return null
        return chunked(muxed) ?: plain(muxed)
    }

    private fun play(id: String, source: MediaSource) {
        val context = appContext ?: return
        val p = player ?: ExoPlayer.Builder(context).build().also {
            it.repeatMode = Player.REPEAT_MODE_ONE
            it.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { ready = true }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Log.w("Skipii", "home preview failed: ${error.errorCodeName}")
                    stopPlayback()
                }
            })
            player = it
        }
        applySound()
        texture?.let { p.setVideoTextureView(it) }
        showing = id
        ready = false
        progress = 0f
        p.setMediaSource(source)
        p.prepare()
        p.playWhenReady = true
    }

    private fun stopPlayback() {
        showing = null
        ready = false
        progress = 0f
        player?.let { it.stop(); it.clearMediaItems() }
    }

    internal fun attach(view: TextureView) {
        texture = view
        player?.setVideoTextureView(view)
    }

    internal fun detach(view: TextureView) {
        if (texture === view) {
            texture = null
            player?.clearVideoTextureView(view)
        }
    }

    /** Frees the decoder (the feed left the screen). */
    fun release() {
        target = null
        job?.cancel()
        stopPlayback()
        player?.release()
        player = null
    }
}

/** The playing preview, drawn over a card's thumbnail once it has a picture, with YouTube's speaker button and a thin progress bar. */
@Composable
fun HomePreviewLayer(id: String, modifier: Modifier = Modifier) {
    val mine by androidx.compose.runtime.remember(id) { androidx.compose.runtime.derivedStateOf { HomePreview.showing == id } }
    if (!mine) return
    val alpha by animateFloatAsState(if (HomePreview.ready) 1f else 0f, tween(Motion.StandardMs), label = "previewFade")
    Box(modifier.fillMaxSize()) {
        AndroidView(
            factory = { context -> TextureView(context).also { HomePreview.attach(it) } },
            onRelease = { HomePreview.detach(it) },
            modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
        )
        if (HomePreview.ready) {
            // Scrub zone: a taller strip than the bar it draws; tap or drag to seek. The card's own tap is left alone elsewhere.
            var dragging by androidx.compose.runtime.remember { mutableStateOf(false) }
            var widthPx by androidx.compose.runtime.remember { mutableStateOf(1f) }
            val thickness by animateFloatAsState(if (dragging) 8f else 3f, tween(Motion.StandardMs), label = "previewBar")
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(28.dp)
                    .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(Unit) { detectTapGestures { HomePreview.seekFraction(it.x / widthPx) } }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = true; HomePreview.seekFraction(it.x / widthPx) },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                        ) { change, _ -> change.consume(); HomePreview.seekFraction(change.position.x / widthPx) }
                    },
            ) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(thickness.dp).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth(HomePreview.progress).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
            }
            // The speaker, top right (the duration sits bottom right): tap for sound; again to mute.
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(34.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .pressable { Haptics.fire(Haptics.Kind.TICK, Haptics.Category.UI); HomePreview.toggleMute() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (HomePreview.muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    if (HomePreview.muted) "Turn sound on" else "Mute", tint = Color.White, modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Tells [HomePreview] which video is in focus while [list] is on screen: the card nearest the middle that is mostly in
 * view, once scrolling has stopped. Everything stops when the feed leaves the screen, the app is paused or the real
 * player takes over.
 */
@Composable
fun HomeAutoplay(list: androidx.compose.foundation.lazy.LazyListState) {
    val candidate by androidx.compose.runtime.remember(list) {
        androidx.compose.runtime.derivedStateOf {
            val info = list.layoutInfo
            val start = info.viewportStartOffset
            val end = info.viewportEndOffset
            val mid = (start + end) / 2f
            var best: String? = null
            var bestDistance = Float.MAX_VALUE
            for (item in info.visibleItemsInfo) {
                val key = item.key as? String ?: continue
                // A single column keys its cards by video id; a grid keys each row "row-" + its first video's id.
                val id = when {
                    key.startsWith("row-") && key.length == 15 -> key.removePrefix("row-")
                    key.length == 11 -> key
                    else -> continue
                }
                val shown = (minOf(end, item.offset + item.size) - maxOf(start, item.offset)).toFloat() / item.size.coerceAtLeast(1)
                if (shown < 0.6f) continue
                val distance = abs(item.offset + item.size / 2f - mid)
                if (distance < bestDistance) { best = id; bestDistance = distance }
            }
            best
        }
    }
    var resumed by androidx.compose.runtime.remember { mutableStateOf(true) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) resumed = false
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumed = true
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val scrolling = list.isScrollInProgress
    val blocked = HomePreview.blocked
    val enabled = HomePreview.enabled
    androidx.compose.runtime.LaunchedEffect(candidate, scrolling, resumed, blocked, enabled) {
        HomePreview.focus(if (scrolling || !resumed || blocked || !enabled) null else candidate)
    }
    DisposableEffect(Unit) { onDispose { HomePreview.release() } }
}
