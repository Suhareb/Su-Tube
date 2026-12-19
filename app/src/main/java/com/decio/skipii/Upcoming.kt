package com.decio.skipii

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java.text.DateFormat
import java.util.Date

/** What tapping a stream that hasn't started shows: when it starts, and a reminder for that moment. */
@Composable
fun UpcomingDialog(player: PlayerState) {
    val item = player.upcoming ?: return
    val context = LocalContext.current
    var reminded by remember(item.id) { mutableStateOf(false) }
    val start = item.upcomingAtMs ?: 0L
    val close = { player.upcoming = null }
    AlertDialog(
        onDismissRequest = { close() },
        title = { Text(stringResource(R.string.up_title)) },
        text = {
            Column {
                Text(item.title, maxLines = 3)
                val whenText = if (start > 0L) stringResource(R.string.up_starts, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(start)), inText(start))
                else stringResource(R.string.up_unknown)
                Text(whenText)
                if (reminded) Text(stringResource(R.string.up_reminding))
            }
        },
        confirmButton = {
            if (start > System.currentTimeMillis() && !reminded) TextButton(onClick = { NewVideos.remind(context, item); reminded = true }) { Text(stringResource(R.string.up_remind)) }
            else TextButton(onClick = { close() }) { Text(stringResource(R.string.up_close)) }
        },
        dismissButton = { if (start > System.currentTimeMillis() && !reminded) TextButton(onClick = { close() }) { Text(stringResource(R.string.up_close)) } },
    )
}

/** "in 3 h 20 min" / "in 2 d 4 h" / "any moment now". */
private fun inText(startMs: Long): String {
    val minutes = ((startMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1 -> "any moment now"
        minutes < 60 -> "in $minutes min"
        minutes < 24 * 60 -> "in ${minutes / 60} h ${minutes % 60} min"
        else -> "in ${minutes / (24 * 60)} d ${(minutes / 60) % 24} h"
    }
}
