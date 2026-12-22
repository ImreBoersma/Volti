package nl.imreboersma.volti.setlist

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import nl.imreboersma.volti.R
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.ReaderTypes
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.fileKey
import nl.imreboersma.volti.drive.DriveProblem
import nl.imreboersma.volti.drive.Rejection
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.count
import nl.imreboersma.volti.ui.skippedText
import nl.imreboersma.volti.ui.theme.LocalReaderColors
import kotlin.time.Duration.Companion.seconds

/** The maximum time to reach one piece. On a weak connection, it is better to skip it than to make me wait. */
private val REACH_TIMEOUT = 20.seconds

/** Why Volti skipped a setlist piece: what went wrong on the way to it. The reader words it, with [skippedText]. */
enum class SkipReason {
    Unreachable,
    SignedOut,
    Gone,
    ImportGone,
    DriveError,
    NotDownloaded,
    TooSlow,
    NotOpened,
    NoSpace,
    WaitsForWifi,

    /** A piece of a shared setlist that I have no part for (#138). */
    NoPart,
}

/** A skipped piece: its name (null when its file is gone), why, and Google Drive's answer for a [SkipReason.DriveError]. */
@Serializable
data class Skip(val name: String?, val why: SkipReason, val status: Int = 0)

internal fun DriveProblem.skipReason(): Pair<SkipReason, Int> = when (this) {
    DriveProblem.Unreachable -> SkipReason.Unreachable to 0
    DriveProblem.SignedOut -> SkipReason.SignedOut to 0
    DriveProblem.FileGone -> SkipReason.Gone to 0
    DriveProblem.ImportGone -> SkipReason.ImportGone to 0
    DriveProblem.WaitsForWifi -> SkipReason.WaitsForWifi to 0
    is DriveProblem.DriveError -> SkipReason.DriveError to status
    is DriveProblem.Rejected -> (if (reason == Rejection.NoSpace) SkipReason.NoSpace else SkipReason.NotDownloaded) to 0
    DriveProblem.NotShared, DriveProblem.NotAFolder -> SkipReason.NotDownloaded to 0
}

/**
 * From piece [from] of setlist [setlistId], the first piece in direction [step] that Volti can open: on the device, or
 * downloaded now. Volti skips a piece that it cannot open (gone from Drive, offline, too slow). The route says why.
 * Volti records it as opened, as from the ensemble.
 */
suspend fun findPiece(app: Application, setlistId: Long, from: Int, step: Int): Reached {
    val db = VoltiDatabase.get(app)
    if (db.setlists().observe(setlistId).first() == null) return Reached(null, emptyList())
    val pieces = db.setlists().pieces(setlistId).first()
    val syncer = Syncer.get(app)
    val skipped = mutableListOf<Skip>()
    var position = from + step
    while (position in pieces.indices) {
        val piece = pieces[position]
        var problem: Pair<SkipReason, Int>? = (if (piece.name != null) SkipReason.NoPart else SkipReason.Gone) to 0
        if (piece.file != null) {
            // In a list. An empty list means that the piece is reached. No list at all means too slow.
            val reached = withTimeoutOrNull(REACH_TIMEOUT) {
                listOfNotNull(syncer.fetch(piece.ensembleId, piece.fileId, open = true)?.skipReason())
            }
            problem = if (reached == null) SkipReason.TooSlow to 0 else reached.firstOrNull()
        }
        val md5 = if (problem == null) {
            db.files().all(
                piece.ensembleId,
            ).firstOrNull { it.fileId == piece.fileId }?.seenMd5
        } else {
            null
        }
        if (md5 != null) {
            val uri = Uri.fromFile(syncer.fileFor(md5)).toString()
            val reader = Reader(
                uri,
                fileKey(piece.fileId),
                fromEnd = step < 0,
                setlistId = setlistId,
                position = position,
                skipped = skipped.toList(),
            )
            return Reached(reader, skipped)
        }
        val (why, status) = problem ?: (SkipReason.NotOpened to 0)
        skipped += Skip(piece.file?.shownName ?: piece.name?.title, why, status)
        position += step
    }
    return Reached(null, skipped)
}

/** The piece to open, null when the setlist ends. Also why Volti skipped pieces on the way, if it skipped any. */
class Reached(val reader: Reader?, val skipped: List<Skip>)

/** What the setlist line says, worded by [SetlistLine]. One that [fades] is only where I am. The others stay until I turn a page. */
sealed interface Line {
    val fades: Boolean

    /** Piece [position] (from 0) of [size], called [name]. It comes after the pieces [skipped] on the way to it. */
    data class Here(val position: Int, val size: Int, val name: String?, val skipped: List<Skip>) : Line {
        override val fades get() = skipped.isEmpty()
    }

    /** Volti goes to the next piece ([step] +1) or the previous piece (-1). */
    data class Opening(val step: Int) : Line {
        override val fades get() = false
    }

    /** No piece left in direction [step], after the pieces [skipped] on the way. */
    data class End(val step: Int, val skipped: List<Skip>) : Line {
        override val fades get() = false
    }
}

/**
 * The setlist around the score in the reader: which piece this is, and the move to the next or the previous piece
 * when I turn past the ends of this piece. Only for a reader opened from a setlist.
 */
class SetlistPlayerViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val route = handle.toRoute<Reader>(ReaderTypes)

    private val _line = MutableStateFlow<Line?>(null)

    /** Which piece this is, why Volti skipped pieces, that the next piece comes, or that the setlist ends here. */
    val line: StateFlow<Line?> = _line.asStateFlow()

    private var going: Job? = null
    private var goingStep = 0

    init {
        val setlistId = route.setlistId
        if (setlistId != null) {
            viewModelScope.launch {
                val pieces = VoltiDatabase.get(app).setlists().pieces(setlistId).first()
                val name = pieces.getOrNull(route.position)?.file?.shownName
                _line.value = Line.Here(route.position, pieces.size, name, route.skipped)
            }
        }
    }

    /** Go to the piece [step] away (+1 next, -1 previous), in place of this one. Or say that the setlist ends here. */
    fun go(step: Int, onOpen: suspend (Reader) -> Unit) {
        val setlistId = route.setlistId ?: return
        if (going?.isActive == true) {
            if (step == goingStep) return // A second turn while Volti finds the piece.
            // The other way: stay in this piece after all, as a turn within it does.
            turned()
            return
        }
        goingStep = step
        going = viewModelScope.launch {
            _line.value = Line.Opening(step)
            val reached = findPiece(getApplication(), setlistId, route.position, step)
            val next = reached.reader
            if (next == null) {
                _line.value = Line.End(step, reached.skipped)
            } else {
                onOpen(next)
            }
        }
    }

    /** I turned a page in this piece. The last message is old, and I no longer want a piece that Volti still finds. */
    fun turned() {
        going?.cancel()
        if (_line.value?.fades == false) _line.value = null
    }

    fun shown() {
        _line.value = null
    }
}

/** The setlist line, at the bottom. It shows which piece this is for a few seconds, a message until I turn a page. */
@Composable
fun BoxScope.SetlistLine(viewModel: SetlistPlayerViewModel) {
    val line by viewModel.line.collectAsStateWithLifecycle()
    val shown = line ?: return
    val res = LocalResources.current
    val text = when (shown) {
        is Line.Here -> {
            val here = if (shown.name == null) {
                stringResource(R.string.setlist_here_unnamed, count(res, shown.position + 1), count(res, shown.size))
            } else {
                stringResource(
                    R.string.setlist_here,
                    count(res, shown.position + 1),
                    count(res, shown.size),
                    shown.name,
                )
            }
            (shown.skipped.map { skippedText(res, it) } + here).joinToString("\n")
        }

        is Line.Opening -> stringResource(
            if (shown.step > 0) R.string.opening_next_piece else R.string.opening_previous_piece,
        )

        is Line.End -> {
            val end = stringResource(if (shown.step > 0) R.string.end_of_setlist else R.string.start_of_setlist)
            (shown.skipped.map { skippedText(res, it) } + end).joinToString("\n")
        }
    }
    if (shown.fades) {
        LaunchedEffect(shown) {
            delay(4.seconds)
            viewModel.shown()
        }
    }
    SetlistBanner(
        text,
        Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = Space.s4, start = Space.s4, end = Space.s4),
    )
}

/** The setlist line itself: the reader's text, framed on its surround, over the music. */
@Composable
fun SetlistBanner(text: String, modifier: Modifier = Modifier) {
    val colors = LocalReaderColors.current
    val shape = RoundedCornerShape(16.dp)
    Text(
        text,
        color = colors.message,
        modifier = modifier
            .clip(shape)
            .background(colors.surround)
            .border(1.dp, colors.message, shape)
            .padding(horizontal = Space.s3, vertical = Space.s2),
    )
}

@ComponentPreviews
@Composable
internal fun SetlistBannerPreview() = PreviewSurface {
    SetlistBanner("2 / 5 · Stille Nacht - Hoorn 1")
    SetlistBanner(
        "Finlandia - Hoorn 1 skipped. It couldn't be downloaded.\nEnd of the setlist",
        Modifier.padding(top = Space.s2),
    )
}
