package nl.imreboersma.volti.ui

import android.app.PendingIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.EnsembleRow
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.WALK_LIMIT
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.drive.DriveProblem
import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.ui.components.AppBackButton
import nl.imreboersma.volti.ui.components.CheckRow
import nl.imreboersma.volti.ui.components.FolderRow
import nl.imreboersma.volti.ui.components.MineOrAllChips
import nl.imreboersma.volti.ui.components.NAME_LINES
import nl.imreboersma.volti.ui.components.PartRow
import nl.imreboersma.volti.ui.components.PrimaryButton
import nl.imreboersma.volti.ui.components.SearchField
import nl.imreboersma.volti.ui.components.SecondaryButton
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.StatusLine
import nl.imreboersma.volti.ui.components.UpRow
import nl.imreboersma.volti.ui.components.cardRow
import nl.imreboersma.volti.ui.components.downloadOf
import nl.imreboersma.volti.ui.components.fieldColors
import nl.imreboersma.volti.ui.components.oneLine
import nl.imreboersma.volti.ui.theme.MaxContentWidth

/** A form to add an ensemble from a shared folder's link. */
@Composable
fun AddEnsembleScreen(onAdded: (Long) -> Unit, onBack: () -> Unit, viewModel: EnsemblesViewModel = viewModel()) {
    val error by viewModel.error.collectAsStateWithLifecycle()
    var link by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var instrument by rememberSaveable { mutableStateOf("") }

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(Space.s2),
            modifier = Modifier
                .widthIn(max = MaxContentWidth)
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .padding(Space.s4),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppBackButton(onBack, stringResource(R.string.back_to_library))
                Text(stringResource(R.string.add_an_ensemble), style = MaterialTheme.typography.headlineLarge)
            }
            OutlinedTextField(
                colors = fieldColors(),
                value = link,
                onValueChange = { link = it.oneLine() },
                label = { Text(stringResource(R.string.add_ensemble_link)) },
                singleLine = true,
                // Enter moves to the next field, and on the last field it adds. A keyboard on the stand also works.
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().padding(top = Space.s4),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                OutlinedTextField(
                    colors = fieldColors(),
                    value = name,
                    onValueChange = { name = it.oneLine() },
                    label = { Text(stringResource(R.string.ensemble_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    colors = fieldColors(),
                    value = instrument,
                    onValueChange = { instrument = it.oneLine() },
                    label = { Text(stringResource(R.string.instrument_example)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { viewModel.add(link, name, instrument, onAdded) }),
                    modifier = Modifier.weight(1f),
                )
            }
            error?.let { AddError(it) }
            PrimaryButton(
                onClick = { viewModel.add(link, name, instrument, onAdded) },
            ) { Text(stringResource(R.string.add)) }
        }
    }
}

/** Why the ensemble was not added, below the fields. */
@Composable
private fun AddError(problem: AddProblem) {
    val text = when (problem) {
        AddProblem.NotALink -> R.string.add_not_a_link
        AddProblem.NoName -> R.string.add_no_name
        AddProblem.NoInstrument -> R.string.add_no_instrument
        AddProblem.AlreadyAdded -> R.string.add_already
        AddProblem.Full -> device().pick(R.string.add_full_tablet, R.string.add_full_phone, R.string.add_full_device)
        AddProblem.Unwritable -> R.string.add_unwritable
    }
    Text(stringResource(text), color = MaterialTheme.colorScheme.error)
}

/**
 * One ensemble, which I browse as the library. Its Drive folders show as folders, and the search covers all of it.
 * The files are the files on the tablet. The sync with Drive runs above them while this screen shows. [setlists] gets
 * space above the scores, or next to them on a wide screen. It gets no space while I search.
 */
@Composable
fun EnsembleScreen(
    onOpenScore: (ToOpen) -> Unit,
    setlists: @Composable ColumnScope.() -> Unit = {},
    onBack: () -> Unit,
    viewModel: EnsembleViewModel = viewModel(),
) {
    val path by viewModel.path.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val view by viewModel.rows.collectAsStateWithLifecycle()
    var choosingImport by rememberSaveable { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) } // The file id. It stays across a rotation.
    var renaming by rememberSaveable { mutableStateOf<String?>(null) } // The file id.
    // Into the folder I am in. From my parts or a search, into the top of the ensemble.
    val into = if (view is EnsembleView.Folder) path else emptyList()
    val pickers = rememberImportPickers(viewModel, into)
    // The suggestions as they were when I tapped Review. A sync can change the list meanwhile, and I decide only what
    // I saw. A suggestion that arrives during the review waits for the next review.
    var reviewing by rememberSaveable { mutableStateOf<List<String>?>(null) }
    // Syncs while this screen shows, and only then. The consent screen also stops it. When I return, it syncs again.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.sync() }
    LeftEffect { viewModel.left() }
    OpenWhenReady(viewModel.opener, onOpenScore)

    val (active, inFolder) = ensembleBack(viewModel, path, query, view)

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .padding(Space.s4),
        ) {
            EnsembleHeader(
                viewModel,
                inFolder = inFolder,
                active = active,
                choosingImport = choosingImport,
                onChoosingImport = { choosingImport = it },
                onPickPdfs = pickers.pdfs,
                onPickFolder = pickers.folder,
                onBack = onBack,
            )
            SyncStatus(viewModel)
            // Everything about the scores: the search, the chips and the list. The setlists are next to it or above it.
            // [top] goes first in the list and moves out of view with it (the setlists, in a narrow window).
            val scores: @Composable ColumnScope.(top: (@Composable ColumnScope.() -> Unit)?) -> Unit = { top ->
                Scores(
                    viewModel,
                    top,
                    into,
                    onSearching = { searching = it },
                    onRenaming = { renaming = it },
                    onDeleting = { deleting = it },
                    onReviewing = { reviewing = it },
                )
            }
            ScoresBesideSetlists(query, searching, setlists, scores)
            // Here and not in the scores. The scores move when the tablet turns, and a dialogue there would forget what
            // I ticked or typed.
            val files by viewModel.files.collectAsStateWithLifecycle()
            FileDialogs(viewModel, files, renaming, { renaming = it }, deleting, { deleting = it })
            Review(viewModel, files, reviewing) { reviewing = it }
        }
    }
}

/**
 * Back clears the search first. Then it goes up one folder, then it returns to the library. The button does the same.
 * This applies only while this is the active screen, because on the way into the reader, back must close the score.
 * Gives whether this is the active screen, and whether I am in a folder.
 */
@Composable
private fun ensembleBack(
    viewModel: EnsembleViewModel,
    path: List<String>,
    query: String,
    view: EnsembleView?,
): Pair<Boolean, Boolean> {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    // Up one folder only while I browse folders. My parts and the search results are not in a folder.
    val inFolder = path.isNotEmpty() && view is EnsembleView.Folder
    BackHandler(enabled = active && inFolder) { viewModel.browse.up() }
    BackHandler(enabled = active && query.isNotEmpty()) { viewModel.browse.setQuery("") }
    return active to inFolder
}

/** Back, the ensemble's name with my instrument and the folder I am in, and Import. */
@Composable
private fun EnsembleHeader(
    viewModel: EnsembleViewModel,
    inFolder: Boolean,
    active: Boolean,
    choosingImport: Boolean,
    onChoosingImport: (Boolean) -> Unit,
    onPickPdfs: () -> Unit,
    onPickFolder: () -> Unit,
    onBack: () -> Unit,
) {
    val ensemble by viewModel.ensemble.collectAsStateWithLifecycle()
    val path by viewModel.path.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val view by viewModel.rows.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val reading by viewModel.reading.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppBackButton(
            onBack = {
                when {
                    !active -> Unit
                    query.isNotEmpty() -> viewModel.browse.setQuery("")
                    inFolder -> viewModel.browse.up()
                    else -> onBack()
                }
            },
            description = when {
                query.isNotEmpty() -> stringResource(R.string.clear_the_search)
                inFolder -> stringResource(R.string.up_a_folder)
                else -> stringResource(R.string.back_to_library)
            },
        )
        EnsembleTitle(
            ensemble,
            where = listOfNotNull(ensemble?.instrument) + if (view is EnsembleView.Folder) path else emptyList(),
            onCheck = { viewModel.sync(force = true) },
            modifier = Modifier.weight(1f),
        )
        Box {
            SecondaryButton(
                onClick = { onChoosingImport(true) },
                enabled = importing == null && !reading,
            ) { Text(stringResource(R.string.import_button)) }
            DropdownMenu(expanded = choosingImport, onDismissRequest = { onChoosingImport(false) }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.import_pdfs_menu)) }, onClick = {
                    onChoosingImport(false)
                    onPickPdfs()
                })
                // Its subfolders also become folders.
                DropdownMenuItem(text = { Text(stringResource(R.string.import_folder_menu)) }, onClick = {
                    onChoosingImport(false)
                    onPickFolder()
                })
            }
        }
    }
}

/** How old the copy here is and how the sync with Drive goes, with the way to sign in or try again. */
@Composable
private fun SyncStatus(viewModel: EnsembleViewModel) {
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.consented(it.data)
    }
    val ensemble by viewModel.ensemble.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val needsConsent by viewModel.consent.collectAsStateWithLifecycle()
    // Only imports. There is nothing to sync.
    if (ensemble?.folderId != null) {
        // Signed out. The line still says how old the copy here is.
        val text = syncText(
            LocalResources.current,
            if (needsConsent != null) SyncState.Failed(DriveProblem.SignedOut) else sync,
            ensemble?.lastSynced,
            minuteClock(ensemble?.lastSynced),
        )
        val signIn = needsConsent
        when {
            signIn != null -> StatusLine(
                text,
                Modifier.padding(vertical = Space.s4),
                stringResource(R.string.sign_in_to_drive),
            ) {
                consent.launch(IntentSenderRequest.Builder(signIn).build())
            }

            sync is SyncState.Failed -> StatusLine(
                text,
                Modifier.widthIn(max = MaxContentWidth).padding(vertical = Space.s4),
                stringResource(R.string.try_again),
                filled = false,
            ) {
                viewModel.sync(force = true)
            }

            else -> StatusLine(text, Modifier.widthIn(max = MaxContentWidth).padding(vertical = Space.s4))
        }
    }
}

/**
 * An expanded window (the tablet in landscape), by its width class and never by the device, puts the setlists in a
 * narrow pane next to the scores. Else they are the top of the list of scores, and move out of view with it.
 */
@Composable
private fun ScoresBesideSetlists(
    query: String,
    searching: Boolean,
    setlists: @Composable ColumnScope.() -> Unit,
    scores: @Composable ColumnScope.(top: (@Composable ColumnScope.() -> Unit)?) -> Unit,
) {
    val window = LocalWindowInfo.current.containerSize
    val expanded = with(LocalDensity.current) { window.width.toDp() } >= EXPANDED_WIDTH
    // The scores are in the same place in both. What they keep (the list position, an open menu) stays when the
    // tablet turns.
    Row(modifier = Modifier.fillMaxSize()) {
        // Not while I search. A search shows only what it found.
        if (expanded && query.isBlank()) {
            Column(
                modifier = Modifier.width(
                    SETLISTS_WIDTH,
                ).padding(end = Space.s6).verticalScroll(rememberScrollState()),
            ) {
                setlists()
            }
        }
        // Narrow: not while I search, and not while the search field has the keyboard. The results need the space.
        Column(modifier = Modifier.weight(1f)) {
            scores(setlists.takeIf { !expanded && query.isBlank() && !searching })
        }
    }
}

/**
 * The search, what an import says, the chips and suggestions, and the list. [top] goes first in
 * the list and moves out of view with it.
 */
@Composable
private fun Scores(
    viewModel: EnsembleViewModel,
    top: (@Composable ColumnScope.() -> Unit)?,
    into: List<String>,
    onSearching: (Boolean) -> Unit,
    onRenaming: (String?) -> Unit,
    onDeleting: (String?) -> Unit,
    onReviewing: (List<String>?) -> Unit,
) {
    val files by viewModel.files.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    if (!files.isNullOrEmpty()) {
        SearchField(
            query,
            viewModel.browse::setQuery,
            stringResource(R.string.search_ensemble),
            Modifier.padding(bottom = Space.s2).onFocusChanged { onSearching(it.isFocused) },
        )
    }
    SharedToImport(viewModel, into)
    ImportStatus(viewModel)
    MineAndSuggestions(viewModel, files, query, onReviewing)
    ScoresList(viewModel, top, onRenaming, onDeleting)
}

/** The ensemble's name, with what I play and the folder I am in below it ([where]). */
@Composable
private fun EnsembleTitle(ensemble: Ensemble?, where: List<String>, onCheck: () -> Unit, modifier: Modifier) {
    Column(modifier = modifier) {
        Text(
            ensemble?.name.orEmpty(),
            style = MaterialTheme.typography.headlineLarge,
            maxLines = NAME_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.checkDriveNow(inDrive = ensemble?.folderId != null, onCheck = onCheck),
        )
        Text(
            where.joinToString(" / "),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // Cut from the front, because the folder I am in is the end of the path.
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
        )
    }
}

/** PDFs that another app shared. They wait until I say that they go in the folder I am in. */
@Composable
private fun SharedToImport(viewModel: EnsembleViewModel, into: List<String>) {
    val ensemble by viewModel.ensemble.collectAsStateWithLifecycle()
    val placing by viewModel.placing.collectAsStateWithLifecycle()
    val shared = placing?.incoming.orEmpty()
    if (shared.isNotEmpty()) {
        // Shared from another app. I go to the folder where it belongs, then I say so.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s2),
            modifier = Modifier.widthIn(max = MaxContentWidth).padding(bottom = Space.s2),
        ) {
            val where = if (into.isEmpty()) ensemble?.name.orEmpty() else into.joinToString(" / ")
            Text(
                pluralStringResource(
                    R.plurals.shared_to_import,
                    shared.size,
                    count(LocalResources.current, shared.size),
                    where,
                ),
                modifier = Modifier.weight(1f, fill = false),
                maxLines = NAME_LINES + 1, // The sentence around the folder's name.
                overflow = TextOverflow.Ellipsis,
            )
            PrimaryButton(onClick = { viewModel.imports.place(into) }) { Text(stringResource(R.string.import_here)) }
            TextButton(onClick = viewModel.imports::dontPlace) { Text(stringResource(R.string.cancel)) }
        }
    }
}

/** How far an import is, why a folder gave nothing, and which PDFs were not imported. */
@Composable
private fun ImportStatus(viewModel: EnsembleViewModel) {
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val reading by viewModel.reading.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val notImported by viewModel.notImported.collectAsStateWithLifecycle()
    val res = LocalResources.current
    val progress = importing?.let {
        importProgressText(
            res,
            it,
        )
    } ?: stringResource(R.string.reading_folder).takeIf { reading }
    progress?.let {
        Text(
            it,
            modifier = Modifier.widthIn(max = MaxContentWidth).padding(bottom = Space.s2),
        )
    }
    message?.let {
        val text = when (it) {
            EnsembleMessage.FolderUnreadable -> stringResource(R.string.file_unreadable_folder)

            EnsembleMessage.FolderPartlyUnreadable -> stringResource(R.string.folder_partly_unreadable)

            EnsembleMessage.FolderTooLarge -> stringResource(
                R.string.folder_too_large,
                count(res, WALK_LIMIT),
            )

            EnsembleMessage.NoPdfs -> stringResource(R.string.folder_no_pdfs)
        }
        Text(
            text,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.widthIn(max = MaxContentWidth).padding(bottom = Space.s2),
        )
    }
    if (notImported.isNotEmpty()) {
        Text(
            notImportedText(res, notImported, device()),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.widthIn(max = MaxContentWidth).padding(bottom = Space.s2),
        )
    }
}

/** Whether picked PDFs replace imported ones, and the rename or delete of a file. Each shows while I am asked. */
@Composable
private fun FileDialogs(
    viewModel: EnsembleViewModel,
    files: List<EnsembleFile>?,
    renaming: String?,
    onRenaming: (String?) -> Unit,
    deleting: String?,
    onDeleting: (String?) -> Unit,
) {
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    pending?.let {
        ImportReplaces(
            it.replacing,
            onReplace = { viewModel.imports.confirmImport(true) },
            onKeep = { viewModel.imports.confirmImport(false) },
            onCancel = viewModel.imports::cancelImport,
        )
    }
    renaming?.let { fileId ->
        // The file as it is now, because a sync can rename it in Drive meanwhile. Only when the list is in. When I
        // return after the process ended, the list still loads, and the dialogue (with what I typed) must wait for it.
        files?.let { list ->
            val file = list.firstOrNull { it.fileId == fileId }
            if (file == null) {
                LaunchedEffect(fileId) { onRenaming(null) } // Gone meanwhile.
            } else {
                RenameFile(file, viewModel.names, onSave = { name, parts ->
                    viewModel.rename(file, name, parts)
                    onRenaming(null)
                }, onCancel = { onRenaming(null) })
            }
        }
    }
    deleting?.let { fileId ->
        files?.let { list ->
            val file = list.firstOrNull { it.fileId == fileId }
            if (file == null) {
                LaunchedEffect(fileId) { onDeleting(null) } // Gone meanwhile.
            } else {
                DeleteImported(file, onDelete = {
                    viewModel.delete(file)
                    onDeleting(null)
                }, onCancel = { onDeleting(null) })
            }
        }
    }
}

/** My parts or all of them, and the parts suggested as mine. */
@Composable
private fun MineAndSuggestions(
    viewModel: EnsembleViewModel,
    files: List<EnsembleFile>?,
    query: String,
    onReviewing: (List<String>?) -> Unit,
) {
    val ensemble by viewModel.ensemble.collectAsStateWithLifecycle()
    val showAll by viewModel.showAll.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val anyMine = files.orEmpty().any { it.mine }
    if (anyMine && query.isBlank()) {
        MineOrAllChips(showAll, viewModel.browse::showAll, Modifier.padding(bottom = Space.s2))
    }
    if (suggestions.isNotEmpty()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s4),
            modifier = Modifier.widthIn(max = MaxContentWidth).padding(bottom = Space.s2),
        ) {
            val count = suggestions.size
            Text(
                pluralStringResource(
                    R.plurals.suggestions,
                    count,
                    count(LocalResources.current, count),
                    ensemble?.instrument.orEmpty(),
                ),
                modifier = Modifier.weight(1f, fill = false),
            )
            PrimaryButton(
                onClick = { onReviewing(suggestions.map { it.fileId }) },
            ) { Text(stringResource(R.string.review)) }
        }
    }
}

/** The review of the suggestions for which I tapped Review. */
@Composable
private fun Review(
    viewModel: EnsembleViewModel,
    files: List<EnsembleFile>?,
    reviewing: List<String>?,
    onReviewing: (List<String>?) -> Unit,
) {
    // Only when the list is in. When I return after the process ended, the list still loads, and the review waits.
    val list = files ?: return
    reviewing?.let { ids ->
        val byId = list.associateBy { it.fileId }
        val shown = ids.mapNotNull { byId[it] }
        if (shown.isEmpty()) {
            LaunchedEffect(ids) { onReviewing(null) } // Gone meanwhile. There is nothing left to decide.
        } else {
            ReviewSuggestions(
                shown,
                onDone = { chosen ->
                    viewModel.decide(shown, chosen)
                    onReviewing(null)
                },
                onCancel = { onReviewing(null) },
            )
        }
    }
}

/** The folder, my parts or what a search found. I pull it down to check Drive now. */
@Composable
private fun ScoresList(
    viewModel: EnsembleViewModel,
    top: (@Composable ColumnScope.() -> Unit)?,
    onRename: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val ensemble by viewModel.ensemble.collectAsStateWithLifecycle()
    val view by viewModel.rows.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val since by viewModel.since.collectAsStateWithLifecycle()
    val downloading by viewModel.downloading.collectAsStateWithLifecycle()
    val openProblem by viewModel.openProblem.collectAsStateWithLifecycle()
    val res = LocalResources.current
    val open = viewModel::open
    val isNew = { file: EnsembleFile -> file.addedAt != null && file.addedAt > since }
    val foldersOf = { file: EnsembleFile -> file.folders.takeIf { it.isNotEmpty() }?.joinToString(" / ") }
    val format = rememberNameFormat() ?: NameFormat.COMPOSER_TITLE_PART
    val rowFor = @Composable { file: EnsembleFile, folders: String? ->
        PartRow(
            file,
            isNew(file),
            folders,
            download = downloadOf(file.fileId, sync, downloading),
            problem = openProblem?.takeIf { it.isFor(file) }?.let { fileProblemText(res, it.problem) },
            onOpen = open,
            onMine = { viewModel.setMine(file, it) },
            onRename = { onRename(file.fileId) },
            onDelete = { onDelete(file.fileId) },
            format = format,
        )
    }
    // Pulled: sync now, also if it synced a moment ago. The title gives the same action.
    PullToRefreshBox(
        // Only while Volti asks Google Drive what changed. The downloads after that show on the sheets.
        isRefreshing = sync is SyncState.Listing,
        onRefresh = { viewModel.sync(force = true) },
        modifier = Modifier.fillMaxSize(),
    ) {
        when (val v = view) {
            null -> Unit

            is EnsembleView.Folder -> FolderList(viewModel, v.rows, top, file = { rowFor(it, null) })

            is EnsembleView.Found ->
                if (v.files.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.nothing_found, query))
                    }
                } else {
                    FoundList(v.files, file = { rowFor(it, foldersOf(it)) })
                }

            is EnsembleView.Mine -> FoundList(v.files, top = top, file = { rowFor(it, foldersOf(it)) })
        }
    }
}

/** The folder I am in: the way up and its rows, or what to do while it is empty. */
@Composable
private fun FolderList(
    viewModel: EnsembleViewModel,
    rows: List<EnsembleRow>,
    top: (@Composable ColumnScope.() -> Unit)?,
    file: @Composable (EnsembleFile) -> Unit,
) {
    val ensemble by viewModel.ensemble.collectAsStateWithLifecycle()
    val path by viewModel.path.collectAsStateWithLifecycle()
    if (rows.isEmpty()) {
        // Before the first sync adds anything, or a folder without PDFs.
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(
                rememberScrollState(),
            ),
        ) {
            top?.invoke(this)
            Text(
                if (ensemble?.folderId == null) {
                    stringResource(
                        device().pick(
                            R.string.no_pdfs_import_tablet,
                            R.string.no_pdfs_import_phone,
                            R.string.no_pdfs_import_device,
                        ),
                    )
                } else {
                    stringResource(R.string.no_parts_here)
                },
                modifier = Modifier.padding(vertical = Space.s6),
            )
        }
    } else {
        // Inside a folder, the way up first: to the folder above, or the ensemble's top.
        val up = if (path.isEmpty()) {
            null
        } else {
            path.dropLast(
                1,
            ).lastOrNull() ?: ensemble?.name.orEmpty()
        }
        RowList(
            rows,
            onOpenFolder = viewModel.browse::open,
            up = up,
            onUp = viewModel.browse::up,
            top = top,
            file = file,
        )
    }
}

/** A folder's rows, styled as the library's: folders in bold with a trailing slash, the way a path reads. */
@Composable
private fun RowList(
    rows: List<EnsembleRow>,
    onOpenFolder: (String) -> Unit,
    up: String?,
    onUp: () -> Unit,
    top: (@Composable ColumnScope.() -> Unit)?,
    file: @Composable (EnsembleFile) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        // Never zero high, also while the setlists load. The list does not start at a row without height. Then the
        // list would open at the first part, and the setlists above it would be out of view when they arrive.
        top?.let { item(key = "top") { Column(modifier = Modifier.heightIn(min = 1.dp), content = it) } }
        up?.let { parent ->
            item(key = "up") {
                Column(Modifier.cardRow(first = true, last = rows.isEmpty())) {
                    UpRow(parent, onUp)
                    if (rows.isNotEmpty()) HorizontalDivider()
                }
            }
        }
        itemsIndexed(rows, key = { _, row ->
            when (row) {
                is EnsembleRow.Folder -> "folder:" + row.name
                is EnsembleRow.Pdf -> row.file.fileId
            }
        }) { i, row ->
            Column(Modifier.cardRow(first = i == 0 && up == null, last = i == rows.lastIndex)) {
                when (row) {
                    is EnsembleRow.Folder -> FolderRow(row.name, onOpen = { onOpenFolder(row.name) })
                    is EnsembleRow.Pdf -> file(row.file)
                }
                if (i < rows.lastIndex) HorizontalDivider()
            }
        }
    }
}

@Composable
private fun FoundList(
    files: List<EnsembleFile>,
    top: (@Composable ColumnScope.() -> Unit)? = null,
    file: @Composable (EnsembleFile) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        // Never zero high, also while the setlists load. The list does not start at a row without height. Then the
        // list would open at the first part, and the setlists above it would be out of view when they arrive.
        top?.let { item(key = "top") { Column(modifier = Modifier.heightIn(min = 1.dp), content = it) } }
        itemsIndexed(files, key = { _, item -> item.fileId }) { i, f ->
            Column(Modifier.cardRow(first = i == 0, last = i == files.lastIndex)) {
                file(f)
                if (i < files.lastIndex) HorizontalDivider()
            }
        }
    }
}

/** Some picked PDFs have the name of an imported file in that folder: new versions of them, or next to them? */
@Composable
private fun ImportReplaces(names: List<String>, onReplace: () -> Unit, onKeep: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                if (names.size == 1) {
                    stringResource(R.string.replaces_one, names[0])
                } else {
                    pluralStringResource(R.plurals.replaces_many, names.size, count(LocalResources.current, names.size))
                },
                maxLines = NAME_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = { Text(stringResource(R.string.replaces_text)) },
        confirmButton = { TextButton(onClick = onReplace) { Text(stringResource(R.string.replace)) } },
        dismissButton = {
            Row {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
                TextButton(onClick = onKeep) { Text(stringResource(R.string.keep_both)) }
            }
        },
    )
}

@Composable
internal fun DeleteImported(file: EnsembleFile, onDelete: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                stringResource(R.string.delete_title, file.shownName),
                maxLines = NAME_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Text(deleteImportedText(LocalResources.current, device()))
        },
        confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The suggested parts are all ticked. I untick what is not mine. Volti does not suggest an unticked part again. */
@Composable
private fun ReviewSuggestions(suggestions: List<EnsembleFile>, onDone: (Set<String>) -> Unit, onCancel: () -> Unit) {
    var ticked by rememberSaveable { mutableStateOf(suggestions.map { it.fileId }.toSet()) }
    val chosen = ticked intersect suggestions.map { it.fileId }.toSet() // I cannot choose a file that went meanwhile.
    AlertDialog(
        onDismissRequest = onCancel,
        // A tap beside the dialogue does not throw away what I unticked (#142).
        properties = DialogProperties(dismissOnClickOutside = chosen.size == suggestions.size),
        title = { Text(stringResource(R.string.review_title)) },
        text = {
            LazyColumn {
                items(suggestions, key = { it.fileId }) { file ->
                    CheckRow(
                        file.shownName,
                        detail = file.folders.takeIf { it.isNotEmpty() }?.joinToString(" / "),
                        checked = file.fileId in chosen,
                        onChange = { ticked = if (it) ticked + file.fileId else ticked - file.fileId },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(chosen) }) {
                Text(
                    pluralStringResource(
                        R.plurals.review_confirm,
                        chosen.size,
                        count(LocalResources.current, chosen.size),
                    ),
                )
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.not_now)) } },
    )
}

/**
 * The expanded window width class starts here: the setlists and the sections of Settings get a pane of their own (the
 * tablet in landscape).
 */
internal val EXPANDED_WIDTH = 840.dp

private val SETLISTS_WIDTH = 320.dp

/** The system's pickers for PDFs and for a folder. They import into [into]. */
private class ImportPickers(val pdfs: () -> Unit, val folder: () -> Unit)

@Composable
private fun rememberImportPickers(viewModel: EnsembleViewModel, into: List<String>): ImportPickers {
    // The folder as I picked it. Android can end Volti while the picker is open, and the folder is not read back yet
    // when its answer comes.
    var pickedInto by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.imports.import(uris, pickedInto)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        tree?.let { viewModel.imports.importFolder(it, pickedInto) }
    }
    return ImportPickers(
        pdfs = {
            pickedInto = into
            pick.launch(arrayOf("application/pdf"))
        },
        folder = {
            pickedInto = into
            pickFolder.launch(null)
        },
    )
}
