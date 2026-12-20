package com.decio.skipii

import android.content.Context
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
object HomePreview {
    private var prefs: android.content.SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var appContext: Context? = null
    private var texture: TextureView? = null
    private var job: Job? = null
    private var target: String? = null

    var enabled by mutableStateOf(true)
        private set
    /** The video whose preview is on screen (or about to be). */
    var showing by mutableStateOf<String?>(null)
        private set
    /** Its first frame has been drawn: the card shows the picture instead of the thumbnail. */
    var ready by mutableStateOf(false)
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
            val url = withContext(Dispatchers.IO) {
                runCatching {
                    val info = StreamCache.getOrLoad(id)
                    if (info.streamType != StreamType.VIDEO_STREAM) return@runCatching null
                    // A small picture is plenty for a card: the muxed stream nearest 360p.
                    info.videoStreams
                        .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.height in 140..480 }
                        .minByOrNull { abs(it.height - 360) }
                        ?.content
                }.getOrNull()
            } ?: return@launch
            if (target != id || !enabled || blocked) return@launch
            play(id, url)
            // A taste, not the whole video.
            delay(25_000L)
            if (target == id) stopPlayback()
        }
    }

    private fun play(id: String, url: String) {
        val context = appContext ?: return
        val p = player ?: ExoPlayer.Builder(context).build().also {
            it.volume = 0f
            it.repeatMode = Player.REPEAT_MODE_ONE
            it.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { ready = true }
            })
            player = it
        }
        texture?.let { p.setVideoTextureView(it) }
        showing = id
        ready = false
        val factory = OkHttpDataSource.Factory(Net.client).setUserAgent(Net.USER_AGENT)
        p.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(Uri.parse(url))))
        p.prepare()
        p.playWhenReady = true
    }

    private fun stopPlayback() {
        showing = null
        ready = false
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

/** The playing preview, drawn over a card's thumbnail once it has a picture. Nothing is composed unless it is this video's turn. */
@Composable
fun HomePreviewLayer(id: String, modifier: Modifier = Modifier) {
    val mine by androidx.compose.runtime.remember(id) { androidx.compose.runtime.derivedStateOf { HomePreview.showing == id } }
    if (!mine) return
    val alpha by animateFloatAsState(if (HomePreview.ready) 1f else 0f, tween(Motion.StandardMs), label = "previewFade")
    AndroidView(
        factory = { context -> TextureView(context).also { HomePreview.attach(it) } },
        onRelease = { HomePreview.detach(it) },
        modifier = modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
    )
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
