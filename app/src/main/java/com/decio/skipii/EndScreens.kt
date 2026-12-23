package com.decio.skipii

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.roundToInt

/** One thing the creator put on the video's end screen (YouTube's end-screen elements), placed as fractions (0..1) of the picture. */
data class EndElement(
    /** "VIDEO", "PLAYLIST" or "CHANNEL". */
    val kind: String,
    val videoId: String?,
    val channelId: String?,
    val title: String,
    val thumbnail: String?,
    val startMs: Long,
    val endMs: Long,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/** A creator's info card that links to a video (YouTube's "i" cards): shown from [startMs]. */
data class InfoCard(val videoId: String, val title: String, val channel: String, val thumbnail: String?, val startMs: Long)

class EndData(val elements: List<EndElement>, val cards: List<InfoCard>) {
    val isEmpty get() = elements.isEmpty() && cards.isEmpty()
}

/**
 * The creator's own recommendations on a video: end-screen elements (the video / playlist / channel tiles over the last
 * seconds) and info cards. Read from the web player response's `endscreen` and `cards` (the extractor library doesn't
 * expose them). Shown over the video with a button to hide them (they sometimes cover the picture); the choice stays.
 */
object EndScreens {
    private var prefs: android.content.SharedPreferences? = null

    var hidden by mutableStateOf(false)
        private set

    fun init(context: Context) {
        val p = context.getSharedPreferences("end_screens", Context.MODE_PRIVATE)
        prefs = p
        hidden = p.getBoolean("hidden", false)
    }

    fun choose(hide: Boolean) {
        hidden = hide
        prefs?.edit()?.putBoolean("hidden", hide)?.apply()
    }

    suspend fun load(videoId: String): EndData = withContext(Dispatchers.IO) {
        val response = runCatching { InnerTube.post("player", JSONObject().put("videoId", videoId), anonymous = true) }.getOrNull()
            ?.takeIf { it.has("endscreen") || it.has("cards") }
            ?: runCatching { if (Account.signedIn) InnerTube.post("player", JSONObject().put("videoId", videoId)) else null }.getOrNull()
        if (response == null) EndData(emptyList(), emptyList()) else parse(response)
    }

    internal fun parse(root: JSONObject): EndData {
        val elements = ArrayList<EndElement>()
        runCatching {
            val list = root.optJSONObject("endscreen")?.optJSONObject("endscreenRenderer")?.optJSONArray("elements")
            for (i in 0 until (list?.length() ?: 0)) {
                val e = list!!.optJSONObject(i)?.optJSONObject("endscreenElementRenderer") ?: continue
                val kind = e.optString("style")
                if (kind != "VIDEO" && kind != "PLAYLIST" && kind != "CHANNEL") continue
                val endpoint = e.optJSONObject("endpoint")
                val videoId = endpoint?.optJSONObject("watchEndpoint")?.optString("videoId")?.ifBlank { null }
                val channelId = endpoint?.optJSONObject("browseEndpoint")?.optString("browseId")?.ifBlank { null }
                if (videoId == null && channelId == null) continue
                val thumbs = e.optJSONObject("image")?.optJSONArray("thumbnails")
                val thumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")?.ifBlank { null }
                val title = e.optJSONObject("title")?.let { it.optString("simpleText").ifBlank { it.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty() } }.orEmpty()
                val w = e.optDouble("width", 0.0).toFloat()
                val h = e.optDouble("height", 0.0).toFloat()
                if (w <= 0f || h <= 0f) continue
                elements += EndElement(
                    kind, videoId, channelId, title, thumb,
                    e.optString("startMs").toLongOrNull() ?: 0L, e.optString("endMs").toLongOrNull() ?: Long.MAX_VALUE,
                    e.optDouble("left", 0.0).toFloat(), e.optDouble("top", 0.0).toFloat(), w, h,
                )
            }
        }
        val cards = ArrayList<InfoCard>()
        runCatching {
            val list = root.optJSONObject("cards")?.optJSONObject("cardCollectionRenderer")?.optJSONArray("cards")
            for (i in 0 until (list?.length() ?: 0)) {
                val card = list!!.optJSONObject(i)?.optJSONObject("cardRenderer") ?: continue
                val info = card.optJSONObject("content")?.optJSONObject("videoInfoCardContentRenderer") ?: continue
                val id = info.optJSONObject("action")?.optJSONObject("watchEndpoint")?.optString("videoId")?.ifBlank { null } ?: continue
                val thumbs = info.optJSONObject("videoThumbnail")?.optJSONArray("thumbnails")
                val text = { key: String -> info.optJSONObject(key)?.optString("simpleText").orEmpty() }
                cards += InfoCard(
                    id, text("videoTitle"), text("channelName"),
                    thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")?.ifBlank { null },
                    card.optJSONArray("cueRanges")?.optJSONObject(0)?.optString("startCardActiveMs")?.toLongOrNull() ?: 0L,
                )
            }
        }
        return EndData(elements, cards)
    }
}

/**
 * The creator's end-screen tiles and info cards over the picture, with an eye button (top left) that hides them.
 * The tiles show only in their own time range; with them hidden, only a small "show" eye appears while there would be some.
 */
@Composable
fun EndScreenOverlay(state: PlayerState, modifier: Modifier = Modifier) {
    val id = state.current?.id ?: return
    var data by remember(id) { mutableStateOf<EndData?>(null) }
    LaunchedEffect(id) {
        data = null
        data = runCatching { EndScreens.load(id) }.getOrNull()
    }
    val openChannel = LocalChannelOpener.current
    val d = data ?: return
    if (d.isEmpty || state.live) return
    val position = state.positionMs
    val active = d.elements.filter { position in it.startMs..it.endMs }
    val cardsOn = d.cards.isNotEmpty() && d.cards.any { position >= it.startMs }
    var cardsOpen by remember(id) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val anything = active.isNotEmpty() || cardsOn
    Box(modifier.fillMaxSize()) {
        if (!EndScreens.hidden) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                active.forEach { e ->
                    val tileW = with(LocalDensity.current) { (e.width * w).toDp() }
                    val tileH = with(LocalDensity.current) { (e.height * h).toDp() }
                    Box(
                        Modifier
                            .offset { IntOffset((e.left * w).roundToInt(), (e.top * h).roundToInt()) }
                            .width(tileW).height(tileH)
                            .clip(if (e.kind == "CHANNEL") CircleShape else RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)), if (e.kind == "CHANNEL") CircleShape else RoundedCornerShape(8.dp))
                            .pressable {
                                Haptics.fire(Haptics.Kind.TICK, Haptics.Category.PLAYER)
                                val video = e.videoId
                                if (video != null) {
                                    state.open(VideoItem(video, e.title, "", null, e.thumbnail, null, 0L, 0L, null), expand = false)
                                } else e.channelId?.let { openChannel("https://www.youtube.com/channel/$it") }
                            },
                    ) {
                        if (e.kind != "CHANNEL" || e.thumbnail != null) Thumbnail(e.thumbnail, Modifier.fillMaxSize(), radius = 0)
                        if (e.title.isNotBlank() && e.kind != "CHANNEL") {
                            Text(
                                e.title, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
            if (cardsOn) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                        .pressable { cardsOpen = !cardsOpen },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Info, "Creator's cards", tint = Color.White, modifier = Modifier.size(18.dp)) }
                if (cardsOpen) {
                    Column(
                        Modifier.align(Alignment.TopEnd).padding(top = 46.dp, end = 8.dp).width(220.dp)
                            .clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.82f)).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        d.cards.filter { position >= it.startMs }.forEach { card ->
                            Row(
                                Modifier.fillMaxWidth().pressable {
                                    cardsOpen = false
                                    state.open(VideoItem(card.videoId, card.title, card.channel, null, card.thumbnail, null, 0L, 0L, null), expand = false)
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Thumbnail(card.thumbnail, Modifier.width(72.dp).aspectRatio(16f / 9f), radius = 8)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(card.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (card.channel.isNotBlank()) Text(card.channel, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
        // The hide / show button: only while there is something to hide.
        if (anything) {
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                    .pressable { Haptics.fire(Haptics.Kind.TICK, Haptics.Category.PLAYER); EndScreens.choose(!EndScreens.hidden) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (EndScreens.hidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                    if (EndScreens.hidden) "Show the creator's suggestions" else "Hide the creator's suggestions",
                    tint = Color.White, modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
