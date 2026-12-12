package dev.phantomwatch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.phantomwatch.R
import dev.phantomwatch.social.Social

@Composable
internal fun CommentReportDialog(
    onDismiss: () -> Unit,
    onReport: (Social.ReportReason) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.comments_report_title)) },
        text = { Text(stringResource(R.string.comments_report_body)) },
        confirmButton = {
            Column {
                Social.ReportReason.entries.forEach { reason ->
                    TextButton(onClick = { onReport(reason) }) {
                        Text(reason.name.lowercase().replaceFirstChar { it.uppercase() })
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
