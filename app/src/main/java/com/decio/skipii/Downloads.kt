package com.decio.skipii

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.nio.ByteBuffer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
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
    val audioOnly: Boolean = false,
) {
    /** Where it plays from: a file in the app's storage, or a file in Download/Su-tube (a content address). */
    val uri: Uri get() = if (video.startsWith("content:")) Uri.parse(video) else Uri.fromFile(File(video))

    fun toVideo() = VideoItem(
        id = id, title = title, channel = channel, channelUrl = null,
        thumbnail = thumb?.let { "file://$it" }, avatar = null, durationSec = durationSec, views = 0, uploaded = null,
    )
}

/**
 * Offline viewing: a video is saved to the phone (its streams as the player would pick them, at the chosen quality)
 * and then plays from the files, with no connection (see [PlaybackService]). One download runs at a time; the rest wait.
 * Videos are saved as one MP4 in Download/Su-tube/Videos and audio in Download/Su-tube/Audios, where other apps and the
 * Files app see them too (where that isn't possible, in the app's own storage).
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
    data class Option(val height: Int, val bytes: Long, val webm: Boolean = false)

    /** An audio quality on offer: its stream, a label such as "128 kbps · M4A", and about how big the file is. */
    data class AudioChoice(val itag: Int, val label: String, val bytes: Long)

    /** Smaller = better to save: H.264 in MP4 plays everywhere, then other MP4 codecs, then WebM. */
    private fun rank(s: org.schabi.newpipe.extractor.stream.VideoStream): Int = when {
        s.format == org.schabi.newpipe.extractor.MediaFormat.MPEG_4 && s.codec?.startsWith("avc1") == true -> 0
        s.format == org.schabi.newpipe.extractor.MediaFormat.MPEG_4 -> 1
        else -> 2
    }

    private fun kbps(s: org.schabi.newpipe.extractor.stream.AudioStream): Int =
        s.averageBitrate.takeIf { it > 0 }?.let { if (it > 2000) it / 1000 else it } ?: 128

    private fun audioSize(s: org.schabi.newpipe.extractor.stream.Stream?, seconds: Long): Long =
        s?.itagItem?.contentLength?.takeIf { it > 0 }
            ?: ((s as? org.schabi.newpipe.extractor.stream.AudioStream)?.let { kbps(it) } ?: 128) * 125L * seconds

    /** The audio that goes with a video file: AAC (M4A) for MP4, Opus (WebM) for WebM. */
    private fun audioFor(info: org.schabi.newpipe.extractor.stream.StreamInfo, webm: Boolean): org.schabi.newpipe.extractor.stream.AudioStream? {
        val pool = AudioTracks.poolFor(info)
        val want = if (webm) org.schabi.newpipe.extractor.MediaFormat.WEBMA_OPUS else org.schabi.newpipe.extractor.MediaFormat.M4A
        return pool.filter { it.format == want || (webm && it.format == org.schabi.newpipe.extractor.MediaFormat.WEBMA) }
            .maxByOrNull { it.averageBitrate }
            ?: AudioTracks.pickStream(info)
    }

    /** The qualities [video] can be saved at (best first) with their sizes. Blocks: run it off the main thread. */
    fun options(video: VideoItem): List<Option> {
        val info = StreamCache.getOrLoad(video.id)
        val separate = info.videoOnlyStreams
            .filter { it.isUrl && it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP && it.height > 0 }
            .groupBy { it.height }
            .map { (h, list) ->
                val best = list.minByOrNull { rank(it) }!!
                val webm = best.format != org.schabi.newpipe.extractor.MediaFormat.MPEG_4
                val audio = audioFor(info, webm)
                val own = best.itagItem?.contentLength?.takeIf { it > 0 } ?: ((best.bitrate.takeIf { it > 0 } ?: 1_500_000).toLong() * info.duration / 8)
                Option(h, own + (audio?.let { audioSize(it, info.duration) } ?: 0L), webm)
            }
        if (separate.isNotEmpty() && AudioTracks.pickStream(info) != null) return separate.sortedByDescending { it.height }
        return info.videoStreams
            .filter { it.isUrl && it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP }
            .map { Option(it.height, it.itagItem?.contentLength?.takeIf { n -> n > 0 } ?: ((it.bitrate.takeIf { b -> b > 0 } ?: 800_000).toLong() * info.duration / 8), it.format != org.schabi.newpipe.extractor.MediaFormat.MPEG_4) }
            .sortedByDescending { it.height }
    }

    /** The audio qualities [video] can be saved at (best first). Blocks: run it off the main thread. */
    fun audioOptions(video: VideoItem): List<AudioChoice> {
        val info = StreamCache.getOrLoad(video.id)
        val pool = AudioTracks.poolFor(info)
        val m4a = pool.filter { it.format == org.schabi.newpipe.extractor.MediaFormat.M4A }
        return m4a.ifEmpty { pool }
            .groupBy { kbps(it) }
            .map { (rate, list) ->
                val s = list.first()
                AudioChoice(s.itag, "$rate kbps · " + (s.format?.name ?: "audio").replace("WEBMA_OPUS", "Opus").replace("M4A", "M4A (AAC)"), audioSize(s, info.duration))
            }
            .sortedByDescending { it.label.substringBefore(' ').toIntOrNull() ?: 0 }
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
                    o.optInt("height").takeIf { it > 0 }, o.optBoolean("ao"),
                )
                // Gone when its file was removed from outside (the Files app, say).
                if (exists(item.video) && (item.audio == null || exists(item.audio))) items += item
            }
        }
        // Half-finished files from a run that was cut off.
        dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
    }

    val appContext: Context get() = app

    private fun exists(ref: String): Boolean =
        if (ref.startsWith("content:")) runCatching { app.contentResolver.openAssetFileDescriptor(Uri.parse(ref), "r")?.use { true } ?: false }.getOrDefault(false)
        else File(ref).exists()

    private fun remove(ref: String) {
        if (ref.startsWith("content:")) runCatching { app.contentResolver.delete(Uri.parse(ref), null, null) } else File(ref).delete()
    }

    fun item(id: String): DownloadItem? = if (::app.isInitialized) items.firstOrNull { it.id == id } else null
    fun has(id: String) = item(id) != null

    private fun save() {
        val array = JSONArray()
        items.forEach {
            array.put(
                JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel).put("thumb", it.thumb.orEmpty())
                    .put("dur", it.durationSec).put("video", it.video).put("audio", it.audio.orEmpty()).put("bytes", it.bytes)
                    .put("height", it.height ?: 0).put("ao", it.audioOnly),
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

    /** Saves just the sound ([itag] is the quality picked), as an audio file. */
    fun startAudio(video: VideoItem, itag: Int) = start(video, null, itag)

    fun start(video: VideoItem, height: Int? = null, audioItag: Int? = null) {
        if (has(video.id) || jobs.containsKey(video.id)) return
        progress[video.id] = -1f
        active[video.id] = video
        Haptics.fire(Haptics.Kind.TAP, Haptics.Category.DOWNLOADS)
        jobs[video.id] = scope.launch {
            try {
                turn.withPermit { if (audioItag != null) fetchAudio(video, audioItag) else fetch(video, height) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("Skipii", "download ${video.id} failed", e)
                lastError = e.message ?: e.javaClass.simpleName
                toast("Download failed: $lastError")
                Haptics.fire(Haptics.Kind.ERROR, Haptics.Category.DOWNLOADS)
                listOf("v", "a", "v.part", "a.part", "mp4", "mux").forEach { File(dir, "${video.id}.$it").delete() }
            } finally {
                progress.remove(video.id); active.remove(video.id); jobs.remove(video.id)
            }
        }
    }

    fun cancel(id: String) {
        val job = jobs[id] ?: return
        Haptics.fire(Haptics.Kind.TICK, Haptics.Category.DOWNLOADS)
        job.cancel()
    }

    fun delete(id: String) {
        val item = items.firstOrNull { it.id == id } ?: return
        Haptics.fire(Haptics.Kind.CONFIRM, Haptics.Category.DOWNLOADS)
        items.remove(item)
        listOfNotNull(item.video, item.audio, item.thumb).forEach { remove(it) }
        save()
    }

    private suspend fun fetch(video: VideoItem, height: Int?) {
        progress[video.id] = 0f
        val info = StreamCache.getOrLoad(video.id)
        val picked = StreamSelection.pick(info)
        val chosen = height?.let { h ->
            info.videoOnlyStreams
                .filter { it.isUrl && it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP && it.height == h }
                .minByOrNull { rank(it) }
        }
        val webm = chosen != null && chosen.format != org.schabi.newpipe.extractor.MediaFormat.MPEG_4
        val muxedChoice = height?.let { h -> info.videoStreams.filter { it.isUrl && it.height == h }.firstOrNull() }
        val pairAudio = if (chosen != null) audioFor(info, webm) else null
        val parts = when {
            chosen != null && pairAudio != null -> listOf(chosen, pairAudio)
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
            val done = download(stream.content, files[i]) { got -> progress[video.id] = ((before + got).toFloat() / guess).coerceIn(0f, 0.98f) }
            before += done
        }
        val title = info.name.ifBlank { video.title }
        val playedHeight = height ?: picked.playedHeight
        val isWebm = if (parts.size == 1) (parts[0] as? org.schabi.newpipe.extractor.stream.VideoStream)?.format != org.schabi.newpipe.extractor.MediaFormat.MPEG_4 else webm || picked.video?.format == org.schabi.newpipe.extractor.MediaFormat.WEBM
        val ext = if (isWebm) "webm" else "mp4"
        // One file in Download/Su-tube/Videos, if it can be made; otherwise the streams stay in the app as they are.
        var ref: String? = null
        var second: String? = null
        var size = 0L
        runCatching {
            val whole = File(dir, "${video.id}.mux")
            if (files.size == 2) mux(files[0], files[1], whole, isWebm) else files[0].copyTo(whole, overwrite = true)
            ref = export(whole, fileName(title, playedHeight?.let { "${it}p" }, ext), if (isWebm) "video/webm" else "video/mp4", "Videos")
            size = whole.length()
            whole.delete()
        }.onFailure { Log.w("Skipii", "download ${video.id}: no single file (${it.message})"); File(dir, "${video.id}.mux").delete() }
        if (ref != null) files.forEach { it.delete() }
        else {
            ref = files[0].path; second = files.getOrNull(1)?.path; size = files.sumOf { it.length() }
            toast("Saved inside the app only (couldn't make a shareable file)")
        }
        finish(video, info.duration, title, info.uploaderName, ref!!, second, size, playedHeight, false)
    }

    private suspend fun fetchAudio(video: VideoItem, itag: Int) {
        progress[video.id] = 0f
        val info = StreamCache.getOrLoad(video.id)
        val stream = AudioTracks.poolFor(info).firstOrNull { it.itag == itag } ?: AudioTracks.pickStream(info) ?: error("No audio for this video")
        val file = File(dir, "${video.id}.a")
        val guess = stream.itagItem?.contentLength?.takeIf { it > 0 } ?: 1L
        download(stream.content, file) { got -> progress[video.id] = (got.toFloat() / guess).coerceIn(0f, 0.98f) }
        val title = info.name.ifBlank { video.title }
        val m4a = stream.format == org.schabi.newpipe.extractor.MediaFormat.M4A
        val ext = if (m4a) "m4a" else "webm"
        var ref: String? = null
        var size = file.length()
        runCatching {
            ref = export(file, fileName(title, "${kbps(stream)}kbps", ext), if (m4a) "audio/mp4" else "audio/webm", "Audios")
        }.onFailure { Log.w("Skipii", "download ${video.id}: audio export failed (${it.message})") }
        if (ref != null) file.delete() else { ref = file.path; toast("Saved inside the app only (couldn't reach Download)") }
        finish(video, info.duration, title, info.uploaderName, ref!!, null, size, null, true)
    }

    private fun finish(video: VideoItem, duration: Long, title: String, channel: String?, ref: String, second: String?, size: Long, height: Int?, audioOnly: Boolean) {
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
            video.id, title, channel ?: video.channel, thumb, duration.takeIf { it > 0 } ?: video.durationSec,
            ref, second, size, height, audioOnly,
        )
        items.removeAll { it.id == item.id }
        items.add(0, item)
        save()
        toast("Saved: ${item.title}")
        Haptics.fire(Haptics.Kind.SUCCESS, Haptics.Category.DOWNLOADS)
    }

    private fun fileName(title: String, tag: String?, ext: String): String {
        val clean = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(80).ifBlank { "video" }
        return clean + (tag?.let { " ($it)" } ?: "") + "." + ext
    }

    /**
     * Puts [src] in Download/Su-tube/[folder] (Android 10 and up through MediaStore, which needs no permission; before
     * that straight into the folder, if the storage permission is there) and returns where it can be played from, or
     * null when it couldn't be put there.
     */
    private fun export(src: File, name: String, mime: String, folder: String): String? {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = app.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Su-tube/$folder")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                resolver.openOutputStream(uri)!!.use { out -> src.inputStream().use { it.copyTo(out, 256 * 1024) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            return uri.toString()
        }
        if (androidx.core.content.ContextCompat.checkSelfPermission(app, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        @Suppress("DEPRECATION")
        val target = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Su-tube/$folder").apply { mkdirs() }
        var out = File(target, name)
        var n = 1
        while (out.exists()) out = File(target, name.substringBeforeLast('.') + " (${n++})." + name.substringAfterLast('.'))
        src.copyTo(out)
        android.media.MediaScannerConnection.scanFile(app, arrayOf(out.path), arrayOf(mime), null)
        return out.path
    }

    /** One MP4 (or WebM) from a video file and an audio file: the samples are copied as they are, nothing is re-encoded. */
    private fun mux(videoFile: File, audioFile: File, out: File, webm: Boolean) {
        out.delete()
        val muxer = MediaMuxer(out.path, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val extractors = ArrayList<MediaExtractor>()
        var started = false
        try {
            val tracks = ArrayList<Pair<MediaExtractor, Int>>()
            for ((file, prefix) in listOf(videoFile to "video/", audioFile to "audio/")) {
                val ex = MediaExtractor().also { extractors += it; it.setDataSource(file.path) }
                val index = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true }
                    ?: error("no ${prefix.trim('/')} track")
                ex.selectTrack(index)
                tracks += ex to muxer.addTrack(ex.getTrackFormat(index))
            }
            muxer.start(); started = true
            val buffer = ByteBuffer.allocate(6 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            // Whichever file is behind in time goes next, so the two stay interleaved.
            while (true) {
                val next = tracks.filter { it.first.sampleTime >= 0 }.minByOrNull { it.first.sampleTime } ?: break
                val (ex, track) = next
                buffer.clear()
                val n = ex.readSampleData(buffer, 0)
                if (n < 0) break
                info.set(0, n, ex.sampleTime, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(track, buffer, info)
                ex.advance()
            }
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            extractors.forEach { runCatching { it.release() } }
        }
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
                    // A server that ignores Range answers 200 with the whole file. That is fine for the first piece (it is all of
                    // it), but appended after earlier pieces it would corrupt the file: fail clearly instead.
                    if (r.code != 206 && pos > 0L) error("The server ignored the range request (${r.code}); the download can't continue safely")
                    if (r.code == 206) {
                        val start = r.header("Content-Range")?.substringAfter("bytes ", "")?.substringBefore('-')?.trim()?.toLongOrNull()
                        if (start != null && start != pos) error("The server sent the wrong part of the file (from $start, expected $pos)")
                    }
                    val before = pos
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
                    if (pos == before) error("The server sent nothing")
                }
            }
        }
        if (file.exists()) file.delete()
        if (!part.renameTo(file)) {
            part.delete()
            error("Couldn't save the finished file")
        }
        return file.length()
    }

    fun sizeLabel(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
        else -> "%d MB".format(bytes / 1_000_000)
    }
}

/** The picker: the qualities the video can be saved at (with the size each takes), then the audio-only ones; one tap starts the download. */
@androidx.compose.runtime.Composable
fun DownloadAsk() {
    val video = Downloads.asking ?: return
    var options by androidx.compose.runtime.remember(video.id) { androidx.compose.runtime.mutableStateOf<List<Downloads.Option>?>(null) }
    var audio by androidx.compose.runtime.remember(video.id) { androidx.compose.runtime.mutableStateOf<List<Downloads.AudioChoice>>(emptyList()) }
    var failed by androidx.compose.runtime.remember(video.id) { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(video.id) {
        runCatching {
            withContext(Dispatchers.IO) {
                val v = runCatching { Downloads.options(video) }.getOrDefault(emptyList())
                val a = runCatching { Downloads.audioOptions(video) }.getOrDefault(emptyList())
                v to a
            }
        }.onSuccess { (v, a) -> options = v; audio = a; if (v.isEmpty() && a.isEmpty()) failed = true }
            .onFailure { failed = true }
    }
    val close = { Downloads.asking = null }
    val muted = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    val primary = androidx.compose.material3.MaterialTheme.colorScheme.primary
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { close() },
        title = { androidx.compose.material3.Text("Download") },
        text = {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                androidx.compose.material3.Text(
                    video.title, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = muted, modifier = androidx.compose.ui.Modifier.padding(bottom = 10.dp),
                )
                @androidx.compose.runtime.Composable
                fun heading(text: String) = androidx.compose.material3.Text(
                    text, color = primary, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                    modifier = androidx.compose.ui.Modifier.padding(top = 6.dp, bottom = 2.dp),
                )
                @androidx.compose.runtime.Composable
                fun row(label: String, size: Long, onClick: () -> Unit) = androidx.compose.foundation.layout.Row(
                    androidx.compose.ui.Modifier.fillMaxWidth().clickable { onClick(); close() }.padding(vertical = 13.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    androidx.compose.material3.Text(label, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    androidx.compose.material3.Text("about " + Downloads.sizeLabel(size), color = muted)
                }
                when {
                    failed -> androidx.compose.material3.Text("Couldn't read this video's qualities. Check the connection and try again.", color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                    options == null -> androidx.compose.foundation.layout.Row(
                        androidx.compose.ui.Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) { MorphLoader(androidx.compose.material3.MaterialTheme.colorScheme.primary, androidx.compose.ui.Modifier.size(36.dp)) }
                    else -> {
                        if (options.orEmpty().isNotEmpty()) {
                            heading("Video")
                            options.orEmpty().forEach { o ->
                                row((if (o.height > 0) "${o.height}p" else "Auto") + if (o.webm) " · WebM" else " · MP4", o.bytes) { Downloads.start(video, o.height) }
                            }
                        }
                        if (audio.isNotEmpty()) {
                            heading("Audio only")
                            audio.forEach { a -> row(a.label, a.bytes) { Downloads.startAudio(video, a.itag) } }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = { close() }) { androidx.compose.material3.Text("Cancel") } },
    )
}
