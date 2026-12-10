package com.decio.skipii

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay

/**
 * Basic channel analytics inside the app, from what YouTube shows anyone: subscribers, the views of the uploads read so
 * far (the average, the middle one, the best), how often it uploads, and a bar chart of the latest uploads' views.
 * (Watch time, revenue and audience are Studio-only; YouTube doesn't hand them to anyone else.)
 */
@Composable
fun ChannelAnalytics(state: ChannelState, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    LaunchedEffect(state) {
        state.videos.ensureLoaded()
        // Reads a few pages of uploads for a fair sample.
        var rounds = 0
        var ticks = 0
        while (rounds < 4 && ticks++ < 60) {
            delay(400)
            if (state.videos.loading || state.videos.waiting) continue
            if (!state.videos.hasMore || state.videos.videos.size >= 60) break
            state.videos.loadMore()
            rounds++
        }
    }
    val videos = state.videos.videos
    val busy = state.videos.loading || state.videos.waiting
    val views = videos.map { it.views }
    val total = views.sum()
    val average = if (views.isEmpty()) 0L else total / views.size
    val median = if (views.isEmpty()) 0L else views.sorted().let { it[it.size / 2] }
    val best = videos.maxByOrNull { it.views }
    val dated = videos.mapNotNull { it.publishedMs }
    val perMonth = if (dated.size >= 2) {
        val span = (dated.max() - dated.min()).coerceAtLeast(1L) / (30.4 * 24 * 3600 * 1000)
        if (span < 0.25) null else (dated.size / span)
    } else null

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.clip(RoundedCornerShape(28.dp)).background(c.surfaceContainerHigh).padding(20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Channel analytics", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = c.onSurface)
            Text(state.details?.name.orEmpty(), color = c.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("Subscribers", state.details?.subscribers?.takeIf { it > 0 }?.let(::formatCount) ?: "—", Modifier.weight(1f))
                Stat("Videos read", videos.size.toString() + if (busy) "…" else "", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("Average views", formatCount(average), Modifier.weight(1f))
                Stat("Median views", formatCount(median), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("Views of these", formatCount(total), Modifier.weight(1f))
                Stat("Uploads / month", perMonth?.let { "%.1f".format(it) } ?: "—", Modifier.weight(1f))
            }
            best?.let {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.primaryContainer).padding(14.dp)) {
                    Text("Top video", color = c.onPrimaryContainer.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(it.title, color = c.onPrimaryContainer, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(formatCount(it.views) + " views", color = c.onPrimaryContainer, fontSize = 13.sp)
                }
            }
            val recent = videos.take(15).reversed()
            if (recent.size >= 2) {
                Text("Views of the latest uploads", color = c.onSurfaceVariant, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                val top = (recent.maxOf { it.views }).coerceAtLeast(1L).toFloat()
                val bar = c.primary
                Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                    val gap = 4.dp.toPx()
                    val w = (size.width - gap * (recent.size - 1)) / recent.size
                    recent.forEachIndexed { i, v ->
                        val h = (size.height * (v.views / top)).coerceAtLeast(3.dp.toPx())
                        drawRoundRect(bar, Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(w.coerceAtMost(8.dp.toPx()) / 2f))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("older", color = c.onSurfaceVariant, fontSize = 11.sp)
                    Text("newest", color = c.onSurfaceVariant, fontSize = 11.sp)
                }
            }
            Text(
                "Built from the channel's public uploads. Watch time, revenue and audience figures are only in YouTube Studio.",
                color = c.onSurfaceVariant, fontSize = 11.5.sp,
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(c.surfaceContainerHighest).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(value, color = c.onSurface, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, maxLines = 1)
        Text(label, color = c.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
    }
}
