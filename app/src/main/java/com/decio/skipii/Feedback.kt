package com.decio.skipii

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private const val FeedbackAddress = "tyrahbanks8@gmail.com"

/**
 * Report a bug or ask for a feature without leaving the app: a type, a title and a description; "Done" hands the
 * message to the person's email app, addressed to the developer, ready to send.
 */
@Composable
fun FeedbackDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var bug by rememberSaveable { mutableStateOf(true) }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var noMail by remember { mutableStateOf(false) }
    val ready = title.isNotBlank() && body.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report a bug or request a feature") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(bug, { bug = true }, { Text("Bug") })
                    FilterChip(!bug, { bug = false }, { Text("Feature request") })
                }
                OutlinedTextField(
                    title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    body, { body = it },
                    label = { Text(if (bug) "What happened? What did you expect?" else "Describe the feature") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                )
                if (noMail) Text("No email app found on this phone.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    val kind = if (bug) "Bug" else "Feature request"
                    val text = buildString {
                        appendLine(body.trim())
                        appendLine()
                        appendLine("—")
                        appendLine("Su-Tube ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                        append("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    }
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                        putExtra(Intent.EXTRA_EMAIL, arrayOf(FeedbackAddress))
                        putExtra(Intent.EXTRA_SUBJECT, "[Su-Tube $kind] ${title.trim()}")
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    runCatching { context.startActivity(intent) }
                        .onSuccess { onDismiss() }
                        .onFailure { noMail = true }
                },
            ) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
