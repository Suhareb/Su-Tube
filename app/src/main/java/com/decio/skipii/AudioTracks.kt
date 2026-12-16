package com.decio.skipii

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.ConcurrentHashMap
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo

/** What an audio track of a video is. */
enum class AudioKind { Original, Dubbed, AutoDubbed, Descriptive, Secondary }

/** One audio track of a video (a creator's dub, YouTube's auto-dub, audio description, the original). */
@Immutable
data class AudioOption(val id: String, val language: String, val kind: AudioKind)

/**
 * Audio languages (dubs). A video with a single track plays as ever. With several, the player offers an Audio button;
 * a pick there holds for that video and carries on from the same spot ([PlayerState.setAudioTrack]). Videos always
 * start in their original language unless Settings › Captions & Dubbing › Audio track names a language; YouTube's
 * AI auto-dubs are only picked for you when that page allows them.
 */
object AudioTracks {
    private const val KEY_LANGUAGE = "audio_language"
    private const val KEY_AUTO = "audio_auto_dub"
    private var prefs: SharedPreferences? = null

    /** The language to start videos in ("" = each video's original). */
    var language by mutableStateOf("")
        private set
    /** Pick YouTube's auto-dubbed track for [language] when the creator made none. */
    var allowAutoDub by mutableStateOf(false)
        private set

    /** The track picked in the player, per video (this run of the app). */
    private val picked = ConcurrentHashMap<String, String>()

    fun init(context: Context) {
        val p = context.getSharedPreferences("playback", Context.MODE_PRIVATE).also { prefs = it }
        language = p.getString(KEY_LANGUAGE, "").orEmpty()
        allowAutoDub = p.getBoolean(KEY_AUTO, false)
    }

    fun chooseLanguage(tag: String) {
        language = tag
        prefs?.edit()?.putString(KEY_LANGUAGE, tag)?.apply()
    }

    fun chooseAutoDub(on: Boolean) {
        allowAutoDub = on
        prefs?.edit()?.putBoolean(KEY_AUTO, on)?.apply()
    }

    fun choose(videoId: String, trackId: String) { picked[videoId] = trackId }

    private class Track(val id: String, val language: String, val kind: AudioKind, val streams: List<AudioStream>)

    private fun kindOf(s: AudioStream): AudioKind {
        val auto = s.content.contains("dubbed-auto") || s.audioTrackName.orEmpty().contains("auto", ignoreCase = true)
        return when (s.audioTrackType) {
            AudioTrackType.DUBBED -> if (auto) AudioKind.AutoDubbed else AudioKind.Dubbed
            AudioTrackType.DESCRIPTIVE -> AudioKind.Descriptive
            AudioTrackType.SECONDARY -> AudioKind.Secondary
            else -> AudioKind.Original
        }
    }

    private fun usable(info: StreamInfo): List<AudioStream> =
        info.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }

    private fun tracks(info: StreamInfo): List<Track> =
        usable(info).groupBy { s ->
            s.audioTrackId?.takeIf { it.isNotBlank() } ?: ((s.audioLocale?.toLanguageTag() ?: "und") + "/" + kindOf(s).name)
        }.map { (id, streams) ->
            val first = streams.first()
            Track(id, first.audioLocale?.toLanguageTag().orEmpty(), kindOf(first), streams)
        }

    /** Every track the video has, the original first; empty unless there is a choice to make (two or more). */
    fun options(info: StreamInfo): List<AudioOption> {
        val all = tracks(info)
        if (all.size < 2) return emptyList()
        return all.sortedBy { if (it.kind == AudioKind.Original) 0 else 1 }.map { AudioOption(it.id, it.language, it.kind) }
    }

    /** The id of the track that plays: the one picked in the player, else by Settings, else the original. Null with a single track. */
    fun resolve(info: StreamInfo): String? = chosenTrack(info)?.id

    private fun chosenTrack(info: StreamInfo): Track? {
        val all = tracks(info)
        if (all.size < 2) return all.firstOrNull()
        picked[info.id]?.let { id -> all.firstOrNull { it.id == id }?.let { return it } }
        val want = language.substringBefore('-')
        if (want.isNotEmpty()) {
            val inLanguage = all.filter { it.language.substringBefore('-').equals(want, ignoreCase = true) }
            (inLanguage.firstOrNull { it.kind == AudioKind.Dubbed }
                ?: inLanguage.firstOrNull { it.kind == AudioKind.Original }
                ?: inLanguage.firstOrNull { it.kind == AudioKind.AutoDubbed && allowAutoDub })?.let { return it }
        }
        // Never a description track by itself: the original, else any plain one.
        return all.firstOrNull { it.kind == AudioKind.Original } ?: all.firstOrNull { it.kind != AudioKind.Descriptive } ?: all.first()
    }

    /** A dubbed track (the creator's, else YouTube's auto-dub) in [tag]'s language, its best stream; null when the video has none. */
    fun dubStream(info: StreamInfo, tag: String): AudioStream? {
        val want = tag.substringBefore('-')
        val inLanguage = tracks(info).filter { it.language.substringBefore('-').equals(want, ignoreCase = true) }
        val track = inLanguage.firstOrNull { it.kind == AudioKind.Dubbed } ?: inLanguage.firstOrNull { it.kind == AudioKind.AutoDubbed } ?: return null
        return track.streams.sortedWith(
            compareBy<AudioStream> { if (it.format == MediaFormat.M4A) 0 else 1 }.thenByDescending { it.averageBitrate },
        ).firstOrNull()
    }

    /** Every quality of the track that plays for [info] (what an audio download offers). */
    fun poolFor(info: StreamInfo): List<AudioStream> = chosenTrack(info)?.streams ?: usable(info)

    /** The stream to play for [info]: the chosen track's best (M4A first, then the highest bitrate). */
    fun pickStream(info: StreamInfo): AudioStream? {
        val pool = chosenTrack(info)?.streams ?: usable(info)
        return pool.sortedWith(
            compareBy<AudioStream> { if (it.format == MediaFormat.M4A) 0 else 1 }.thenByDescending { it.averageBitrate },
        ).firstOrNull()
    }
}

/** The Audio sheet: every track of the video, the playing one ticked; a pick switches in place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioSheet(state: PlayerState, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val details = state.details ?: return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.audio_title),
                fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            )
            details.audioTracks.forEach { option ->
                QualityRow(audioTitle(option), audioTag(option), option.id == details.audioTrackId) {
                    state.setAudioTrack(option.id); onDismiss()
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

/** A track's name: its language, or "Original" when the video doesn't say. */
@Composable
fun audioTitle(o: AudioOption): String =
    if (o.language.isNotBlank()) CaptionNames.full(o.language) else stringResource(R.string.audio_kind_original)

@Composable
fun audioTag(o: AudioOption): String? = when (o.kind) {
    AudioKind.Original -> stringResource(R.string.audio_kind_original)
    AudioKind.Dubbed -> stringResource(R.string.audio_kind_dubbed)
    AudioKind.AutoDubbed -> stringResource(R.string.audio_kind_auto)
    AudioKind.Descriptive -> stringResource(R.string.audio_kind_descriptive)
    AudioKind.Secondary -> stringResource(R.string.audio_kind_secondary)
}
