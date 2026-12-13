package com.decio.skipii

import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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

    fun start(video: VideoItem) {
        if (has(video.id) || jobs.containsKey(video.id)) return
        progress[video.id] = -1f
        active[video.id] = video
        jobs[video.id] = scope.launch {
            try {
                turn.withPermit { fetch(video) }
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

    private suspend fun fetch(video: VideoItem) {
        progress[video.id] = 0f
        val info = StreamCache.getOrLoad(video.id)
        val picked = StreamSelection.pick(info)
        val parts = when {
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
            files.sumOf { it.length() }, picked.playedHeight,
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
