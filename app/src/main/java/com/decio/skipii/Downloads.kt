package com.decio.skipii

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** A video saved on the phone: its picture, and its video (and separate audio) files. */
data class DownloadItem(
    val id: String,
    val title: String,
    val channel: String,
    val thumb: String?,
    val durationSec: Long,
    val video: String,
    val audio: String?,
    val bytes: Long,
    val height: Int?,
) {
    fun toVideo() = VideoItem(
        id = id, title = title, channel = channel, channelUrl = null,
        thumbnail = thumb?.let { "file://$it" }, avatar = null, durationSec = durationSec, views = 0, uploaded = null,
    )
}

/**
 * Offline viewing: a video is saved to the phone (its streams as the player would pick them, at the chosen quality)
 * and then plays from the files, with no connection (see [PlaybackService]). One download runs at a time; the rest wait.
 * Everything lives in the app's own storage and goes when the app is removed.
 */
object Downloads {
    private const val CHUNK = 4L * 1024 * 1024
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turn = Semaphore(1)
    private val jobs = HashMap<String, Job>()

    /** Saved videos, newest first. */
    val items = mutableStateListOf<DownloadItem>()
    /** Videos being saved: 0..1, or a negative number while they wait their turn. */
    val progress = mutableStateMapOf<String, Float>()
    /** What's being saved (for showing it). */
    val active = mutableStateMapOf<String, VideoItem>()
    /** How the Downloads playlist is ordered. */
    enum class Order(val label: String) { Newest("Newest added"), Oldest("Oldest added"), Largest("Largest"), Smallest("Smallest") }
    var order by androidx.compose.runtime.mutableStateOf(Order.Newest)

    /** The saved videos as a playlist's rows, in the chosen order. */
    fun sortedVideos(): List<VideoItem> {
        val list = items.toList() // newest first
        val sorted = when (order) {
            Order.Newest -> list
            Order.Oldest -> list.reversed()
            Order.Largest -> list.sortedByDescending { it.bytes }
            Order.Smallest -> list.sortedBy { it.bytes }
        }
        return sorted.map { it.toVideo() }
    }

    fun totalBytes() = items.sumOf { it.bytes }

    /** Free and total space on the phone's storage. */
    fun storage(): Pair<Long, Long> = runCatching {
        val s = android.os.StatFs(app.filesDir.path)
        s.availableBytes to s.totalBytes
    }.getOrDefault(0L to 0L)

    /** A quality on offer for [video]: its height and about how big the saved file would be. */
    data class Option(val height: Int, val bytes: Long)

    /** The qualities [video] can be saved at (best first) with their sizes. Blocks: run it off the main thread. */
    fun options(video: VideoItem): List<Option> {
        val info = StreamCache.getOrLoad(video.id)
        val audio = AudioTracks.pickStream(info)
        fun size(s: org.schabi.newpipe.extractor.stream.Stream?, seconds: Long, bitrate: Int): Long =
            s?.itagItem?.contentLength?.takeIf { it > 0 } ?: (bitrate.toLong() * seconds / 8)
        val audioBytes = size(audio, info.duration, audio?.averageBitrate?.takeIf { it > 0 } ?: 128_000)
        val separate = info.videoOnlyStreams
            .filter { it.isUrl && it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP && it.height > 0 }
            .groupBy { it.height }
            .map { (h, list) ->
                val best = list.minByOrNull { if (it.format == org.schabi.newpipe.extractor.MediaFormat.MPEG_4) 0 else 1 }!!
                Option(h, size(best, info.duration, best.bitrate.takeIf { it > 0 } ?: 1_500_000) + if (audio != null) audioBytes else 0L)
            }
        if (audio != null && separate.isNotEmpty()) return separate.sortedByDescending { it.height }
        return info.videoStreams
            .filter { it.isUrl && it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP }
            .map { Option(it.height, size(it, info.duration, it.bitrate.takeIf { b -> b > 0 } ?: 800_000)) }
            .sortedByDescending { it.height }
    }

    /** The last failure's reason, shown once. */
    var lastError: String? = null

    private val dir get() = File(app.filesDir, "downloads").apply { mkdirs() }
    private val index get() = File(app.filesDir, "downloads.json")

    fun init(context: Context) {
        app = context.applicationContext
        runCatching {
            val array = JSONArray(index.takeIf { it.exists() }?.readText() ?: "[]")
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val item = DownloadItem(
                    o.getString("id"), o.getString("title"), o.optString("channel"), o.optString("thumb").ifBlank { null },
                    o.optLong("dur"), o.getString("video"), o.optString("audio").ifBlank { null }, o.optLong("bytes"),
                    o.optInt("height").takeIf { it > 0 },
                )
                if (File(item.video).exists() && (item.audio == null || File(item.audio).exists())) items += item
            }
        }
        // Half-finished files from a run that was cut off.
        dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
    }

    fun item(id: String): DownloadItem? = if (::app.isInitialized) items.firstOrNull { it.id == id } else null
    fun has(id: String) = item(id) != null

    private fun save() {
        val array = JSONArray()
        items.forEach {
            array.put(
                JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel).put("thumb", it.thumb.orEmpty())
                    .put("dur", it.durationSec).put("video", it.video).put("audio", it.audio.orEmpty()).put("bytes", it.bytes)
                    .put("height", it.height ?: 0),
            )
        }
        runCatching { index.writeText(array.toString()) }
    }

    /** The video the quality picker is open for ([DownloadAsk] shows it). */
    var asking by androidx.compose.runtime.mutableStateOf<VideoItem?>(null)

    /** Offers the qualities (with their sizes) before saving. */
    fun ask(video: VideoItem) {
        if (has(video.id) || jobs.containsKey(video.id)) return
        asking = video
    }

    fun start(video: VideoItem, height: Int? = null) {
        if (has(video.id) || jobs.containsKey(video.id)) return
        progress[video.id] = -1f
        active[video.id] = video
        jobs[video.id] = scope.launch {
            try {
                turn.withPermit { fetch(video, height) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("Skipii", "download ${video.id} failed", e)
                lastError = e.message ?: e.javaClass.simpleName
                toast("Download failed: $lastError")
                File(dir, "${video.id}.v.part").delete(); File(dir, "${video.id}.a.part").delete()
            } finally {
                progress.remove(video.id); active.remove(video.id); jobs.remove(video.id)
            }
        }
    }

    fun cancel(id: String) { jobs[id]?.cancel() }

    fun delete(id: String) {
        val item = items.firstOrNull { it.id == id } ?: return
        items.remove(item)
        listOfNotNull(item.video, item.audio, item.thumb).forEach { File(it).delete() }
        save()
    }

    private suspend fun fetch(video: VideoItem, height: Int?) {
        progress[video.id] = 0f
        val info = StreamCache.getOrLoad(video.id)
        val picked = StreamSelection.pick(info)
        val chosen = height?.let { h ->
            info.videoOnlyStreams
                .filter { it.isUrl && it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP && it.height == h }
                .minByOrNull { if (it.format == org.schabi.newpipe.extractor.MediaFormat.MPEG_4) 0 else 1 }
        }
        val muxedChoice = height?.let { h -> info.videoStreams.filter { it.isUrl && it.height == h }.firstOrNull() }
        val parts = when {
            chosen != null && picked.audio != null -> listOf(chosen, picked.audio)
            muxedChoice != null && chosen == null -> listOf(muxedChoice)
            picked.usesSeparate -> listOf(picked.video!!, picked.audio!!)
            picked.muxed != null -> listOf(picked.muxed)
            else -> error("No downloadable stream for this video")
        }
        val files = parts.mapIndexed { i, _ -> File(dir, "${video.id}.${if (i == 0) "v" else "a"}") }
        val sizes = parts.map { it.itagItem?.contentLength?.takeIf { n -> n > 0 } ?: 0L }
        val guess = sizes.sum().takeIf { it > 0 } ?: 1L
        var before = 0L
        parts.forEachIndexed { i, stream ->
            val done = download(stream.content, files[i]) { got -> progress[video.id] = ((before + got).toFloat() / guess).coerceIn(0f, 0.99f) }
            before += done
        }
        val thumb = video.thumbnail?.let { url ->
            runCatching {
                val file = File(dir, "${video.id}.jpg")
                Net.client.newCall(Request.Builder().url(url).header("User-Agent", Net.USER_AGENT).build()).execute().use { r ->
                    if (r.isSuccessful) file.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
                }
                file.takeIf { it.length() > 0 }?.path
            }.getOrNull()
        }
        val item = DownloadItem(
            video.id, info.name.ifBlank { video.title }, info.uploaderName ?: video.channel, thumb,
            info.duration.takeIf { it > 0 } ?: video.durationSec, files[0].path, files.getOrNull(1)?.path,
            files.sumOf { it.length() }, height ?: picked.playedHeight,
        )
        items.removeAll { it.id == item.id }
        items.add(0, item)
        save()
        toast("Saved: ${item.title}")
    }

    private fun toast(text: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_SHORT).show() }
    }

    /** Saves [url] to [file] in ranged pieces (YouTube slows a single long request down); returns its size. */
    private suspend fun download(url: String, file: File, onBytes: (Long) -> Unit): Long {
        val part = File(file.path + ".part")
        part.delete()
        var pos = 0L
        var total = -1L
        FileOutputStream(part).use { out ->
            while (total < 0 || pos < total) {
                currentCoroutineContext().ensureActive()
                val request = Request.Builder().url(url).header("User-Agent", Net.USER_AGENT)
                    .header("Range", "bytes=$pos-${pos + CHUNK - 1}").build()
                Net.client.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) error("The server refused the download (${r.code})")
                    if (total < 0) {
                        total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                            ?: r.body!!.contentLength().takeIf { it > 0 } ?: error("Unknown size")
                    }
                    val buffer = ByteArray(64 * 1024)
                    val input = r.body!!.byteStream()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        pos += n
                        onBytes(pos)
                    }
                }
            }
        }
        part.renameTo(file)
        return file.length()
    }

    fun sizeLabel(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
        else -> "%d MB".format(bytes / 1_000_000)
    }
}

/** The quality picker: every quality the video can be saved at, with the size it will take; one tap starts the download. */
@androidx.compose.runtime.Composable
fun DownloadAsk() {
    val video = Downloads.asking ?: return
    var options by androidx.compose.runtime.remember(video.id) { androidx.compose.runtime.mutableStateOf<List<Downloads.Option>?>(null) }
    var failed by androidx.compose.runtime.remember(video.id) { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(video.id) {
        runCatching { withContext(Dispatchers.IO) { Downloads.options(video) } }
            .onSuccess { options = it; if (it.isEmpty()) failed = true }
            .onFailure { failed = true }
    }
    val close = { Downloads.asking = null }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { close() },
        title = { androidx.compose.material3.Text("Download quality") },
        text = {
            androidx.compose.foundation.layout.Column {
                androidx.compose.material3.Text(
                    video.title, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = androidx.compose.ui.Modifier.padding(bottom = 10.dp),
                )
                when {
                    failed -> androidx.compose.material3.Text("Couldn't read this video's qualities. Check the connection and try again.", color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                    options == null -> androidx.compose.foundation.layout.Row(
                        androidx.compose.ui.Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) { MorphLoader(androidx.compose.material3.MaterialTheme.colorScheme.primary, androidx.compose.ui.Modifier.size(36.dp)) }
                    else -> options.orEmpty().forEach { o ->
                        androidx.compose.foundation.layout.Row(
                            androidx.compose.ui.Modifier.fillMaxWidth()
                                .clickable { Downloads.start(video, o.height); close() }
                                .padding(vertical = 13.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                        ) {
                            androidx.compose.material3.Text(if (o.height > 0) "${o.height}p" else "Auto", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            androidx.compose.material3.Text("about " + Downloads.sizeLabel(o.bytes), color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = { close() }) { androidx.compose.material3.Text("Cancel") } },
    )
}
