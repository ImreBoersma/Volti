package nl.imreboersma.volti.setlist

import android.app.Application
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.data.NaturalOrder
import nl.imreboersma.volti.data.PartIn
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.savedOrNull
import nl.imreboersma.volti.data.sortedByPlace
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.NameSuggestions
import java.io.File
import java.io.IOException

/**
 * Setlists, and how to make a new one. In the library, all of them. In the screen of an ensemble, the setlists made
 * there or with its parts. The route of the ensemble gives the ensemble (its `id`). The route of the library has none.
 */
class SetlistsViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val ensembleId: Long? = handle.get<Long>(ENSEMBLE_ID)

    /** All setlists unfolded, not only the newest. This stays while a search hides them, and across process death. */
    val showAll: StateFlow<Boolean> = handle.getStateFlow(SHOW_ALL, false)

    fun showAll(all: Boolean) {
        handle[SHOW_ALL] = all
    }
    private val db = VoltiDatabase.get(app)

    val setlists: StateFlow<List<Setlist>?> = (ensembleId?.let { db.setlists().forEnsemble(it) } ?: db.setlists().all())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun create(name: String, onCreated: (Long) -> Unit) {
        if (name.isBlank()) return
        val added = Writes.async {
            db.setlists().add(
                Setlist(ensembleId = ensembleId, name = name.trim(), createdAt = System.currentTimeMillis()),
            )
        }
        viewModelScope.launch { added.savedOrNull()?.let(onCreated) } // Open it only while this screen is still there.
    }
}

/** Why Play did not start, in the words of the setlist screen: no pieces, or every piece was [Skipped]. */
sealed interface PlayProblem {
    data object NoPieces : PlayProblem
    data class Skipped(val skipped: List<Skip>) : PlayProblem
}

/** One setlist: its pieces in order. It adds, removes, reorders and renames. */
@OptIn(ExperimentalCoroutinesApi::class)
class SetlistViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val setlistId = handle.toRoute<SetlistPieces>().setlistId
    private val db = VoltiDatabase.get(app)
    private val dao = db.setlists()
    private val files = db.files()

    /** What Rename suggests for a piece's part, from its first page. */
    val names = NameSuggestions(viewModelScope, app, db, Syncer.get(app))

    val setlist: StateFlow<Setlist?> = dao.observe(
        setlistId,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The files that download now (for example, marked mine). A piece that is not here yet says that it comes. */
    val downloading: StateFlow<Set<String>> = Syncer.get(app).downloading

    val pieces: StateFlow<List<SetlistPiece>?> = dao.pieces(
        setlistId,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * What I can add: the files of every ensemble that are not in the setlist yet, each with its ensemble. First the
     * ensemble of the setlist, by place. Then the others, by ensemble name and place.
     */
    val candidates: StateFlow<List<PartIn>> = combine(
        setlist.filterNotNull(),
        db.ensembles().all(),
        files.everywhere(),
        pieces,
    ) { setlist, ensembles, all, pieces ->
        val inList = pieces.orEmpty().mapTo(HashSet()) { it.key }
        val order = NaturalOrder()
        ensembles.sortedWith(
            compareBy<Ensemble> { it.id != setlist.ensembleId }.thenBy(order) { it.name },
        ).flatMap { ensemble ->
            sortedByPlace(
                all.filter {
                    it.ensembleId == ensemble.id && PieceKey(
                        it.ensembleId,
                        it.fileId,
                    ) !in inList && !it.removed
                },
            )
                .map { PartIn(it, ensemble.name) }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * For each piece that is only a name (#138), by its fileId: the parts that have its title, to pick from. Only the
     * pieces with a part. Null until Volti looked.
     */
    val partsForNamed: StateFlow<Map<String, List<PartIn>>?> = combine(
        pieces,
        db.ensembles().all(),
        files.everywhere(),
        ReaderSettingsStore(app).settings.map { it.nameFormat }.distinctUntilChanged(),
    ) { pieces, ensembles, all, format ->
        val named = pieces?.filter { it.name != null } ?: return@combine null
        val inList = pieces.mapTo(HashSet()) { it.key }
        val names = ensembles.associate { it.id to it.name }
        val parts = all.filter {
            !it.removed && it.ensembleId in names && PieceKey(it.ensembleId, it.fileId) !in inList
        }
            .map { PartIn(it, names.getValue(it.ensembleId)) }
        val byTitle = if (named.isEmpty()) emptyMap() else partsByTitle(parts, format)
        named.associate { it.fileId to it.name!!.partsIn(byTitle) }.filterValues { it.isNotEmpty() }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** My [part] in the place of [named], a piece that was only a name. */
    fun pickPart(named: PieceKey, part: PieceKey) {
        Writes.launch { dao.pickPart(setlistId, named, part) }
    }

    /** At the end, in the order given. */
    fun add(keys: List<PieceKey>) {
        Writes.launch { dao.addPieces(setlistId, keys) }
    }

    fun remove(key: PieceKey) {
        Writes.launch { dao.removePiece(setlistId, key) }
    }

    /** The pieces in this order, as I dragged them into it. */
    fun order(keys: List<PieceKey>) {
        Writes.launch { dao.reorder(setlistId, keys) }
    }

    private val _problem = MutableStateFlow<PlayProblem?>(null)

    /** Why Play did not start: Volti could not open a piece. */
    val problem: StateFlow<PlayProblem?> = _problem.asStateFlow()

    private var starting = false

    /** Opens the first piece that Volti can open, from the top. Only one start at a time. */
    fun play(onPlay: suspend (Reader) -> Unit) {
        if (starting) return
        starting = true
        _problem.value = null
        viewModelScope.launch {
            val reached = findPiece(getApplication(), setlistId, from = -1, step = +1)
            val first = reached.reader
            if (first ==
                null
            ) {
                _problem.value = if (reached.skipped.isEmpty()) {
                    PlayProblem.NoPieces
                } else {
                    PlayProblem.Skipped(
                        reached.skipped,
                    )
                }
            } else {
                onPlay(first)
            }
            starting = false
        }
    }

    private val sharing = Mutex()

    /** True when Volti could not write the file to share. It stays until the next share. */
    private val _shareFailed = MutableStateFlow(false)
    val shareFailed: StateFlow<Boolean> = _shareFailed.asStateFlow()

    /**
     * The setlist as a small file to send, with a message that lists its pieces. Null during a share that is not done
     * yet, so a second tap does not delete the file of the first. Only the last shared file stays in the cache, and
     * the other app reads it from there: an app that reads it after the next share gets nothing.
     */
    suspend fun shareIntent(): Intent? {
        if (!sharing.tryLock()) return null
        try {
            val app = getApplication<Application>()
            val shared = sharedSetlist(
                setlist.filterNotNull().first().name,
                pieces.filterNotNull().first(),
                ReaderSettingsStore(app).settings.first().nameFormat,
            )
            val file = withContext(Dispatchers.IO) {
                try {
                    val dir = File(app.cacheDir, SHARED_DIR).apply { deleteRecursively() }.apply { mkdirs() }
                    File(dir, shared.fileName()).apply { writeText(encodeSharedSetlist(shared)) }
                } catch (e: IOException) { // A full device: the name is short, so that is the only cause.
                    Diagnostics.w("Can't write the shared setlist", e)
                    null
                }
            }
            _shareFailed.value = file == null
            file ?: return null
            val send = Intent(Intent.ACTION_SEND)
                .setType(SHARED_SETLIST_TYPE)
                .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(app, "${app.packageName}.shared", file))
                .putExtra(Intent.EXTRA_SUBJECT, shared.name)
                .putExtra(Intent.EXTRA_TEXT, shared.message())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            return Intent.createChooser(send, null)
        } finally {
            sharing.unlock()
        }
    }

    /** My name for the file of the piece, wherever it shows. Null gives its file name again. */
    fun renameFile(fileId: String, name: String?, parts: NameParts?) {
        Writes.launch { files.rename(fileId, name, parts) }
    }

    fun rename(name: String) {
        if (name.isBlank()) return
        Writes.launch { dao.rename(setlistId, name.trim()) }
    }

    private var deleted = false

    /** Only once. A second tap, or a tap during the crossfade out, must not go back a second screen. */
    fun delete(onDeleted: () -> Unit) {
        if (deleted) return
        deleted = true
        val removed = Writes.async { dao.remove(setlistId) }
        viewModelScope.launch {
            // Go back only while this screen is still there. If not deleted, it stays, and I can delete it again.
            if (removed.savedOrNull() != null) onDeleted() else deleted = false
        }
    }
}

private const val SHOW_ALL = "showAllSetlists"

/** In the cache: the setlist I shared last. `shared_paths.xml` gives only this folder to the other app. */
private const val SHARED_DIR = "shared"

/** The id of the ensemble in its route ([EnsembleFiles.id]). The route of the library has none. */
private const val ENSEMBLE_ID = "id"
