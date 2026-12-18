package com.celsoazevedo.radiohz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.BackupRepository
import com.celsoazevedo.radiohz.data.Transfer

/** The test tag of [TransferProgress], by which tests find it. */
internal const val TRANSFER_PROGRESS_TAG = "transfer_progress"

/** The test tag of [TransferLine]. */
internal const val TRANSFER_LINE_TAG = "transfer_line"

/**
 * How far a backup transfer has gone, as Material's linear progress indicator: at [percent], or
 * indeterminate while that is not known. The text beside it says the same, so screen readers do not
 * read it.
 */
@Composable
fun TransferProgress(percent: Int?, modifier: Modifier = Modifier) {
    val line = modifier.fillMaxWidth().clearAndSetSemantics { testTag = TRANSFER_PROGRESS_TAG }
    if (percent != null) LinearProgressIndicator(progress = { percent / 100f }, modifier = line)
    else LinearProgressIndicator(modifier = line)
}

/**
 * While [backup] runs a transfer, a slim [TransferProgress] the frame shows on every page, so that
 * leaving Settings never hides it (docs/features/frame-and-navigation.md). It is laid over what is
 * there, taking no room, and comes and goes at once, so nothing moves. Screen readers hear
 * "Exporting backup" or "Importing backup" once, as it starts, without the focus moving: the line
 * is a polite live region, there before the transfer, since a live region is announced when what it
 * holds changes, not when it appears. The share done is not part of what it holds, so it is not
 * read again as it goes up.
 */
@Composable
fun TransferLine(backup: BackupRepository, modifier: Modifier = Modifier) {
    val transfer by backup.transfer.collectAsStateWithLifecycle()
    val running = transfer
    val announced =
        when (running?.kind) {
            null -> null
            Transfer.Kind.Export -> stringResource(R.string.backup_exporting)
            Transfer.Kind.Read -> stringResource(R.string.backup_reading)
            Transfer.Kind.Import -> stringResource(R.string.backup_importing)
        }
    Box(modifier.fillMaxWidth().height(LINE_HEIGHT)) {
        if (running != null) TransferProgress(running.percent)
        // The words are on a small node at the line's start: a node across the page would take
        // its edge from the touch bounds accessibility services get for what lies under it, as a
        // page's top buttons beside the rail.
        Announcement(announced, Modifier.testTag(TRANSFER_LINE_TAG))
    }
}

/** The height of Material's linear progress indicator: the line's, kept while it is empty. */
private val LINE_HEIGHT = 4.dp
