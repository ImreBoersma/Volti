package nl.imreboersma.volti.setlist

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import nl.imreboersma.volti.R
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.data.PartIn
import nl.imreboersma.volti.data.searchEverywhere
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.ui.RenameFile
import nl.imreboersma.volti.ui.components.AppBackButton
import nl.imreboersma.volti.ui.components.CheckRow
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.ListCard
import nl.imreboersma.volti.ui.components.ListItemRow
import nl.imreboersma.volti.ui.components.MineOrAllChips
import nl.imreboersma.volti.ui.components.MoreMenu
import nl.imreboersma.volti.ui.components.NAME_LINES
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.PrimaryButton
import nl.imreboersma.volti.ui.components.SearchField
import nl.imreboersma.volti.ui.components.SecondaryButton
import nl.imreboersma.volti.ui.components.SectionHeading
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.fieldColors
import nl.imreboersma.volti.ui.components.oneLine
import nl.imreboersma.volti.ui.count
import nl.imreboersma.volti.ui.device
import nl.imreboersma.volti.ui.skippedText
import nl.imreboersma.volti.ui.theme.MaxContentWidth
import java.text.DateFormat
import java.util.Date

/** How many setlists show before "All 7 setlists". These are the newest, so the parts stay in view. */
private const val SHOWN_SETLISTS = 3

/**
 * Setlists, the newest first, and a way to make one. The library shows all of them. The screen of an ensemble
 * (above or beside its parts) shows those made there or with its parts. The three newest show. The others unfold.
 * A row opens its setlist.
 */
@Composable
fun ColumnScope.SetlistsSection(
    onOpen: (Long) -> Unit,
    onNew: () -> Unit,
    showEmpty: Boolean = true,
    viewModel: SetlistsViewModel = viewModel(),
) {
    val setlists by viewModel.setlists.collectAsStateWithLifecycle()
    val all by viewModel.showAll.collectAsStateWithLifecycle()
    val list = setlists ?: return
    if (list.isEmpty() && !showEmpty) return // An empty library. There is nothing to make a setlist from yet.
    val locale = LocalConfiguration.current.locales[0]
    // Little room above it where it opens a pane (beside the parts) or follows a title, so the panes align.
    SectionHeading(stringResource(R.string.setlists), top = Space.s2)
    if (list.isEmpty()) {
        Text(
            stringResource(R.string.no_setlists),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val shown = if (all) list else list.take(SHOWN_SETLISTS)
    if (shown.isNotEmpty()) {
        ListCard {
            shown.forEachIndexed { i, setlist ->
                ListItemRow(
                    setlist.name,
                    onClick = { onOpen(setlist.id) },
                    onClickLabel = stringResource(R.string.open_setlist, setlist.name),
                    detail = stringResource(
                        R.string.setlist_made,
                        DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(setlist.createdAt)),
                    ),
                )
                if (i < shown.lastIndex) HorizontalDivider()
            }
        }
    }
    SetlistsButtons(
        size = list.size,
        all = all,
        onShowAll = { viewModel.showAll(!all) },
        onNew = onNew,
    )
}

/**
 * The name of a new setlist, asked after New setlist. It is not in [SetlistsSection], because that moves when the
 * tablet turns, and the dialogue would forget what I typed.
 */
@Composable
fun NewSetlist(onOpen: (Long) -> Unit, onClose: () -> Unit, viewModel: SetlistsViewModel = viewModel()) {
    NameDialog(
        title = stringResource(R.string.new_setlist),
        initial = "",
        confirm = stringResource(R.string.make_it),
        onDone = { name ->
            onClose()
            viewModel.create(name, onOpen)
        },
        onCancel = onClose,
    )
}

/** Under the setlists, "All 7 setlists" (or "Fewer") when more setlists exist than show, and New setlist. */
@Composable
private fun SetlistsButtons(size: Int, all: Boolean, onShowAll: () -> Unit, onNew: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), modifier = Modifier.padding(vertical = Space.s2)) {
        if (size > SHOWN_SETLISTS) {
            TextButton(
                onClick = onShowAll,
            ) {
                Text(
                    if (all) {
                        stringResource(
                            R.string.fewer,
                        )
                    } else {
                        pluralStringResource(
                            R.plurals.all_setlists,
                            size,
                            count(LocalResources.current, size),
                        )
                    },
                )
            }
        }
        SecondaryButton(onClick = onNew) { Text(stringResource(R.string.new_setlist)) }
    }
}

/** The height of the row of a piece. A drag moves a piece one place per row. */
private val ROW = 64.dp

/**
 * A setlist, with its pieces in the order that I play them. I drag the handle of a piece to move it (or, with
 * TalkBack, I use its Move up and Move down actions). The order is saved when I release the piece.
 */
@Composable
fun SetlistScreen(
    onPlay: suspend (Reader) -> Unit,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    viewModel: SetlistViewModel = viewModel(),
) {
    val setlist by viewModel.setlist.collectAsStateWithLifecycle()
    val pieces by viewModel.pieces.collectAsStateWithLifecycle()
    val downloading by viewModel.downloading.collectAsStateWithLifecycle()
    val problem by viewModel.problem.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var renamingFile by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) } // A piece that is only a name: its fileId.
    val named by viewModel.partsForNamed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Not the ViewModel's scope: the share ends with this screen, so it never starts from an activity that is gone.
    val scope = rememberCoroutineScope()
    val shareFailed by viewModel.shareFailed.collectAsStateWithLifecycle()
    fun share() {
        scope.launch { viewModel.shareIntent()?.let(context::startActivity) }
    }

    SetlistBody(
        name = setlist?.name.orEmpty(),
        pieces = pieces,
        downloading = downloading,
        problem = problem,
        shareFailed = shareFailed,
        onBack = onBack,
        // Only with a piece that has a name: a gone file has none.
        onShare = ::share.takeIf { pieces.orEmpty().any { it.file != null || it.name != null } },
        onRename = { renaming = true },
        onDelete = { deleting = true },
        onPlay = { viewModel.play(onPlay) },
        onAdd = { adding = true },
        onOrder = { viewModel.order(it) },
        onRemove = { viewModel.remove(it) },
        onRenameFile = { renamingFile = it },
        // Pick my part only for a piece that is only a name, and only when a part has its title.
        pickPart = { fileId -> { picking = fileId }.takeIf { named?.containsKey(fileId) == true } },
    )
    picking?.let { PickPartFor(it, pieces, named, viewModel::pickPart, onClose = { picking = null }) }
    SetlistDialogs(
        viewModel = viewModel,
        name = setlist?.name.orEmpty(),
        pieces = pieces,
        renamingFile = renamingFile,
        adding = adding,
        renaming = renaming,
        deleting = deleting,
        onCloseRenamingFile = { renamingFile = null },
        onCloseAdding = { adding = false },
        onCloseRenaming = { renaming = false },
        onCloseDeleting = { deleting = false },
        onDeleted = onDeleted,
    )
}

/** The setlist on screen: its name and buttons, why Play did not start, and its pieces, which I drag into order. */
@Composable
private fun SetlistBody(
    name: String,
    pieces: List<SetlistPiece>?,
    downloading: Set<String>,
    problem: PlayProblem?,
    shareFailed: Boolean,
    onBack: () -> Unit,
    onShare: (() -> Unit)?,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onPlay: () -> Unit,
    onAdd: () -> Unit,
    onOrder: (List<PieceKey>) -> Unit,
    onRemove: (PieceKey) -> Unit,
    onRenameFile: (fileId: String) -> Unit,
    pickPart: (fileId: String) -> (() -> Unit)?,
) {
    // The order on screen. One state for the life of the screen, so a drag always works on the current list. It
    // follows the stored order, except during a drag. An update then (a sync) must not move the piece under my
    // finger. Not on the drop either. The order before it is still the stored one, so the piece would jump back.
    var order by remember { mutableStateOf(emptyList<SetlistPiece>()) }
    var dragging by remember { mutableStateOf<PieceKey?>(null) }
    // The order that I gave last, until it is stored. An update before that (a sync) must not restore the old order.
    var saving by remember { mutableStateOf<List<PieceKey>?>(null) }
    LaunchedEffect(pieces) {
        if (dragging == null) order = ordered(pieces.orEmpty(), saving).also { if (it === pieces) saving = null }
    }
    val stored by rememberUpdatedState(pieces.orEmpty()) // For the drop, which outlives this composition.
    var offset by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { ROW.toPx() }
    fun save() {
        saving = order.map { it.key }
        onOrder(order.map { it.key })
    }
    // The ensemble shows on each piece only when the pieces come from more than one. Else every row says the same. A
    // gone piece or a name has no ensemble to count.
    val mixed = order.filter { it.file != null }.map { it.ensembleId }.distinct().size > 1

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxSize().padding(padding).padding(Space.s4)) {
            SetlistTitle(name, shareFailed, onBack, onShare, onRename, onDelete)
            SetlistButtons(canPlay = !pieces.isNullOrEmpty(), onPlay = onPlay, onAdd = onAdd)
            PlayProblemText(problem, empty = pieces?.isEmpty() == true)
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                PieceRows(
                    order = order,
                    dragging = dragging,
                    offset = { offset },
                    downloading = downloading,
                    mixed = mixed,
                    onRemove = onRemove,
                    onRename = onRenameFile,
                    pickPart = pickPart,
                    onMove = { index, to ->
                        order = order.moved(index, to)
                        save()
                    },
                    onDragStart = { key ->
                        dragging = key
                        offset = 0f
                    },
                    onDrag = { key, y ->
                        offset += y
                        // Past half a row, the piece takes the place of its neighbour.
                        val at = order.indexOfFirst { it.key == key }
                        if (offset > rowPx / 2 && at < order.lastIndex) {
                            order = order.moved(at, at + 1)
                            offset -= rowPx
                        } else if (offset < -rowPx / 2 && at > 0) {
                            order = order.moved(at, at - 1)
                            offset += rowPx
                        }
                    },
                    onDragStop = {
                        dragging = null
                        offset = 0f
                        // What changed during my drag arrives now, when the order is stored. Gone pieces go, new ones
                        // go at the end. Dropped where it was, with no order of mine pending: nothing to store.
                        val byKey = stored.associateBy { it.key }
                        val kept = order.mapNotNull { byKey[it.key] }
                        order = kept + stored.filter { piece -> kept.none { it.key == piece.key } }
                        if (saving != null || order.map { it.key } != stored.map { it.key }) save()
                    },
                )
            }
        }
    }
}

/**
 * The [stored] pieces in the order to show. This is [saving], the order that I gave last, while the stored order is
 * still the old order of the same pieces (with the new names of the stored pieces, and so on). Else it is [stored].
 */
private fun ordered(stored: List<SetlistPiece>, saving: List<PieceKey>?): List<SetlistPiece> {
    val keys = stored.map { it.key }
    if (saving == null || keys == saving || keys.toSet() != saving.toSet()) return stored
    val byKey = stored.associateBy { it.key }
    return saving.map { byKey.getValue(it) }
}

/** The dialogues that the setlist opens: rename the file of a piece, add pieces, rename or delete the setlist. */
@Composable
private fun SetlistDialogs(
    viewModel: SetlistViewModel,
    name: String,
    pieces: List<SetlistPiece>?,
    renamingFile: String?,
    adding: Boolean,
    renaming: Boolean,
    deleting: Boolean,
    onCloseRenamingFile: () -> Unit,
    onCloseAdding: () -> Unit,
    onCloseRenaming: () -> Unit,
    onCloseDeleting: () -> Unit,
    onDeleted: () -> Unit,
) {
    renamingFile?.let { fileId ->
        // Only after the pieces are loaded. Back after the process ended, they are not loaded yet.
        pieces?.let { list ->
            val file = list.firstOrNull { it.fileId == fileId }?.file
            if (file == null) {
                LaunchedEffect(fileId) { onCloseRenamingFile() } // Gone meanwhile.
            } else {
                RenameFile(file, viewModel.names, onSave = { name, parts ->
                    viewModel.renameFile(fileId, name, parts)
                    onCloseRenamingFile()
                }, onCancel = onCloseRenamingFile)
            }
        }
    }
    if (adding) {
        // Only while I choose. Every part of every ensemble, sorted, is not worth an update during a sync.
        val candidates by viewModel.candidates.collectAsStateWithLifecycle()
        AddPieces(candidates, onAdd = { ids ->
            onCloseAdding()
            viewModel.add(ids)
        }, onCancel = onCloseAdding)
    }
    if (renaming) {
        NameDialog(
            stringResource(
                R.string.rename_setlist,
            ),
            name,
            stringResource(R.string.rename),
            onDone = {
                onCloseRenaming()
                viewModel.rename(it)
            },
            onCancel = onCloseRenaming,
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = onCloseDeleting,
            title = { Text(stringResource(R.string.delete_title, name)) },
            text = { Text(stringResource(R.string.delete_setlist_text)) },
            confirmButton = {
                TextButton(onClick = {
                    onCloseDeleting()
                    viewModel.delete(onDeleted)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = onCloseDeleting) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The setlist's name, with Back before it and a menu after it: Share, Rename, Delete. Under it, why Share failed. */
@Composable
private fun SetlistTitle(
    name: String,
    shareFailed: Boolean,
    onBack: () -> Unit,
    onShare: (() -> Unit)?,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Back to where I came from: the library or an ensemble.
            AppBackButton(onBack, stringResource(R.string.back))
            Text(
                name,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // In a menu, so the name keeps its space in a narrow window. Share sends the names of the pieces to another
            // player, as a small file. They open it with their own parts.
            MoreMenu(
                stringResource(R.string.more_for, name),
                listOfNotNull(
                    onShare?.let { stringResource(R.string.share) to it },
                    stringResource(R.string.rename) to onRename,
                    stringResource(R.string.delete) to onDelete,
                ),
            )
        }
        if (shareFailed) Text(stringResource(R.string.share_failed), color = MaterialTheme.colorScheme.error)
    }
}

/** Play, once there is a piece to play, and Add pieces. */
@Composable
private fun SetlistButtons(canPlay: Boolean, onPlay: () -> Unit, onAdd: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Space.s2),
        modifier = Modifier.padding(vertical = Space.s3),
    ) {
        // From the first piece, and each turn goes straight into the next piece.
        if (canPlay) {
            PrimaryButton(
                onClick = onPlay,
            ) { Text(stringResource(R.string.play)) }
        }
        SecondaryButton(onClick = onAdd) { Text(stringResource(R.string.add_pieces)) }
    }
}

/** Why Play did not start, or which pieces it skipped. Under it, that the setlist is [empty]. */
@Composable
private fun PlayProblemText(problem: PlayProblem?, empty: Boolean) {
    val res = LocalResources.current
    when (problem) {
        null -> null
        PlayProblem.NoPieces -> stringResource(R.string.setlist_no_pieces)
        is PlayProblem.Skipped -> problem.skipped.joinToString("\n") { skippedText(res, it) }
    }?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (empty) Text(stringResource(R.string.no_pieces), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The pieces in [order]. I drag the handle of a piece to move it. The piece under my finger follows it by [offset]. */
@Composable
private fun PieceRows(
    order: List<SetlistPiece>,
    dragging: PieceKey?,
    offset: () -> Float,
    downloading: Set<String>,
    mixed: Boolean,
    onRemove: (PieceKey) -> Unit,
    onRename: (fileId: String) -> Unit,
    pickPart: (fileId: String) -> (() -> Unit)?,
    onMove: (index: Int, to: Int) -> Unit,
    onDragStart: (PieceKey) -> Unit,
    onDrag: (PieceKey, y: Float) -> Unit,
    onDragStop: () -> Unit,
) {
    order.forEachIndexed { index, piece ->
        key(piece.key) {
            val dragged = dragging == piece.key
            PieceRow(
                downloading = piece.fileId in downloading,
                number = index + 1,
                piece = piece,
                mixed = mixed,
                onRemove = { onRemove(piece.key) },
                onRename = { onRename(piece.fileId) },
                onPickPart = pickPart(piece.fileId),
                onMove = { to -> onMove(index, to) },
                last = order.lastIndex,
                index = index,
                handle = {
                    DragHandle(
                        Modifier.pointerInput(piece.key) {
                            detectDragGestures(
                                onDragStart = { onDragStart(piece.key) },
                                onDrag = { change, amount ->
                                    change.consume()
                                    onDrag(piece.key, amount.y)
                                },
                                onDragEnd = onDragStop,
                                onDragCancel = onDragStop,
                            )
                        },
                    )
                },
                modifier = Modifier
                    .zIndex(if (dragged) 1f else 0f)
                    .graphicsLayer { translationY = if (dragged) offset() else 0f },
            )
        }
    }
}

@Composable
private fun PieceRow(
    downloading: Boolean,
    number: Int,
    piece: SetlistPiece,
    mixed: Boolean,
    index: Int,
    last: Int,
    onRemove: () -> Unit,
    onRename: () -> Unit,
    onPickPart: (() -> Unit)?,
    onMove: (Int) -> Unit,
    handle: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val file = piece.file
    val moveUp = stringResource(R.string.move_up)
    val moveDown = stringResource(R.string.move_down)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = ROW) // Taller with large text. A second line that is cut in half helps no one.
            .semantics {
                customActions = listOfNotNull(
                    CustomAccessibilityAction(moveUp) {
                        onMove(index - 1)
                        true
                    }.takeIf { index > 0 },
                    CustomAccessibilityAction(moveDown) {
                        onMove(index + 1)
                        true
                    }.takeIf { index < last },
                )
            },
    ) {
        handle()
        Text(
            count(LocalResources.current, number),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.width(32.dp),
        )
        PieceName(piece, downloading, mixed, onPickPart, Modifier.weight(1f))
        PieceMenu(file?.shownName ?: piece.name?.title, file != null, onRemove, onRename, onPickPart)
    }
}

/**
 * The name of the piece. Under it, why it cannot be played, or else its ensemble (when mixed) and folders. A piece that
 * is only a name says that I have no part for it, or that I can pick my part now ([onPickPart]).
 */
@Composable
private fun PieceName(
    piece: SetlistPiece,
    downloading: Boolean,
    mixed: Boolean,
    onPickPart: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val file = piece.file
    val pick = stringResource(R.string.pick_your_part)
    // A tap on a piece that is only a name picks my part, as the menu does.
    Column(
        modifier = modifier.then(onPickPart?.let { Modifier.clickable(onClickLabel = pick, onClick = it) } ?: Modifier),
    ) {
        Text(
            file?.shownName ?: piece.name?.title ?: stringResource(R.string.no_longer_in_drive),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val note = when {
            piece.name != null -> if (onPickPart != null) pick else stringResource(R.string.not_in_your_parts)

            file == null -> null

            file.removed -> stringResource(R.string.removed_from_drive)

            file.localMd5 == null -> if (downloading) {
                stringResource(R.string.downloading)
            } else {
                stringResource(
                    device().pick(
                        R.string.not_on_this_tablet,
                        R.string.not_on_this_phone,
                        R.string.not_on_this_device,
                    ),
                )
            }

            else -> (
                listOfNotNull(
                    piece.ensembleName.takeIf { mixed },
                ) + file.folders
                ).takeIf { it.isNotEmpty() }?.joinToString(" / ")
        }
        note?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A piece's menu, for the piece [name] (null when its file is gone): Rename its file (only when it [hasFile]), or pick
 * my part for a piece that is only a name. Remove from setlist.
 */
@Composable
private fun PieceMenu(
    name: String?,
    hasFile: Boolean,
    onRemove: () -> Unit,
    onRename: () -> Unit,
    onPickPart: (() -> Unit)?,
) {
    MoreMenu(
        name?.let { stringResource(R.string.more_for, it) } ?: stringResource(R.string.more_for_piece),
        // A piece whose file is gone has no name left to give.
        listOfNotNull(
            (stringResource(R.string.rename) to onRename).takeIf { hasFile },
            onPickPart?.let { stringResource(R.string.pick_your_part) to it },
            stringResource(R.string.remove_from_setlist) to onRemove,
        ),
    )
}

/** The handle: three lines. I drag it to move the piece. */
@Composable
private fun DragHandle(modifier: Modifier) {
    val dragToMove = stringResource(R.string.drag_to_move)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(TouchTarget).semantics { contentDescription = dragToMove },
    ) {
        // The description is on the box. The icon itself is only for the eye.
        Icon(VoltiIcons.DragHandle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The parts to add, from every ensemble, each with its ensemble (first the one where I made the setlist). It shows
 * my parts or all parts, and a search through them. Ticked parts go at the end, in the order shown.
 */
@Composable
private fun AddPieces(candidates: List<PartIn>, onAdd: (List<PieceKey>) -> Unit, onCancel: () -> Unit) {
    // My parts, unless I have none. Until I pick, also while they load.
    var picked by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val all = picked ?: candidates.none { it.file.mine }
    var ticked by rememberSaveable { mutableStateOf(emptyList<String>()) } // "ensembleId:fileId": saveable.
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(candidates, query, all) {
        when {
            query.isNotBlank() -> searchEverywhere(candidates, query)

            // Through every part, mine first.
            all -> candidates

            else -> candidates.filter { it.file.mine }
        }
    }
    fun PartIn.id() = "${file.ensembleId}:${file.fileId}"
    AlertDialog(
        onDismissRequest = onCancel,
        // A tap beside the dialogue does not throw away my ticks or my search (#142).
        properties = DialogProperties(dismissOnClickOutside = ticked.isEmpty() && query.isEmpty()),
        title = { Text(stringResource(R.string.add_pieces)) },
        text = {
            Column {
                SearchField(
                    query,
                    { query = it },
                    stringResource(R.string.search_every_ensemble),
                    Modifier.padding(bottom = Space.s2),
                )
                if (query.isBlank()) MineOrAllChips(all, { picked = it })
                if (shown.isEmpty()) {
                    Text(
                        if (query.isNotBlank()) {
                            stringResource(
                                R.string.nothing_found,
                                query,
                            )
                        } else {
                            stringResource(R.string.nothing_left_to_add)
                        },
                        modifier = Modifier.padding(top = Space.s4),
                    )
                }
                LazyColumn {
                    items(shown, key = { it.id() }) { part ->
                        val file = part.file
                        CheckRow(
                            file.shownName,
                            detail = (listOf(part.ensemble) + file.folders).joinToString(" / "),
                            checked = part.id() in ticked,
                            onChange = { ticked = if (it) ticked + part.id() else ticked - part.id() },
                        )
                    }
                }
            }
        },
        confirmButton = {
            // In the order shown, also parts that I ticked before a search hid them.
            val keys = candidates.filter { it.id() in ticked }.map { PieceKey(it.file.ensembleId, it.file.fileId) }
            TextButton(onClick = { onAdd(keys) }, enabled = keys.isNotEmpty()) {
                Text(pluralStringResource(R.plurals.add_count, keys.size, count(LocalResources.current, keys.size)))
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onDone: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onCancel,
        // A tap beside the dialogue does not throw away what I typed (#142).
        properties = DialogProperties(dismissOnClickOutside = name == initial),
        title = { Text(title) },
        text = {
            OutlinedTextField(
                colors = fieldColors(),
                value = name,
                onValueChange = { name = it.oneLine() },
                label = { Text(stringResource(R.string.setlist_name_label)) },
                singleLine = true,
                // Enter does what the button does (android.md).
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onDone(name) }),
            )
        },
        confirmButton = { TextButton(onClick = { onDone(name) }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

@ComponentPreviews
@Composable
internal fun PieceRowPreview() = PreviewSurface {
    fun piece(position: Int, name: String?, here: Boolean = true) = SetlistPiece(
        1,
        "f$position",
        position,
        "Harmonieorkest",
        name?.let {
            EnsembleFile(
                1,
                "f$position",
                null,
                "$it.pdf",
                listOf("Kerstconcert"),
                "1".repeat(32),
                1,
                localMd5 = if (here) "1".repeat(32) else null,
            )
        },
    )
    listOf(
        piece(0, "Kerstmedley - Hoorn 1"),
        piece(1, "Stille Nacht - Hoorn 1", here = false),
        piece(2, null),
        SetlistPiece(0, "title:preview", 3, null, null, SharedPiece("Harbour Lights")),
    ).forEachIndexed { i, p ->
        PieceRow(
            downloading = false, number = i + 1, piece = p, mixed = true, index = i, last = 3,
            onRemove = {}, onRename = {}, onPickPart = null, onMove = {}, handle = { DragHandle(Modifier) },
        )
    }
}

/**
 * Pick my part for [fileId], a piece that is only a name, from the parts in [named]. Nothing while they load (after
 * process death too). Closed when the piece got a part meanwhile, or its parts are gone.
 */
@Composable
private fun PickPartFor(
    fileId: String,
    pieces: List<SetlistPiece>?,
    named: Map<String, List<PartIn>>?,
    onPick: (named: PieceKey, part: PieceKey) -> Unit,
    onClose: () -> Unit,
) {
    if (pieces == null || named == null) return
    val piece = pieces.firstOrNull { it.fileId == fileId }
    val name = piece?.name
    val parts = named[fileId]
    if (name == null || parts == null) {
        LaunchedEffect(fileId) { onClose() }
        return
    }
    PickPart(name.title, parts, onPick = { onPick(piece.key, PieceKey(it.file.ensembleId, it.file.fileId)) }, onClose)
}

/** The [parts] that have the title [title]. I tap mine. */
@Composable
internal fun PickPart(title: String, parts: List<PartIn>, onPick: (PartIn) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.your_part_for, title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                parts.forEach { part ->
                    ListItemRow(
                        part.file.shownName,
                        onClick = {
                            onClose()
                            onPick(part)
                        },
                        detail = part.ensemble,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
