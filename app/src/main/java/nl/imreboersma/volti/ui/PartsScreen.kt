package nl.imreboersma.volti.ui

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.PartIn
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.allParts
import nl.imreboersma.volti.data.myParts
import nl.imreboersma.volti.data.searchEverywhere
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.shownColour
import nl.imreboersma.volti.drive.DriveProblem
import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.components.AppBackButton
import nl.imreboersma.volti.ui.components.MineOrAllChips
import nl.imreboersma.volti.ui.components.PartRow
import nl.imreboersma.volti.ui.components.SearchField
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.StatusLine
import nl.imreboersma.volti.ui.components.cardRow
import nl.imreboersma.volti.ui.components.downloadOf

private const val QUERY = "query"
private const val ALL = "all"

/** My parts from every ensemble, and a search through all of them. */
class PartsViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val db = VoltiDatabase.get(app)
    private val syncer = Syncer.get(app)

    val query: StateFlow<String> = handle.getStateFlow(QUERY, "")

    /** Every part from every ensemble, not just mine. */
    val showAll: StateFlow<Boolean> = handle.getStateFlow(ALL, false)

    fun showAll(all: Boolean) {
        handle[ALL] = all
    }

    /**
     * By ensemble and file id, whether a part I ticked or unticked on this visit was mine before. It keeps its place
     * until I leave, so that I can undo a slip of the finger where it happened.
     */
    private val asShown = MutableStateFlow<Map<Pair<Long, String>, Boolean>>(emptyMap())

    /** The parts I ticked on this visit. They are in my parts immediately, and stay there if I untick one by a slip. */
    private val ticked = MutableStateFlow<Set<Pair<Long, String>>>(emptySet())

    /** During a search, what it found in every ensemble. Else my parts, or all of them. Null while the list loads. */
    val rows: StateFlow<List<PartIn>?> = combine(
        db.ensembles().all(),
        db.files().everywhere(),
        query,
        asShown.combine(ticked, ::Pair),
        showAll,
    ) { ensembles, files, query, (shown, ticked), all ->
        val byId = ensembles.associateBy { it.id }
        val parts = files.mapNotNull { file -> byId[file.ensembleId]?.let { PartIn(file, it.name, it.shownColour) } }
        val mine = { file: EnsembleFile -> shown[file.ensembleId to file.fileId] ?: file.mine }
        when {
            query.isNotBlank() -> searchEverywhere(parts, query, mine)

            all -> allParts(parts)

            // A part I just ticked shows immediately. A part I just unticked keeps its place until I leave.
            else -> myParts(parts) { it.mine || mine(it) || (it.ensembleId to it.fileId) in ticked }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val syncStates: StateFlow<Map<Long, SyncState>> = syncer.states

    /** Google wants me to pick an account or agree first, to download a part I tapped. */
    val consent: StateFlow<PendingIntent?> = syncer.consent

    /** The files that download now, for any reason. */
    val downloading: StateFlow<Set<String>> = syncer.downloading

    private val _problem = MutableStateFlow<OpenProblem?>(null)

    /** Why the last part I tapped did not open. */
    val problem: StateFlow<OpenProblem?> = _problem.asStateFlow()

    val opener = PartOpener(viewModelScope, db, syncer) { _problem.value = it }

    /** What Rename suggests for a part, from its first page. */
    val names = NameSuggestions(viewModelScope, app, db, syncer)

    fun setQuery(query: String) {
        handle[QUERY] = query
    }

    fun open(file: EnsembleFile) = opener.open(file)

    /** Marked mine: it downloads now. Unmarked: off my parts, and off the device at the next sync if never opened. */
    fun setMine(file: EnsembleFile, mine: Boolean) {
        asShown.update { it + ((file.ensembleId to file.fileId) to (it[file.ensembleId to file.fileId] ?: file.mine)) }
        if (mine) ticked.update { it + (file.ensembleId to file.fileId) }
        Writes.launch {
            db.files().setMine(file.ensembleId, listOf(file.fileId), mine)
            if (mine) syncer.mine.add(file.ensembleId, file.fileId)
        }
    }

    fun rename(file: EnsembleFile, name: String?, parts: NameParts?) {
        Writes.launch { db.files().rename(file.fileId, name, parts) }
    }

    fun delete(file: EnsembleFile) {
        Writes.launch { syncer.delete(file) }
    }

    /**
     * The screen closed. A download to open a part stops, and the parts I ticked or unticked take their places.
     * It has no sync of its own. The library and an ensemble do that (plan.md, Battery).
     */
    fun left() {
        opener.stop()
        asShown.value = emptyMap()
        ticked.value = emptySet()
    }

    fun consented(data: Intent?) = syncer.consented(data)
}

/**
 * My parts from every ensemble, by name, each with its ensemble. The search above them goes through every part in
 * every ensemble. [search]: opened for a search, so the keyboard shows immediately.
 */
@Composable
fun PartsScreen(
    search: Boolean,
    onOpenScore: (uri: String, scoreKey: String) -> Unit,
    onBack: () -> Unit,
    viewModel: PartsViewModel = viewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val showAll by viewModel.showAll.collectAsStateWithLifecycle()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) } // Ensemble id and file id, as renaming.
    var renaming by rememberSaveable { mutableStateOf<String?>(null) } // Ensemble id and file id.
    val needsConsent by viewModel.consent.collectAsStateWithLifecycle()
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.consented(it.data)
    }
    LeftEffect { viewModel.left() }
    OpenWhenReady(viewModel.opener, onOpenScore)

    // The keyboard only the first time. When I come back from a part, I want to see the results.
    val focus = remember { FocusRequester() }
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (search && !focused) focus.requestFocus()
        focused = true
    }

    // Back clears the search first, as in an ensemble. Only while this is the active screen.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    BackHandler(enabled = active && query.isNotEmpty()) { viewModel.setQuery("") }

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .padding(Space.s4),
        ) {
            PartsHeader(query, active, focus, onQuery = viewModel::setQuery, onBack = onBack)
            // As in an ensemble: my parts, or every part. Not during a search, which goes through all of them.
            if (query.isBlank()) {
                MineOrAllChips(showAll, viewModel::showAll, Modifier.padding(bottom = Space.s2))
            }
            // A part that is not here needs Google Drive. The way to sign in shows where Drive asked for it.
            needsConsent?.let { intent ->
                StatusLine(
                    stringResource(R.string.drive_signed_out),
                    Modifier.padding(bottom = Space.s2),
                    stringResource(R.string.sign_in_to_drive),
                ) {
                    consent.launch(IntentSenderRequest.Builder(intent).build())
                }
            }
            PartDialogs(viewModel, rows, renaming, { renaming = it }, deleting, { deleting = it })
            PartsList(
                viewModel,
                rows,
                query,
                showAll,
                onRename = { renaming = it },
                onDelete = { deleting = it },
            )
        }
    }
}

/** Back (or out of the search first), the title, and the search through every ensemble. */
@Composable
private fun PartsHeader(
    query: String,
    active: Boolean,
    focus: FocusRequester,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppBackButton(
            onBack = {
                when {
                    !active -> Unit
                    query.isNotEmpty() -> onQuery("")
                    else -> onBack()
                }
            },
            description = stringResource(
                if (query.isNotEmpty()) R.string.clear_the_search else R.string.back_to_library,
            ),
        )
        // My parts or all of them, as the chips below say. The title is what both come from.
        Text(stringResource(R.string.all_ensembles), style = MaterialTheme.typography.headlineLarge)
    }
    SearchField(
        query,
        onQuery,
        stringResource(R.string.search_every_ensemble),
        Modifier.padding(vertical = Space.s2).focusRequester(focus),
    )
}

/** The rename or delete of a part while Volti asks me. Volti finds the part by its ensemble id and file id. */
@Composable
private fun PartDialogs(
    viewModel: PartsViewModel,
    rows: List<PartIn>?,
    renaming: String?,
    onRenaming: (String?) -> Unit,
    deleting: String?,
    onDeleting: (String?) -> Unit,
) {
    renaming?.let { key ->
        // The file as it is now, after the list is in. Back after the process ended, the list still loads.
        rows?.let { list ->
            val file = list.firstOrNull { "${it.file.ensembleId}:${it.file.fileId}" == key }?.file
            if (file == null) {
                LaunchedEffect(key) { onRenaming(null) } // Gone in the meantime, or not found now.
            } else {
                RenameFile(file, viewModel.names, onSave = { name, parts ->
                    viewModel.rename(file, name, parts)
                    onRenaming(null)
                }, onCancel = { onRenaming(null) })
            }
        }
    }
    deleting?.let { key ->
        rows?.let { list ->
            val file = list.firstOrNull { "${it.file.ensembleId}:${it.file.fileId}" == key }?.file
            if (file == null) {
                LaunchedEffect(key) { onDeleting(null) } // Gone in the meantime.
            } else {
                DeleteImported(file, onDelete = {
                    viewModel.delete(file)
                    onDeleting(null)
                }, onCancel = { onDeleting(null) })
            }
        }
    }
}

/** The parts, each with its ensemble, or why there are none. Nothing while they load. */
@Composable
private fun PartsList(
    viewModel: PartsViewModel,
    rows: List<PartIn>?,
    query: String,
    showAll: Boolean,
    onRename: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val syncStates by viewModel.syncStates.collectAsStateWithLifecycle()
    val downloading by viewModel.downloading.collectAsStateWithLifecycle()
    val problem by viewModel.problem.collectAsStateWithLifecycle()
    val res = LocalResources.current
    val list = rows ?: return
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                when {
                    query.isNotBlank() -> stringResource(R.string.nothing_found, query)
                    showAll -> stringResource(R.string.no_parts_here)
                    else -> stringResource(R.string.no_parts_yours, stringResource(R.string.your_part))
                },
            )
        }
        return
    }
    val format = rememberNameFormat() ?: NameFormat.COMPOSER_TITLE_PART
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        // The same part can be in two ensembles.
        itemsIndexed(list, key = { _, item -> "${item.file.ensembleId}:${item.file.fileId}" }) { i, part ->
            val file = part.file
            Column(Modifier.cardRow(first = i == 0, last = i == list.lastIndex)) {
                PartRow(
                    file,
                    new = false,
                    folders = (listOf(part.ensemble) + file.folders).joinToString(" / "),
                    download = downloadOf(file.fileId, syncStates[file.ensembleId] ?: SyncState.Idle, downloading),
                    problem = problem?.takeIf { it.isFor(file) }?.let { fileProblemText(res, it.problem) },
                    onOpen = viewModel::open,
                    onMine = { viewModel.setMine(file, it) },
                    onRename = { onRename("${file.ensembleId}:${file.fileId}") },
                    onDelete = { onDelete("${file.ensembleId}:${file.fileId}") },
                    colour = part.colour,
                    format = format,
                )
                if (i < list.lastIndex) HorizontalDivider()
            }
        }
    }
}
