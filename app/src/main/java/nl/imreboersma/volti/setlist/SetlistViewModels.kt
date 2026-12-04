package nl.imreboersma.volti.setlist

import android.app.Application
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import nl.imreboersma.volti.EnsembleFiles
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.SetlistPieces
import nl.imreboersma.volti.data.NaturalOrder
import nl.imreboersma.volti.data.PartIn
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.savedOrNull
import nl.imreboersma.volti.data.sortedByPlace
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer

/**
 * Setlists, and making a new one: in the library, all of them; in an ensemble's screen, those made there or holding
 * its parts. The ensemble's route says which ensemble (its `id`); the library's has none.
 */
class SetlistsViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val ensembleId: Long? = handle.get<Long>(ENSEMBLE_ID)

    /** All setlists unfolded, not only the newest: kept while a search hides them, and across process death. */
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
        viewModelScope.launch { added.savedOrNull()?.let(onCreated) } // Opened only while this screen is still there.
    }
}

/** Why Play didn't start, worded by the setlist's screen: no pieces, or every piece was [Skipped]. */
sealed interface PlayProblem {
    data object NoPieces : PlayProblem
    data class Skipped(val skipped: List<Skip>) : PlayProblem
}

/** One setlist: its pieces in order, adding, removing, reordering, renaming. */
@OptIn(ExperimentalCoroutinesApi::class)
class SetlistViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val setlistId = handle.toRoute<SetlistPieces>().setlistId
    private val db = VoltiDatabase.get(app)
    private val dao = db.setlists()
    private val files = db.files()

    val setlist: StateFlow<Setlist?> = dao.observe(
        setlistId,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The files downloading right now (marked mine, say): a piece not here yet says it is coming. */
    val downloading: StateFlow<Set<String>> = Syncer.get(app).downloading

    val pieces: StateFlow<List<SetlistPiece>?> = dao.pieces(
        setlistId,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * What can be added: the files of every ensemble not in the setlist yet, each with its ensemble. The ensemble the
     * setlist was made in first, by place; then the others, by ensemble name and place.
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

    /** At the end, in the order given. */
    fun add(keys: List<PieceKey>) {
        Writes.launch { dao.addPieces(setlistId, keys) }
    }

    fun remove(key: PieceKey) {
        Writes.launch { dao.removePiece(setlistId, key) }
    }

    /** The pieces in this order, as dragged into it. */
    fun order(keys: List<PieceKey>) {
        Writes.launch { dao.reorder(setlistId, keys) }
    }

    private val _problem = MutableStateFlow<PlayProblem?>(null)

    /** Why Play didn't start: no piece could be opened. */
    val problem: StateFlow<PlayProblem?> = _problem.asStateFlow()

    private var starting = false

    /** The first piece that can be opened, from the top; once at a time. */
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

    /** My name for the piece's file, wherever it shows; null: its file name again. */
    fun renameFile(fileId: String, name: String?) {
        Writes.launch { files.rename(fileId, name) }
    }

    fun rename(name: String) {
        if (name.isBlank()) return
        Writes.launch { dao.rename(setlistId, name.trim()) }
    }

    private var deleted = false

    /** Once: a second tap, or one during the crossfade out, must not go back a second screen. */
    fun delete(onDeleted: () -> Unit) {
        if (deleted) return
        deleted = true
        val removed = Writes.async { dao.remove(setlistId) }
        viewModelScope.launch {
            // Back only while this screen is still there; not deleted, it stays, and can be deleted again.
            if (removed.savedOrNull() != null) onDeleted() else deleted = false
        }
    }
}

private const val SHOW_ALL = "showAllSetlists"

/** The ensemble's id in its route ([EnsembleFiles.id]); the library's route has none. */
private const val ENSEMBLE_ID = "id"
