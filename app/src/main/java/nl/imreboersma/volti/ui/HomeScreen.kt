package nl.imreboersma.volti.ui

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.FolderStore
import nl.imreboersma.volti.data.WALK_LIMIT
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.folderName
import nl.imreboersma.volti.data.pdfsIn
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.shownColour
import nl.imreboersma.volti.drive.ImportProgress
import nl.imreboersma.volti.drive.ImportStep
import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.components.EnsembleBadge
import nl.imreboersma.volti.ui.components.ListItemRow
import nl.imreboersma.volti.ui.components.MyPartsBadge
import nl.imreboersma.volti.ui.components.NAME_LINES
import nl.imreboersma.volti.ui.components.PrimaryButton
import nl.imreboersma.volti.ui.components.SecondaryButton
import nl.imreboersma.volti.ui.components.SectionHeading
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.StatusLabel
import nl.imreboersma.volti.ui.components.StatusLine
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.cardRow
import nl.imreboersma.volti.ui.theme.MaxContentWidth

/** The local folder as the home screen shows it. */
sealed interface LocalFolder {
    data object None : LocalFolder

    /** [name]: null when it can't be read. */
    data class Chosen(val name: String?) : LocalFolder
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val syncer = Syncer.get(app)
    private val dao = VoltiDatabase.get(app).ensembles()

    val ensembles: StateFlow<List<Ensemble>?> =
        dao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Per ensemble id, how many files are new since I last looked. */
    val newFiles: StateFlow<Map<Long, Int>> = dao.newFiles().map { list ->
        list.associate { it.ensembleId to it.count }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val syncStates: StateFlow<Map<Long, SyncState>> = syncer.states
    val consent: StateFlow<PendingIntent?> = syncer.consent

    /** The library shows: sync every ensemble, skipping those synced a minute ago unless [force]d (pulled). */
    fun syncAll(force: Boolean = false) {
        shown = true
        viewModelScope.launch {
            val ids = dao.all().first().map { it.id }
            if (shown) syncer.sync(ids, owner = this@HomeViewModel, force = force) // Not if I left meanwhile.
        }
    }

    private var shown = false

    fun left() {
        shown = false
        syncer.stop(owner = this)
    }

    fun consented(data: Intent?) = syncer.consented(data)

    private val folders = FolderStore(app)

    /**
     * The folder Volti read in place before milestone 6, by name, while it still holds it: offered once, to import.
     * [LocalFolder.None] once it is imported or let go.
     */
    @Suppress("TooGenericExceptionCaught") // Another app's folder can fail in any way.
    val localFolder: StateFlow<LocalFolder?> = folders.folder
        .map { uri ->
            if (uri == null) {
                LocalFolder.None
            } else {
                // A folder that can't be read any more (deleted, card removed) still shows, by a plain name: the
                // import says what's wrong. Providers throw all sorts for that; none may stop the app.
                val name = try {
                    withContext(Dispatchers.IO) { folderName(app.contentResolver, uri) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("Volti", "Can't read the folder's name", e)
                    null
                }
                LocalFolder.Chosen(name)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _copying = MutableStateFlow<ImportProgress?>(null)

    /** How far copying the old folder in is ("Copying 12 of 300…"; a total of 0 while still counting); null when it isn't. */
    val copying: StateFlow<ImportProgress?> = _copying.asStateFlow()

    private val _copied = MutableStateFlow<String?>(null)

    /**
     * The old folder, copied in as this batch: the screen goes on to pick its ensemble. A state, not a callback, so
     * it waits for the screen when I left it during the copy.
     */
    val copied: StateFlow<String?> = _copied.asStateFlow()

    private val _folderProblem = MutableStateFlow<OldFolderProblem?>(null)

    /** Why the old folder couldn't be copied in. The offer stays. */
    val folderProblem: StateFlow<OldFolderProblem?> = _folderProblem.asStateFlow()

    /**
     * Copies the old folder in, its subfolders as folders. It is let go only once its batch is imported: until then,
     * cancelled or failed, the offer stays.
     */
    @Suppress("TooGenericExceptionCaught") // Another app's folder can fail in any way.
    fun importOldFolder() {
        if (_copying.value != null) return
        viewModelScope.launch {
            val tree = folders.folder.first() ?: return@launch
            _copying.value = ImportProgress(ImportStep.Copying, 0, 0)
            _folderProblem.value = null
            try {
                val found = withContext(Dispatchers.IO) { pdfsIn(getApplication<Application>().contentResolver, tree) }
                _folderProblem.value = when {
                    !found.complete -> OldFolderProblem.TooLarge

                    // Imported, the folder would go with the PDFs in what couldn't be read: it stays, for another try.
                    found.unreadable > 0 -> OldFolderProblem.PartlyUnreadable

                    found.uris.isEmpty() -> OldFolderProblem.NoPdfs

                    else -> null
                }
                if (_folderProblem.value == null) {
                    _copied.value = syncer.imports.receive(
                        found.uris,
                        found.folders,
                        oldFolder = true,
                    ) { done, total ->
                        _copying.value = ImportProgress(ImportStep.Copying, done, total)
                    }.await().batch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Volti", "Can't read the old folder", e)
                _folderProblem.value = OldFolderProblem.Unreadable
            } finally {
                _copying.value = null
            }
        }
    }

    /** The screen went on with [copied]. */
    fun wentOn() {
        _copied.value = null
    }

    /** I don't want the old folder in Volti: let go also when I leave right after, and a full device is no crash. */
    fun letGoOldFolder() {
        Writes.launch { folders.forget() }
    }
}

/** Why the old folder couldn't be copied in: more than [WALK_LIMIT] entries, no PDFs, or it can't be read any more. */
enum class OldFolderProblem { TooLarge, NoPdfs, Unreadable, PartlyUnreadable }

/**
 * Where the app opens: my ensembles, then what is on the tablet itself; settings one tap away. Back here leaves the
 * app, so there is no back button.
 */
@Composable
fun HomeScreen(
    onOpenEnsemble: (Long) -> Unit,
    onAddEnsemble: () -> Unit,
    onImportOldFolder: (batch: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenParts: (search: Boolean) -> Unit,
    setlists: @Composable ColumnScope.(anyEnsemble: Boolean) -> Unit = {},
    viewModel: HomeViewModel = viewModel(),
) {
    val ensembles by viewModel.ensembles.collectAsStateWithLifecycle()
    val local by viewModel.localFolder.collectAsStateWithLifecycle()
    val copying by viewModel.copying.collectAsStateWithLifecycle()
    val copied by viewModel.copied.collectAsStateWithLifecycle()
    val folderProblem by viewModel.folderProblem.collectAsStateWithLifecycle()
    LaunchedEffect(copied) {
        copied?.let {
            onImportOldFolder(it)
            viewModel.wentOn()
        }
    }
    val newFiles by viewModel.newFiles.collectAsStateWithLifecycle()
    val syncStates by viewModel.syncStates.collectAsStateWithLifecycle()
    val needsConsent by viewModel.consent.collectAsStateWithLifecycle()
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.consented(it.data)
    }
    // Tells Android when the home screen is really there: logged as "Fully drawn" at cold start.
    ReportDrawnWhen { ensembles != null && local != null }
    // Syncs every ensemble while the library shows, and only then.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.syncAll() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.left() }
    // Only while Google Drive is asked what changed: the downloads after that show on the ensembles, not here.
    val syncing = syncStates.values.any { it is SyncState.Listing }

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        PullToCheckDrive(
            syncing,
            onCheck = { viewModel.syncAll(force = true) },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(Space.s4)) {
                item { HomeHeader(onOpenParts, onOpenSettings) }
                // Setlists are their own thing, above the ensembles their parts come from; from setlist/, given room here.
                // Also with no ensemble left (setlists outlive them); without either, there is nothing to show yet.
                item(
                    key = "setlists",
                ) { Column(modifier = Modifier.padding(top = Space.s6)) { setlists(!ensembles.isNullOrEmpty()) } }
                item { SectionHeading(stringResource(R.string.ensembles)) }
                needsConsent?.let { intent ->
                    item { DriveSignedOut { consent.launch(IntentSenderRequest.Builder(intent).build()) } }
                }
                ensembleItems(
                    ensembles.orEmpty(),
                    newFiles,
                    syncStates,
                    onOpenParts = { onOpenParts(false) },
                    onOpenEnsemble = onOpenEnsemble,
                    onAddEnsemble = onAddEnsemble,
                )
                // The folder Volti read in place before every PDF became an ensemble's: once, the offer to import it.
                (local as? LocalFolder.Chosen)?.let { folder ->
                    oldFolderItems(
                        folder,
                        folderProblem,
                        copying,
                        onImport = viewModel::importOldFolder,
                        onLetGo = viewModel::letGoOldFolder,
                    )
                }
            }
        }
    }
}

/** Pulled down, or asked by an action, the library checks Google Drive now; [syncing] while Drive is asked. */
@Composable
private fun PullToCheckDrive(
    syncing: Boolean,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val checkNow = stringResource(R.string.check_drive_now)
    PullToRefreshBox(
        isRefreshing = syncing,
        onRefresh = onCheck,
        // Pulling is a gesture: for TalkBack, a switch or a keyboard, the same as an action.
        modifier = modifier.semantics {
            customActions = listOf(
                CustomAccessibilityAction(checkNow) {
                    onCheck()
                    true
                },
            )
        },
        content = content,
    )
}

/** Google Drive wants me to sign in again before it syncs; one tap to do so. */
@Composable
private fun DriveSignedOut(onSignIn: () -> Unit) {
    StatusLine(
        stringResource(R.string.drive_signed_out),
        action = stringResource(R.string.sign_in_to_drive),
    ) {
        onSignIn()
    }
}

/** My parts from all my ensembles, each ensemble with what is new and when it synced, and adding one. */
private fun LazyListScope.ensembleItems(
    ensembles: List<Ensemble>,
    newFiles: Map<Long, Int>,
    syncStates: Map<Long, SyncState>,
    onOpenParts: () -> Unit,
    onOpenEnsemble: (Long) -> Unit,
    onAddEnsemble: () -> Unit,
) {
    // My parts from every ensemble in one list, above the ensembles they come from.
    if (ensembles.isNotEmpty()) {
        item(key = "parts") {
            Column(Modifier.cardRow(first = true, last = false)) {
                ListItemRow(
                    stringResource(R.string.your_parts),
                    onClick = onOpenParts,
                    subtitle = stringResource(R.string.from_every_ensemble),
                    leading = { MyPartsBadge() },
                )
                HorizontalDivider()
            }
        }
    }
    itemsIndexed(ensembles, key = { _, item -> item.id }) { i, ensemble ->
        Column(Modifier.cardRow(first = false, last = i == ensembles.lastIndex)) {
            EnsembleRow(
                ensemble,
                new = newFiles[ensemble.id] ?: 0,
                syncState = syncStates[ensemble.id] ?: SyncState.Idle,
                onOpen = { onOpenEnsemble(ensemble.id) },
            )
            if (i < ensembles.lastIndex) HorizontalDivider()
        }
    }
    item {
        SecondaryButton(onClick = onAddEnsemble, modifier = Modifier.padding(top = Space.s3)) {
            Text(stringResource(R.string.add_an_ensemble))
        }
    }
}

/** What is on this device itself: the old [folder], under a heading that names the device. */
private fun LazyListScope.oldFolderItems(
    folder: LocalFolder.Chosen,
    folderProblem: OldFolderProblem?,
    copying: ImportProgress?,
    onImport: () -> Unit,
    onLetGo: () -> Unit,
) {
    item {
        SectionHeading(
            stringResource(
                device().pick(R.string.on_this_tablet, R.string.on_this_phone, R.string.on_this_device),
            ),
        )
    }
    item { OldFolderOffer(folder, folderProblem, copying, onImport, onLetGo) }
}

/** The library's title, with the search through every part and the way to settings beside it. */
@Composable
private fun HomeHeader(onOpenParts: (search: Boolean) -> Unit, onOpenSettings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.library),
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.weight(1f),
        )
        // Through every part in every ensemble: the search an ensemble has, for all of them.
        // Only the icon: with two labelled buttons the title runs out of room on a phone, in Dutch, at large text.
        IconButton(onClick = { onOpenParts(true) }, modifier = Modifier.padding(end = Space.s2)) {
            Icon(VoltiIcons.Search, contentDescription = stringResource(R.string.search))
        }
        SecondaryButton(onClick = onOpenSettings) { Text(stringResource(R.string.settings)) }
    }
}

/** One of my ensembles: what I play in it, when it last synced, and how many files are [new] since I looked. */
@Composable
private fun EnsembleRow(ensemble: Ensemble, new: Int, syncState: SyncState, onOpen: () -> Unit) {
    val res = LocalResources.current
    ListItemRow(
        ensemble.name,
        onClick = onOpen,
        subtitle = ensemble.instrument,
        leading = { EnsembleBadge(ensemble.name, ensemble.shownColour) },
        detail = if (ensemble.folderId == null) {
            stringResource(R.string.imported_parts_only)
        } else {
            syncText(
                res,
                syncState,
                ensemble.lastSynced,
                System.currentTimeMillis(),
            )
        },
        trailing = if (new > 0) {
            (
                {
                    StatusLabel(
                        pluralStringResource(R.plurals.new_parts, new, count(res, new)),
                    )
                }
                )
        } else {
            null
        },
    )
}

/** The old [folder], offered once to import or let go; while it copies, how far it is, and if it failed, why. */
@Composable
private fun OldFolderOffer(
    folder: LocalFolder.Chosen,
    folderProblem: OldFolderProblem?,
    copying: ImportProgress?,
    onImport: () -> Unit,
    onLetGo: () -> Unit,
) {
    val res = LocalResources.current
    Column(
        verticalArrangement = Arrangement.spacedBy(Space.s2),
        modifier = Modifier.widthIn(max = MaxContentWidth).padding(vertical = Space.s3),
    ) {
        Text(
            folder.name ?: stringResource(R.string.folder),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = NAME_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        Text(stringResource(R.string.old_folder_text))
        folderProblem?.let {
            val text = when (it) {
                OldFolderProblem.TooLarge -> stringResource(
                    R.string.old_folder_too_large,
                    count(res, WALK_LIMIT),
                    stringResource(R.string.import_button),
                    stringResource(R.string.import_folder_menu),
                )

                OldFolderProblem.NoPdfs -> stringResource(R.string.old_folder_no_pdfs)

                OldFolderProblem.Unreadable -> stringResource(R.string.old_folder_unreadable)

                OldFolderProblem.PartlyUnreadable -> stringResource(
                    R.string.old_folder_partly_unreadable,
                    stringResource(R.string.import_button),
                    stringResource(R.string.import_folder_menu),
                )
            }
            Text(text, color = MaterialTheme.colorScheme.error)
        }
        val progress = copying
        if (progress != null) {
            Text(
                importProgressText(res, progress),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                PrimaryButton(
                    onClick = onImport,
                ) { Text(stringResource(R.string.import_it)) }
                TextButton(
                    onClick = onLetGo,
                ) { Text(stringResource(R.string.remove)) }
            }
        }
    }
}
