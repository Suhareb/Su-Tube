package com.decio.skipii

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** How old a card's "3 weeks ago" is, in days (null when the text isn't one). */
internal fun ageDays(video: VideoItem): Double? {
    video.publishedMs?.let { return (System.currentTimeMillis() - it) / 86_400_000.0 }
    val text = video.uploaded?.lowercase() ?: return null
    val n = Regex("(\\d+)").find(text)?.value?.toDoubleOrNull() ?: return null
    return when {
        "second" in text || "minute" in text -> 0.0
        "hour" in text -> n / 24.0
        "day" in text -> n
        "week" in text -> n * 7
        "month" in text -> n * 30.4
        "year" in text -> n * 365
        else -> null
    }
}

private val Periods = listOf(
    "Last week" to 7, "Last month" to 30, "Last 2 months" to 61, "Last 3 months" to 91,
    "Last 4 months" to 122, "Last 5 months" to 152,
)

/**
 * Catch up: pick how far back (a week to five months) and Shorts or full videos; the app reads the subscriptions
 * feed that far back, leaves out what's already in the watch history, and plays the rest as a playlist (Shorts open
 * in the Shorts player), oldest first.
 */
@Composable
fun CatchUpDialog(lib: LibraryData, onDismiss: () -> Unit) {
    var period by remember { mutableStateOf(1) }
    var shorts by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var go by remember { mutableStateOf(0) }
    val playAll = LocalPlayAll.current
    val openShorts = LocalShortsOpener.current

    LaunchedEffect(go) {
        if (go == 0) return@LaunchedEffect
        working = true
        note = null
        val days = Periods[period].second
        val subs = lib.subscriptions
        val history = lib.history
        subs.ensureLoaded()
        history.ensureLoaded()
        suspend fun settle() { delay(300); while (subs.waiting || subs.loading || history.loading) delay(250) }
        settle()
        // Reads back through the feed until it's older than the period (or runs out).
        var pages = 0
        while (pages < 40 && subs.hasMore) {
            val oldest = subs.videos.mapNotNull(::ageDays).maxOrNull()
            if (oldest != null && oldest > days) break
            subs.loadMore(); pages++
            settle()
        }
        var hp = 0
        while (hp < 12 && history.hasMore) { history.loadMore(); hp++; settle() }
        val seen = history.videos.mapTo(HashSet()) { it.id }
        val picked = subs.videos
            .filter { v ->
                val age = ageDays(v)
                age != null && age <= days &&
                    (if (shorts) v.durationSec in 1..60 else v.durationSec > 60) &&
                    v.id !in seen && ResumeStore.progress(v.id) == null &&
                    (v.watchedPercent ?: 0) < 5 && !Dismissed.hides(v)
            }
            .distinctBy { it.id }
            .sortedByDescending { ageDays(it) ?: 0.0 }
            .takeLast(100)
        working = false
        if (picked.isEmpty()) { note = "Nothing new from your subscriptions in that time." ; return@LaunchedEffect }
        onDismiss()
        if (shorts) openShorts(picked, 0) else playAll(picked, false)
    }

    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text("Catch up") },
        text = {
            if (working) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(8.dp))
                    MorphLoader(MaterialTheme.colorScheme.primary, Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Reading your subscriptions…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Go back how far?", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Periods.forEachIndexed { i, (label, _) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(period == i, role = Role.RadioButton, onClick = { period = i }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(period == i, null)
                        Spacer(Modifier.width(10.dp))
                        Text(label, modifier = Modifier.padding(vertical = 8.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!shorts, { shorts = false }, { Text("Full videos") })
                    FilterChip(shorts, { shorts = true }, { Text("Shorts") })
                }
                note?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { if (!working) TextButton(onClick = { go++ }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (working) "Stop" else "Cancel") } },
    )
}
