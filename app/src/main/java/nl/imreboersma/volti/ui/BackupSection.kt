package nl.imreboersma.volti.ui

import android.app.Application
import android.content.res.Resources
import android.database.SQLException
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.R
import nl.imreboersma.volti.backup.BackupProblem
import nl.imreboersma.volti.backup.BackupRejected
import nl.imreboersma.volti.backup.BackupSummary
import nl.imreboersma.volti.backup.PendingRestore
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.components.ListCard
import nl.imreboersma.volti.ui.components.SecondaryButton
import nl.imreboersma.volti.ui.components.SectionHeading
import nl.imreboersma.volti.ui.components.Space
import java.io.IOException
import java.time.LocalDate

/** Where a backup or a restore is; what it says stays until the next one. */
sealed interface BackupState {
    data object Idle : BackupState

    data class Working(val restoring: Boolean) : BackupState

    /** Read and checked. It waits for me to say Restore. */
    data class Confirm(val pending: PendingRestore) : BackupState

    data class Done(val summary: BackupSummary, val restored: Boolean) : BackupState

    /** [problem] null: Volti could not write or read the file, and another try may work. */
    data class Problem(val problem: BackupProblem?, val restoring: Boolean) : BackupState
}

/** A backup to a file that I choose, and a restore from one. The work outlives the screen: no backup stops early. */
class BackupViewModel(app: Application) : AndroidViewModel(app) {
    private val backups = Syncer.get(app).backups()
    private val resolver = app.contentResolver
    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    fun backUp(uri: Uri) = work(restoring = false, onProblem = { removeIfEmpty(uri) }) {
        // "wt": Volti writes over a file that I choose again, and does not add to it.
        val summary = backups.write { resolver.openOutputStream(uri, "wt") ?: throw IOException("No file to write to") }
        BackupState.Done(summary, restored = false)
    }

    fun read(uri: Uri) = work(restoring = true) {
        // Off the main thread: a cloud provider may fetch the file first. Opened and closed in one block, so the file
        // is closed also when the read stops before it starts.
        val pending = withContext(Dispatchers.IO) { resolver.openInputStream(uri)?.use { backups.read(it) } }
            ?: throw IOException("No file to read")
        BackupState.Confirm(pending)
    }

    /**
     * The backup failed before Volti wrote anything. Volti deletes the empty file that the picker made, so I do not
     * think it is a backup. A backup that I chose to write over is not empty, and stays.
     */
    private suspend fun removeIfEmpty(uri: Uri) = withContext(Dispatchers.IO) {
        try {
            val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
            }
            if (size == 0L) DocumentsContract.deleteDocument(resolver, uri)
        } catch (e: IOException) {
            Diagnostics.w("Can't remove the empty backup file", e)
        } catch (e: SecurityException) {
            Diagnostics.w("Can't remove the empty backup file", e)
        } catch (e: IllegalArgumentException) { // Not a document.
            Diagnostics.w("Can't remove the empty backup file", e)
        } catch (e: UnsupportedOperationException) { // A provider that cannot remove files.
            Diagnostics.w("Can't remove the empty backup file", e)
        } catch (e: IllegalStateException) { // The provider's own failure, across processes.
            Diagnostics.w("Can't remove the empty backup file", e)
        }
    }

    fun restore() {
        val pending = (_state.value as? BackupState.Confirm)?.pending ?: return
        work(restoring = true) { BackupState.Done(backups.restore(pending), restored = true) }
    }

    fun cancel() {
        (_state.value as? BackupState.Confirm)?.let { discard(it.pending) }
        _state.value = BackupState.Idle
    }

    /** Its copies go, off the main thread: they can be many PDFs. */
    private fun discard(pending: PendingRestore) {
        Writes.launch { withContext(Dispatchers.IO) { backups.discard(pending) } }
    }

    private var cleared = false

    /** Settings closed while the question was open, or before it came: the copies of its PDFs go. */
    override fun onCleared() {
        cleared = true
        cancel()
    }

    private fun work(restoring: Boolean, onProblem: suspend () -> Unit = {}, block: suspend () -> BackupState) {
        _state.value = BackupState.Working(restoring)
        Writes.launch {
            val result = try {
                block()
            } catch (e: BackupRejected) {
                Diagnostics.w(if (restoring) "Can't restore a backup" else "Can't back up", e)
                BackupState.Problem(e.problem, restoring)
            } catch (e: IOException) {
                Diagnostics.w(if (restoring) "Can't restore a backup" else "Can't back up", e)
                BackupState.Problem(null, restoring)
            } catch (e: SQLException) {
                Diagnostics.w("Can't restore a backup", e)
                BackupState.Problem(null, restoring)
            } catch (e: SecurityException) {
                Diagnostics.w("Can't reach the chosen file", e)
                BackupState.Problem(null, restoring)
            } catch (e: IllegalArgumentException) { // A file that the provider does not know (any more).
                Diagnostics.w("Can't reach the chosen file", e)
                BackupState.Problem(null, restoring)
            }
            if (cleared && result is BackupState.Confirm) discard(result.pending) else _state.value = result
            // After the problem shows: the clean-up may wait on a cloud provider.
            if (result is BackupState.Problem) onProblem()
        }
    }
}

/** The file name the picker offers: the day it was made, so a second backup does not take the first one's place. */
private fun backupFileName() = "Volti ${LocalDate.now()}.volti"

/** The Backup section: what it holds, its two buttons, and how the last one went. */
internal fun LazyListScope.backupItems(state: BackupState, onBackUp: () -> Unit, onRestore: () -> Unit) {
    item { SectionHeading(stringResource(R.string.backup)) }
    item {
        ListCard {
            Column(
                verticalArrangement = Arrangement.spacedBy(Space.s3),
                modifier = Modifier.padding(vertical = Space.s3),
            ) {
                Text(stringResource(R.string.backup_detail), color = MaterialTheme.colorScheme.onSurfaceVariant)
                val idle = state !is BackupState.Working
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                    SecondaryButton(onClick = onBackUp, enabled = idle) { Text(stringResource(R.string.back_up)) }
                    SecondaryButton(onClick = onRestore, enabled = idle) { Text(stringResource(R.string.restore)) }
                }
                backupLine(LocalResources.current, state, device())?.let { (text, problem) ->
                    val scheme = MaterialTheme.colorScheme
                    Text(text, color = if (problem) scheme.error else scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** What the Backup section's buttons do: each opens the system's picker, and what is picked goes to [backup]. */
class BackupActions(val backUp: () -> Unit, val restore: () -> Unit)

@Composable
internal fun rememberBackupActions(backup: BackupViewModel): BackupActions {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_TYPE)) { uri ->
        uri?.let(backup::backUp)
    }
    // Any file: a .volti file has no type of its own, and some providers call it anything. The read checks it.
    val open = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(backup::read) }
    return remember(save, open) { BackupActions({ save.launch(backupFileName()) }, { open.launch(arrayOf("*/*")) }) }
}

/** The question before a restore, once the file is read and checked. */
@Composable
internal fun RestoreQuestion(backup: BackupViewModel) {
    val state by backup.state.collectAsStateWithLifecycle()
    (state as? BackupState.Confirm)?.let { RestoreDialog(it.pending.summary, backup::restore, backup::cancel) }
}

private const val BACKUP_TYPE = "application/octet-stream"

/** Asked before a restore: what the backup holds, and that what is in both is taken from it. */
@Composable
private fun RestoreDialog(summary: BackupSummary, onRestore: () -> Unit, onDismiss: () -> Unit) {
    val res = LocalResources.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.restore_title)) },
        text = { Text(summaryText(res, R.string.restore_text, summary)) },
        confirmButton = { TextButton(onClick = onRestore) { Text(stringResource(R.string.restore)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** How the last backup or restore went, and whether that is a problem; null when there is nothing to say. */
private fun backupLine(res: Resources, state: BackupState, device: Device): Pair<String, Boolean>? = when (state) {
    BackupState.Idle, is BackupState.Confirm -> null

    is BackupState.Working -> res.getString(if (state.restoring) R.string.restoring else R.string.backing_up) to false

    is BackupState.Done ->
        summaryText(res, if (state.restored) R.string.restored else R.string.backed_up, state.summary) to false

    is BackupState.Problem -> res.getString(
        when (state.problem) {
            BackupProblem.NotABackup -> R.string.backup_not_volti

            BackupProblem.Newer -> R.string.backup_newer

            BackupProblem.TooLarge -> R.string.backup_too_large

            BackupProblem.NoSpace -> device.pick(
                R.string.backup_no_space_tablet,
                R.string.backup_no_space_phone,
                R.string.backup_no_space_device,
            )

            null -> if (state.restoring) R.string.couldnt_restore else R.string.couldnt_back_up
        },
    ) to true
}

private fun summaryText(res: Resources, sentence: Int, summary: BackupSummary) = res.getString(
    sentence,
    res.getQuantityString(R.plurals.backup_ensembles, summary.ensembles, count(res, summary.ensembles)),
    res.getQuantityString(R.plurals.backup_marks, summary.marks, count(res, summary.marks)),
    res.getQuantityString(R.plurals.backup_setlists, summary.setlists, count(res, summary.setlists)),
)
