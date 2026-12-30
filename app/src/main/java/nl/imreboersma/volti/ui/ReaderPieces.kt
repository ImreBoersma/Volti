package nl.imreboersma.volti.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import nl.imreboersma.volti.R
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.ReaderTypes
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.nameParts
import nl.imreboersma.volti.data.sortedByPlace
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.PartName
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.theme.LocalReaderColors

/** Piece [position] of the setlist, or of the list of my parts, is [file]. */
data class ReaderPiece(val position: Int, val file: EnsembleFile)

/** The part that is [open] in the reader, and the [pieces] that I can go to from it. */
data class ReaderPieces(val open: EnsembleFile? = null, val pieces: List<ReaderPiece> = emptyList())

/**
 * The pieces that I go to from the reader, through the title at the top (#127), without Back to the list. From a
 * setlist: its pieces, in their order. From an ensemble or from my parts: my parts in that ensemble, in the order of
 * the list. Nothing for a score from elsewhere.
 */
class ReaderPiecesViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val route = handle.toRoute<Reader>(ReaderTypes)
    private val db = VoltiDatabase.get(app)

    val state: StateFlow<ReaderPieces> = when {
        route.previous -> flowOf(ReaderPieces()) // The version before, to look at only.

        route.setlistId != null -> db.setlists().pieces(route.setlistId).map { list ->
            ReaderPieces(
                list.getOrNull(route.position)?.file,
                list.mapIndexedNotNull { i, piece -> piece.file?.let { ReaderPiece(i, it) } },
            )
        }

        route.ensembleId != null -> db.files().shown(route.ensembleId).map { files ->
            ReaderPieces(
                files.firstOrNull { it.scoreKey == route.scoreKey },
                sortedByPlace(files.filter { it.mine }).mapIndexed(::ReaderPiece),
            )
        }

        else -> flowOf(ReaderPieces())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderPieces())

    private val _problem = MutableStateFlow<OpenProblem?>(null)

    /** Why the piece that I chose did not open. Its line in the list shows it. */
    val problem: StateFlow<OpenProblem?> = _problem.asStateFlow()

    /** Downloads a piece that is not here, with the rules of the list (Wi-Fi only, a second tap). */
    val opener = PartOpener(viewModelScope, db, Syncer.get(app)) { _problem.value = it }

    private val _chosen = MutableStateFlow<ReaderPiece?>(null)

    /** The piece that I chose last. Only it opens. */
    val chosen: StateFlow<ReaderPiece?> = _chosen.asStateFlow()

    fun isOpen(piece: ReaderPiece) =
        if (route.setlistId != null) piece.position == route.position else piece.file.scoreKey == route.scoreKey

    fun open(piece: ReaderPiece) {
        _chosen.value = piece
        opener.open(piece.file)
    }

    /** I closed the list: a piece that still downloads does not open later, in the middle of my playing. */
    fun close() {
        opener.stop()
        _chosen.value = null
        _problem.value = null
    }

    /** The reader for [ready], in place of this one, in the same setlist or ensemble. */
    fun readerFor(ready: ToOpen) = route.copy(
        uri = ready.uri,
        scoreKey = ready.scoreKey,
        fromEnd = false,
        position = _chosen.value?.takeIf { route.setlistId != null }?.position ?: route.position,
        skipped = emptyList(),
    )
}

/**
 * The title of the piece, next to Back, with an arrow. A tap opens the list of the pieces that I can go to. It is faint,
 * as Back is, so it hides little music. [onOpen] opens the reader of the piece that I chose, after it is here,
 * in place of this one, as the next piece of a setlist does. The pedal turns the page with [onTurn], also while the
 * list is open: the list closes then.
 */
@Composable
fun BoxScope.PieceTitle(
    onTurn: (forward: Boolean) -> Unit,
    viewModel: ReaderPiecesViewModel = viewModel(),
    onOpen: (Reader) -> Unit,
) {
    OpenWhenReady(viewModel.opener) { onOpen(viewModel.readerFor(it)) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val open = state.open ?: return
    val format = rememberNameFormat() ?: NameFormat.COMPOSER_TITLE_PART
    // Not kept across a rotation: an open list takes the keys of the pedal.
    var expanded by remember { mutableStateOf(false) }
    // Without another part to go to, the title is only a title.
    val others = state.pieces.any { !viewModel.isOpen(it) }
    fun close() {
        expanded = false
        viewModel.close()
    }
    Column(
        modifier = Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeContent)
            // Between Back and the button that starts the annotation, each in its corner.
            // On the right are two buttons: the view of the lines, and Annotate.
            .padding(start = CORNER, end = CORNER + TouchTarget + Space.s2, top = Space.s3),
    ) {
        TitleButton(open.nameParts(format).title, onClick = if (others) ({ expanded = true }) else null)
        DropdownMenu(
            expanded,
            onDismissRequest = ::close,
        ) {
            // The list takes the focus of the keys, so the pedal reaches it, and turns the page.
            val focus = remember { FocusRequester() }
            Column(
                Modifier
                    .focusRequester(focus)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        turnKey(event) { forward ->
                            close()
                            onTurn(forward)
                        }
                    },
            ) { PieceItems(viewModel, state.pieces, format, ::close) }
            LaunchedEffect(focus) { focus.requestFocus() }
        }
    }
}

/** The title itself: faint on the surround of the reader, with a ring, as a corner button is. */
@Composable
private fun TitleButton(title: String, onClick: (() -> Unit)?) {
    val colors = LocalReaderColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = TouchTarget)
            .widthIn(max = TITLE_WIDTH)
            .clip(CircleShape)
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier.clickable(
                        onClickLabel = stringResource(R.string.other_pieces),
                        role = Role.Button,
                        onClick = onClick,
                    )
                },
            )
            .alpha(FAINT)
            .background(colors.surround)
            .border(1.5.dp, colors.message, CircleShape)
            .padding(start = Space.s4, end = Space.s3),
    ) {
        Text(
            title,
            color = colors.message,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onClick != null) Icon(VoltiIcons.ArrowDown, null, tint = colors.message)
    }
}

/** The pieces in the list. The open one has a tick. A tap on it only closes the list. */
@Composable
private fun PieceItems(
    viewModel: ReaderPiecesViewModel,
    pieces: List<ReaderPiece>,
    format: NameFormat,
    onClose: () -> Unit,
) {
    val problem by viewModel.problem.collectAsStateWithLifecycle()
    val chosen by viewModel.chosen.collectAsStateWithLifecycle()
    val res = LocalResources.current
    pieces.forEach { piece ->
        val open = viewModel.isOpen(piece)
        val failed = problem?.takeIf { it.isFor(piece.file) }?.let { fileProblemText(res, it.problem) }
        val downloading = stringResource(R.string.downloading).takeIf { chosen == piece && piece.file.localMd5 == null }
        DropdownMenuItem(
            text = {
                Column {
                    PartName(piece.file, format)
                    (failed ?: downloading)?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (failed != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            },
            onClick = {
                if (open) {
                    onClose()
                } else {
                    viewModel.open(piece)
                }
            },
            leadingIcon = {
                if (open) Icon(VoltiIcons.Check, null) else Spacer(Modifier.size(CHECK))
            },
        )
    }
}

/** The title takes the room of a short title, and a long one ends in "…". */
private val TITLE_WIDTH = 360.dp

private val CHECK = 18.dp

/** The room of a corner button of the reader, and the gap after it. */
internal val CORNER = Space.s3 + TouchTarget + Space.s2

/** The title at the top of the reader, short and long, on the surround of the reader. */
@ComponentPreviews
@Composable
internal fun PieceTitlePreview() = PreviewSurface {
    Column(
        verticalArrangement = Arrangement.spacedBy(Space.s2),
        modifier = Modifier.background(LocalReaderColors.current.surround).padding(Space.s2),
    ) {
        TitleButton("Farandole") {}
        TitleButton("L'Arlésienne Suite nr. 2 - Farandole, met de lange naam uit de map") {}
        TitleButton("Bolero", onClick = null)
    }
}
