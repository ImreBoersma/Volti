package nl.imreboersma.volti.ui

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.data.EnsembleRow
import nl.imreboersma.volti.data.PartLearning
import nl.imreboersma.volti.data.WALK_LIMIT
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.commonWords
import nl.imreboersma.volti.data.ensembleRows
import nl.imreboersma.volti.data.existingPath
import nl.imreboersma.volti.data.instrumentGroup
import nl.imreboersma.volti.data.pdfsIn
import nl.imreboersma.volti.data.searchEnsemble
import nl.imreboersma.volti.data.sortedByPlace
import nl.imreboersma.volti.data.suggested
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.DriveProblem
import nl.imreboersma.volti.drive.ImportProgress
import nl.imreboersma.volti.drive.Received
import nl.imreboersma.volti.drive.Rejection
import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.drive.parseFolderLink

/** What is wrong with the form that adds an ensemble. One problem at a time, and the screen gives the words. */
enum class AddProblem { NotALink, NoName, NoInstrument, AlreadyAdded, Full, Unwritable }

class EnsemblesViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = VoltiDatabase.get(app).ensembles()

    private val _error = MutableStateFlow<AddProblem?>(null)
    val error: StateFlow<AddProblem?> = _error.asStateFlow()

    private var adding: Job? = null

    /**
     * Adds the ensemble and calls [onAdded] with its id, or sets [error] and leaves the form as it is. Without a
     * [link], its files are only what I import.
     */
    fun add(link: String, name: String, instrument: String, onAdded: (Long) -> Unit) {
        if (adding?.isActive == true) return // A second tap on Add.
        val folder = link.takeIf { it.isNotBlank() }?.let(::parseFolderLink)
        _error.value = when {
            link.isNotBlank() && folder == null -> AddProblem.NotALink
            name.isBlank() -> AddProblem.NoName
            instrument.isBlank() -> AddProblem.NoInstrument
            else -> null
        }
        if (_error.value != null) return
        adding = viewModelScope.launch {
            try {
                val ensemble = Ensemble(
                    name = name.trim(),
                    instrument = instrument.trim(),
                    folderId = folder?.id,
                    resourceKey = folder?.resourceKey,
                )
                onAdded(dao.add(ensemble))
            } catch (_: SQLiteConstraintException) {
                _error.value = AddProblem.AlreadyAdded
            } catch (_: SQLiteFullException) {
                _error.value = AddProblem.Full
            } catch (e: SQLiteException) {
                Diagnostics.w("Can't add an ensemble", e)
                _error.value = AddProblem.Unwritable
            }
        }
    }
}

/** What the ensemble's screen says above its list. The screen gives the words. */
sealed interface EnsembleMessage {
    /** Volti cannot read the folder that I picked to import. */
    data object FolderUnreadable : EnsembleMessage

    /** Volti cannot read folders in the folder that I picked to import. It imports the rest. */
    data object FolderPartlyUnreadable : EnsembleMessage

    /** The folder that I picked to import holds more than [WALK_LIMIT] files and folders. */
    data object FolderTooLarge : EnsembleMessage

    /** The folder that I picked to import holds no PDFs. */
    data object NoPdfs : EnsembleMessage
}

sealed interface EnsembleView {
    data class Folder(val rows: List<EnsembleRow>) : EnsembleView
    data class Found(val files: List<EnsembleFile>) : EnsembleView

    /** My parts, wherever they are in the folder. */
    data class Mine(val files: List<EnsembleFile>) : EnsembleView
}

private const val PATH = "path"
private const val QUERY = "query"
private const val ALL = "all"
private const val TO_PLACE = "toPlace"

/**
 * One ensemble: its files as on the tablet, by folder or in a search, and what is new since I last looked.
 * The [Syncer] does the sync itself. This screen asks for it while it shows.
 */
class EnsembleViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val id = handle.toRoute<EnsembleFiles>().id
    private val db = VoltiDatabase.get(app)
    private val syncer = Syncer.get(app)

    val ensemble: StateFlow<Ensemble?> =
        db.ensembles().observe(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Everything in the ensemble, as on the tablet. */
    val files: StateFlow<List<EnsembleFile>?> =
        db.files().shown(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val sync: StateFlow<SyncState> = syncer.states.map { it[id] ?: SyncState.Idle }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncState.Idle)

    val consent: StateFlow<PendingIntent?> = syncer.consent

    private val _since = MutableStateFlow(Long.MAX_VALUE)

    /**
     * Files added after this are new. It is when I last left the ensemble, as it was when this visit started. It
     * stays the same for the whole visit, also while I read, so what was new stays marked until I leave.
     */
    val since: StateFlow<Long> = _since.asStateFlow()

    init {
        viewModelScope.launch { _since.value = db.ensembles().get(id)?.lookedAt ?: Long.MIN_VALUE }
    }

    /** The folder I am in, from the ensemble's own folder down. It stays across process death, as in the library. */
    val path: StateFlow<List<String>> = handle.getStateFlow(PATH, emptyList<String>())

    val query: StateFlow<String> = handle.getStateFlow(QUERY, "")

    /** Everything, not only my parts. It is important only when I have marked some. */
    val showAll: StateFlow<Boolean> = handle.getStateFlow(ALL, false)

    /**
     * What the screen lists. While I search, what the search found in the whole ensemble. Else my parts, when I have
     * some, unless I asked for everything. Else the folder I am in.
     */
    val rows: StateFlow<EnsembleView?> = combine(files, path, query, showAll) { files, path, query, all ->
        files?.let {
            val existing = existingPath(it, path)
            val mine = it.filter { file -> file.mine }
            val view = when {
                query.isNotBlank() -> EnsembleView.Found(searchEnsemble(it, query))
                mine.isNotEmpty() && !all -> EnsembleView.Mine(sortedByPlace(mine))
                else -> EnsembleView.Folder(ensembleRows(it, existing))
            }
            Triple(view, existing, path)
        }
    }.flowOn(Dispatchers.Default) // Not on the main thread: a sync changes the files at every download, mid-scroll.
        .map { listed ->
            listed?.let { (view, existing, builtFor) ->
                // The folder is gone: up to what is left. Not if I went elsewhere while Volti made this list.
                if (existing != builtFor && path.value == builtFor) handle[PATH] = ArrayList(existing)
                view
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Files that look like my part and that I have not decided on. Volti matches them to what I play in the ensemble.
     * It uses what it learned from my decisions in every ensemble where I play that instrument (the rules, until then).
     */
    val suggestions: StateFlow<List<EnsembleFile>> = combine(
        files,
        ensemble,
        PartLearning.get(app).models,
    ) { files, ensemble, models ->
        if (files == null || ensemble == null) return@combine emptyList()
        val model = models[instrumentGroup(ensemble.instrument)]
        val common = commonWords(files)
        sortedByPlace(
            files.filter {
                !it.mine && !it.decided && !it.removed && suggested(
                    model,
                    ensemble.instrument,
                    it,
                    common,
                )
            },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Marked mine: downloaded now. Unmarked and never opened: gone from the device at the next sync. */
    fun setMine(file: EnsembleFile, mine: Boolean) {
        Writes.launch {
            db.files().setMine(id, listOf(file.fileId), mine)
            if (mine) syncer.mine.add(id, file.fileId)
        }
    }

    /** The suggestions that I examined. [chosen] are mine, the others are not, and Volti suggests none again. */
    fun decide(reviewed: List<EnsembleFile>, chosen: Set<String>) {
        Writes.launch {
            val (yes, no) = reviewed.map { it.fileId }.partition { it in chosen }
            if (yes.isNotEmpty()) db.files().setMine(id, yes, true)
            if (no.isNotEmpty()) db.files().setMine(id, no, false)
            yes.forEach { syncer.mine.add(id, it) }
        }
    }

    /** The files that download now, for any reason: the sync, to open one, or because I marked it mine. */
    val downloading: StateFlow<Set<String>> = syncer.downloading

    private val _message = MutableStateFlow<EnsembleMessage?>(null)

    /** Why the last file I tapped did not open, or what is wrong with the folder I picked to import. */
    val message: StateFlow<EnsembleMessage?> = _message.asStateFlow()

    val opener = PartOpener(
        viewModelScope,
        db,
        syncer,
    ) { _openProblem.value = it }

    /** What Rename suggests for a part, from its first page. */
    val names = NameSuggestions(viewModelScope, app, db, syncer)

    private val _openProblem = MutableStateFlow<OpenProblem?>(null)

    /** The part I tapped that Volti could not open, and why. */
    val openProblem: StateFlow<OpenProblem?> = _openProblem.asStateFlow()

    /** See [PartOpener.open]. */
    fun open(file: EnsembleFile) = opener.open(file)

    /**
     * PDFs that another app shared, already copied in: the batch to import into the folder I choose here. It stays
     * until the import starts or I decline it, also across process death.
     */
    private val toPlace: StateFlow<String?> = handle.getStateFlow(TO_PLACE, handle.toRoute<EnsembleFiles>().importing)

    /** What the shared batch holds, while it waits for me. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val placing: StateFlow<Received?> = toPlace.mapLatest { it?.let { batch -> syncer.imports.received(batch) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Copied-in PDFs for [into]. They wait until I say if [replacing] are new versions. [shared]: the shared batch. */
    class PendingImport(
        val received: Received,
        val into: List<String>,
        val replacing: List<String>,
        val shared: Boolean,
    )

    private val _pending = MutableStateFlow<PendingImport?>(null)
    val pending: StateFlow<PendingImport?> = _pending.asStateFlow()

    private val _reading = MutableStateFlow(false)

    /** Volti reads a folder that I picked to import, before it copies in its PDFs. */
    val reading: StateFlow<Boolean> = _reading.asStateFlow()

    /** How far an import into this ensemble is ("Copying 12 of 300…"), also one started before I left. Null when none runs. */
    val importing: StateFlow<ImportProgress?> = syncer.importing.map { it[id] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _notImported = MutableStateFlow<List<Pair<String, Rejection>>>(emptyList())

    /** The PDFs that the last import could not add, and why. */
    val notImported: StateFlow<List<Pair<String, Rejection>>> = _notImported.asStateFlow()

    private fun receiveThenAsk(into: List<String>, receive: suspend () -> Received?) {
        _message.value = null
        _notImported.value = emptyList()
        // Not in this screen's scope. If I leave it while the copy runs, Volti would lose the import, half done.
        Writes.launch {
            val received = receive() ?: return@launch
            _notImported.value = received.problems
            if (received.incoming.isNotEmpty()) ask(received, into, shared = false)
        }
    }

    /**
     * When some have the name of an imported file where they go, Volti asks me first. Else they go in. If I left the
     * screen while they copied, nobody is there to ask. Then they go in next to those, with names of their own.
     */
    private suspend fun ask(received: Received, into: List<String>, shared: Boolean) {
        val replacing = syncer.imports.alreadyImported(id, into, received)
        if (replacing.isEmpty() || !viewModelScope.isActive) {
            take(
                received,
                into,
                replace = false,
                shared,
            )
        } else {
            _pending.value = PendingImport(received, into, replacing, shared)
        }
    }

    private suspend fun take(received: Received, into: List<String>, replace: Boolean, shared: Boolean) {
        if (shared) handle[TO_PLACE] = null
        // The import continues when I leave the screen. Only what it says about the import is lost then.
        val problems = syncer.imports.import(id, into, received, replace).await()
        _notImported.value += problems
    }

    /** My name for [file]. Null: its file name again. */
    fun rename(file: EnsembleFile, name: String?, parts: NameParts?) {
        Writes.launch { db.files().rename(file.fileId, name, parts) }
    }

    /** Deletes an imported file, also from its setlists, with its marks. */
    fun delete(file: EnsembleFile) {
        Writes.launch { syncer.delete(file) }
    }

    /** The screen shows: sync, unless it synced a minute ago. [force]: pulled, so sync anyway. */
    fun sync(force: Boolean = false) = syncer.sync(listOf(id), owner = this, force = force)

    /** The screen is gone. There is no sync without it, and I have seen what is here now. */
    fun left() {
        syncer.stop(owner = this)
        opener.stop()
        syncer.looked(id, System.currentTimeMillis())
    }

    fun consented(data: Intent?) = syncer.consented(data)

    /** An import of PDFs into this ensemble: picked, from a folder, or shared from another app. */
    val imports = Imports()

    inner class Imports {
        /** The shared PDFs into [folders]. */
        fun place(folders: List<String>) {
            val received = placing.value ?: return
            viewModelScope.launch { ask(received, folders, shared = true) }
        }

        fun dontPlace() {
            placing.value?.let(syncer.imports::discard)
            handle[TO_PLACE] = null
        }

        /** PDFs that I picked to import into [folders]. Volti copies them at once, while it can read them. */
        fun import(uris: List<Uri>, folders: List<String>) {
            if (uris.isNotEmpty()) receiveThenAsk(folders) { syncer.imports.receive(uris, into = id).await() }
        }

        /**
         * Every PDF in the folder [tree] and its subfolders, into [folders]: the folder itself and its subfolders become
         * folders here.
         */
        @Suppress("TooGenericExceptionCaught") // Another app's folder can fail in any way.
        fun importFolder(tree: Uri, folders: List<String>) {
            receiveThenAsk(folders) {
                val resolver = getApplication<Application>().contentResolver
                _reading.value = true
                val found = try {
                    withContext(Dispatchers.IO) { pdfsIn(resolver, tree) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Diagnostics.w("Can't read a folder to import", e)
                    _message.value = EnsembleMessage.FolderUnreadable
                    return@receiveThenAsk null
                } finally {
                    _reading.value = false
                }
                _message.value = when {
                    !found.complete -> EnsembleMessage.FolderTooLarge
                    found.unreadable > 0 -> EnsembleMessage.FolderPartlyUnreadable
                    found.uris.isEmpty() -> EnsembleMessage.NoPdfs
                    else -> null
                }
                syncer.imports.receive(found.uris, found.folders, into = id).await()
            }
        }

        /** [replace]: the PDFs with a name that is already here are new versions. Else they go in next to them. */
        fun confirmImport(replace: Boolean) {
            val pending = _pending.value ?: return
            _pending.value = null
            viewModelScope.launch { take(pending.received, pending.into, replace, pending.shared) }
        }

        fun cancelImport() {
            val pending = _pending.value ?: return
            _pending.value = null
            // A share stays available, so I can put it in a different folder. I can pick the picked files again.
            if (!pending.shared) syncer.imports.discard(pending.received)
        }
    }

    /** Where I am in the ensemble: its folders, my parts or all, and a search. */
    val browse = Browse()

    inner class Browse {
        fun showAll(all: Boolean) {
            handle[ALL] = all
        }

        fun open(folder: String) {
            handle[PATH] = ArrayList(path.value + folder)
        }

        fun up() {
            handle[PATH] = ArrayList(path.value.dropLast(1))
        }

        fun setQuery(query: String) {
            handle[QUERY] = query
        }
    }
}
