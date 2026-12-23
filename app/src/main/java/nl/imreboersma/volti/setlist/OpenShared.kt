package nl.imreboersma.volti.setlist

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.PartIn
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.Writes
import nl.imreboersma.volti.data.savedOrNull
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.ui.components.AppBackButton
import nl.imreboersma.volti.ui.components.ListCard
import nl.imreboersma.volti.ui.components.ListItemRow
import nl.imreboersma.volti.ui.components.PrimaryButton
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.theme.MaxContentWidth
import java.io.File
import java.io.IOException

/**
 * A shared setlist that came in: the name of its copy in [sharedSetlistDir]. Not its text: a route is kept in the saved
 * state of the screen, and that has a size limit.
 */
@Serializable
data class OpenShared(val file: String)

/** Where Volti keeps the copy of each shared setlist that came in, until I add it. The cache: Android may clear it. */
fun sharedSetlistDir(context: Context) = File(context.cacheDir, "opened")

/** Why Volti cannot open a shared setlist. [Gone]: its copy is no longer in the cache. */
enum class SharedProblem { NotASetlist, Newer, TooLarge, Gone }

class SharedRejected(val problem: SharedProblem, cause: Throwable? = null) : Exception(problem.name, cause)

private fun rejected(problem: SharedProblem, cause: Throwable? = null): Nothing = throw SharedRejected(problem, cause)

/** A setlist is a few kB. This is room for a few hundred pieces with long names. */
const val MAX_SHARED_BYTES = 64 * 1024

/** The most setlists that one share opens. Each is a screen to check. */
const val MAX_SETLISTS = 3

private const val MAX_PIECES = 500
private const val MAX_TEXT = 200

/** True for JSON: a shared setlist, or a file that only looks like one. A PDF starts with "%PDF". */
fun isSetlist(start: ByteArray) = start.decodeToString().removePrefix(BOM).trimStart().startsWith("{")

private const val BOM = "\uFEFF"

/**
 * [bytes] as a shared setlist. The file is from outside: it can be broken, huge, newer or not a setlist at all. Volti
 * reads the kind and the format first, and never reads half of a file. Each name loses its control characters and is
 * at most [MAX_TEXT] characters. Volti never writes a piece without a title, so a file with one is not a setlist.
 */
fun readSharedSetlist(bytes: ByteArray): SharedSetlist {
    if (bytes.size > MAX_SHARED_BYTES) rejected(SharedProblem.TooLarge)
    val text = bytes.decodeToString()
    val read = try {
        val element = sharedJson.parseToJsonElement(text.removePrefix(BOM)).jsonObject
        val kind = (element["kind"] as? JsonPrimitive)?.contentOrNull
        val format = (element["format"] as? JsonPrimitive)?.intOrNull
        if (kind != SHARED_SETLIST_KIND || format == null) rejected(SharedProblem.NotASetlist)
        if (format > SHARED_SETLIST_FORMAT) rejected(SharedProblem.Newer)
        sharedJson.decodeFromJsonElement(SharedSetlist.serializer(), element)
    } catch (e: SerializationException) {
        rejected(SharedProblem.NotASetlist, e)
    } catch (e: IllegalArgumentException) { // Not an object, or a field of the wrong type.
        rejected(SharedProblem.NotASetlist, e)
    }
    if (read.pieces.size > MAX_PIECES) rejected(SharedProblem.TooLarge)
    val name = clean(read.name) ?: rejected(SharedProblem.NotASetlist)
    val pieces = read.pieces.map { piece ->
        val title = clean(piece.title) ?: rejected(SharedProblem.NotASetlist)
        SharedPiece(title, piece.composer?.let(::clean), piece.arranger?.let(::clean))
    }
    return SharedSetlist(read.format, name, pieces)
}

/** No line breaks, no direction marks, no other control characters. Null when nothing is left. */
private fun clean(text: String) =
    text.replace(Regex("""[\p{Cc}\p{Cf}]+"""), " ").trim().take(MAX_TEXT).trim().ifEmpty { null }

/** A piece of a shared setlist, with my parts that have its title, and the one it becomes. */
data class OpenPiece(val name: SharedPiece, val parts: List<PartIn>, val chosen: PartIn?)

/**
 * A shared setlist before I add it: each piece with my part. A piece with one part has it. A piece with more parts
 * has the one that I pick. A piece without a part stays as its name. What I picked stays across process death.
 */
class OpenSharedViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val db = VoltiDatabase.get(app)

    private val file = File(sharedSetlistDir(app), handle.toRoute<OpenShared>().file)

    /** The setlist, or why Volti cannot open it. Null while Volti reads it. */
    val read: StateFlow<Result<SharedSetlist>?> = flow {
        emit(
            withContext(Dispatchers.IO) {
                try {
                    Result.success(readSharedSetlist(file.readBytes()))
                } catch (e: SharedRejected) {
                    Result.failure(e)
                } catch (e: IOException) { // Android cleared the cache, after a long time in the background.
                    Diagnostics.w("Can't read a shared setlist", e)
                    Result.failure(SharedRejected(SharedProblem.Gone, e))
                }
            },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The id of the setlist once I added it. It stays across process death, so a second tap adds no second one. */
    val added: StateFlow<Long?> = handle.getStateFlow(ADDED, null)

    /** For each piece, by its place: "ensembleId:fileId" of the part I picked, or "" for none. */
    private val picked = handle.getStateFlow(PICKED, emptyList<String>())

    val pieces: StateFlow<List<OpenPiece>?> = combine(
        db.ensembles().all(),
        db.files().everywhere(),
        ReaderSettingsStore(app).settings.map { it.nameFormat },
        picked,
        read,
    ) { ensembles, files, format, picked, read ->
        val setlist = read?.getOrNull() ?: return@combine null
        val names = ensembles.associate { it.id to it.name }
        val parts = files.filter { !it.removed && it.ensembleId in names }.map {
            PartIn(
                it,
                names.getValue(it.ensembleId),
            )
        }
        val byTitle = partsByTitle(parts, format)
        setlist.pieces.mapIndexed { i, name ->
            val mine = name.partsIn(byTitle)
            val pick = picked.getOrNull(i)
            OpenPiece(name, mine, mine.firstOrNull { it.id() == pick } ?: mine.singleOrNull())
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun pick(index: Int, part: PartIn) {
        val size = read.value?.getOrNull()?.pieces?.size ?: return
        handle[PICKED] =
            List(size) { picked.value.getOrElse(it) { "" } }.toMutableList().apply { set(index, part.id()) }
    }

    private var adding = false

    /**
     * Adds the setlist, once. It belongs to the ensemble that most of its parts come from. A part is in a setlist
     * once: a later piece with the same part (a piece played twice, or two voices of one piece) stays as its name.
     */
    fun add() {
        val setlist = read.value?.getOrNull() ?: return
        val pieces = pieces.value ?: return
        if (adding || added.value != null) return
        adding = true
        val write = Writes.async {
            val used = HashSet<PieceKey>()
            val entries = pieces.map { piece ->
                val part = piece.chosen?.file?.let { PieceKey(it.ensembleId, it.fileId) }?.takeIf(used::add)
                val key = part ?: titleKey()
                SetlistEntry(0, key.ensembleId, key.fileId, 0, piece.name.takeIf { part == null })
            }
            val ensemble = entries.filter { it.name == null }.groupingBy { it.ensembleId }.eachCount()
                .maxByOrNull { it.value }?.key
            db.setlists().addWithPieces(
                Setlist(ensembleId = ensemble, name = setlist.name, createdAt = System.currentTimeMillis()),
                entries,
            )
        }
        viewModelScope.launch {
            val id = write.savedOrNull()
            if (id != null) {
                handle[ADDED] = id
                withContext(Dispatchers.IO) { file.delete() }
            }
            adding = false
        }
    }
}

private fun PartIn.id() = "${file.ensembleId}:${file.fileId}"

private const val PICKED = "picked"
private const val ADDED = "added"

/**
 * A shared setlist, to check before I add it: its pieces in order, each with my part, or that I have no part for it.
 * I tap a piece to pick another part. Back adds nothing.
 */
@Composable
fun OpenSharedScreen(
    onAdded: suspend (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: OpenSharedViewModel = viewModel(),
) {
    val pieces by viewModel.pieces.collectAsStateWithLifecycle()
    val read by viewModel.read.collectAsStateWithLifecycle()
    val added by viewModel.added.collectAsStateWithLifecycle()
    LaunchedEffect(added) { added?.let { onAdded(it) } } // Also after process death, or when I come back to Volti.
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }
    val setlist = read?.getOrNull()
    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxSize().padding(padding).padding(Space.s4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppBackButton(onBack, stringResource(R.string.back))
                Text(
                    setlist?.name ?: stringResource(R.string.shared_setlist),
                    style = MaterialTheme.typography.headlineLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (setlist == null) {
                val problem = (read?.exceptionOrNull() as? SharedRejected)?.problem ?: return@Column // Still reading.
                Text(sharedProblemText(problem), color = MaterialTheme.colorScheme.error)
                return@Column
            }
            Text(stringResource(R.string.shared_setlist_check), modifier = Modifier.padding(vertical = Space.s2))
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.s2),
                modifier = Modifier.padding(vertical = Space.s2),
            ) {
                PrimaryButton(onClick = viewModel::add, enabled = pieces != null) {
                    Text(stringResource(R.string.make_it))
                }
            }
            pieces?.let { list ->
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ListCard {
                        list.forEachIndexed { i, piece ->
                            OpenPieceRow(i + 1, piece, onPick = { picking = i }.takeIf { piece.parts.isNotEmpty() })
                            if (i < list.lastIndex) HorizontalDivider()
                        }
                    }
                }
                picking?.let { i ->
                    list.getOrNull(i)?.let { piece ->
                        PickPart(
                            piece.name.title,
                            piece.parts,
                            onPick = { viewModel.pick(i, it) },
                            onClose = { picking = null },
                        )
                    }
                }
            }
        }
    }
}

/** A piece: its number and title. Under it, my part, or that I can pick one, or that I have none. */
@Composable
private fun OpenPieceRow(number: Int, piece: OpenPiece, onPick: (() -> Unit)?) {
    val detail = piece.chosen?.file?.shownName
        ?: stringResource(if (piece.parts.isEmpty()) R.string.not_in_your_parts else R.string.pick_your_part)
    ListItemRow(
        "$number. ${piece.name.title}",
        onClick = onPick,
        onClickLabel = onPick?.let { stringResource(R.string.pick_your_part) },
        detail = detail,
    )
}

@Composable
private fun sharedProblemText(problem: SharedProblem) = stringResource(
    when (problem) {
        SharedProblem.NotASetlist -> R.string.shared_not_a_setlist
        SharedProblem.Newer -> R.string.shared_newer
        SharedProblem.TooLarge -> R.string.shared_too_large
        SharedProblem.Gone -> R.string.shared_gone
    },
)
