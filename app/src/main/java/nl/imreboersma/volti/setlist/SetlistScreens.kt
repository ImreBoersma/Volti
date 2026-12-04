package nl.imreboersma.volti.setlist

import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import nl.imreboersma.volti.ui.count
import nl.imreboersma.volti.ui.device
import nl.imreboersma.volti.ui.skippedText
import nl.imreboersma.volti.ui.theme.MaxContentWidth
import java.text.DateFormat
import java.util.Date

/** How many setlists show before "All 7 setlists": the newest, so the scores stay in view. */
private const val SHOWN_SETLISTS = 3

/**
 * Setlists, the newest first, and a way to make one: in the library all of them, in an ensemble's screen (above or
 * beside its parts) those made there or holding its parts. The three newest show; the rest unfold. A row opens its
 * setlist.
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
    if (list.isEmpty() && !showEmpty) return // An empty library: nothing to make a setlist from yet.
    val locale = LocalConfiguration.current.locales[0]
    // Where it opens a pane (beside the parts) or follows a title: little room above it, so the panes line up.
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
 * The name of a new setlist, asked after New setlist. Not in [SetlistsSection]: that moves when the tablet turns, and
 * the dialogue would forget what I typed.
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

/** Under the setlists: "All 7 setlists" (or "Fewer") when there are more than show, and New setlist. */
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

/** The height of a piece's row: dragging moves a piece one place per row. */
private val ROW = 64.dp

/**
 * A setlist: its pieces in the order I play them. A piece is moved by dragging its handle (or, with TalkBack, by its
 * Move up and Move down actions); the order is saved when it is let go.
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

    SetlistBody(
        name = setlist?.name.orEmpty(),
        pieces = pieces,
        downloading = downloading,
        problem = problem,
        onBack = onBack,
        onRename = { renaming = true },
        onDelete = { deleting = true },
        onPlay = { viewModel.play(onPlay) },
        onAdd = { adding = true },
        onOrder = { viewModel.order(it) },
        onRemove = { viewModel.remove(it) },
        onRenameFile = { renamingFile = it },
    )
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

/** The setlist on screen: its name and buttons, why Play didn't start, and its pieces, dragged into order. */
@Composable
private fun SetlistBody(
    name: String,
    pieces: List<SetlistPiece>?,
    downloading: Set<String>,
    problem: PlayProblem?,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onPlay: () -> Unit,
    onAdd: () -> Unit,
    onOrder: (List<PieceKey>) -> Unit,
    onRemove: (PieceKey) -> Unit,
    onRenameFile: (fileId: String) -> Unit,
) {
    // The order on screen: one state for the screen's life, so a drag always works on the current list. It follows
    // the stored order, except during a drag: an update then (a sync) mustn't move the piece under the finger. Not
    // on the drop either: the order before it is still the stored one, and the piece would jump back for a moment.
    var order by remember { mutableStateOf(emptyList<SetlistPiece>()) }
    var dragging by remember { mutableStateOf<PieceKey?>(null) }
    // The order I gave last, until it is stored: an update before that (a sync) mustn't put the old order back.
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
    // The ensemble on each piece only when they come from more than one: else it says the same on every row.
    val mixed = order.map { it.ensembleId }.distinct().size > 1

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxSize().padding(padding).padding(Space.s4)) {
            SetlistTitle(name = name, onBack = onBack, onRename = onRename, onDelete = onDelete)
            SetlistButtons(canPlay = !pieces.isNullOrEmpty(), onPlay = onPlay, onAdd = onAdd)
            problem?.let { PlayProblemText(it) }
            if (pieces?.isEmpty() == true) {
                Text(stringResource(R.string.no_pieces), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                PieceRows(
                    order = order,
                    dragging = dragging,
                    offset = { offset },
                    downloading = downloading,
                    mixed = mixed,
                    onRemove = onRemove,
                    onRename = onRenameFile,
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
                        // Past half a row: the piece takes its neighbour's place.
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
                        // What changed while I dragged comes in now, as the order is stored: gone pieces go, new ones
                        // at the end. Dropped where it was, with no order of mine on its way: nothing to store.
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
 * The [stored] pieces in the order to show: [saving], the order I gave last, while the stored one is still the
 * old order of the same pieces (with the stored pieces' new names and the like); else [stored] itself.
 */
private fun ordered(stored: List<SetlistPiece>, saving: List<PieceKey>?): List<SetlistPiece> {
    val keys = stored.map { it.key }
    if (saving == null || keys == saving || keys.toSet() != saving.toSet()) return stored
    val byKey = stored.associateBy { it.key }
    return saving.map { byKey.getValue(it) }
}

/** The dialogues the setlist opens: renaming a piece's file, adding pieces, renaming or deleting the setlist. */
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
        // Only once the pieces are in: back after the process ended, they are still loading.
        pieces?.let { list ->
            val file = list.firstOrNull { it.fileId == fileId }?.file
            if (file == null) {
                LaunchedEffect(fileId) { onCloseRenamingFile() } // Gone meanwhile.
            } else {
                RenameFile(file, onSave = { name ->
                    viewModel.renameFile(fileId, name)
                    onCloseRenamingFile()
                }, onCancel = onCloseRenamingFile)
            }
        }
    }
    if (adding) {
        // Only while choosing: every part of every ensemble, sorted, isn't worth keeping up to date during a sync.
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

/** The setlist's name, with Back before it and Rename and Delete after it. */
@Composable
private fun SetlistTitle(name: String, onBack: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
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
        TextButton(onClick = onRename) { Text(stringResource(R.string.rename)) }
        TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
    }
}

/** Play, once there is a piece to play, and Add pieces. */
@Composable
private fun SetlistButtons(canPlay: Boolean, onPlay: () -> Unit, onAdd: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Space.s2),
        modifier = Modifier.padding(vertical = Space.s3),
    ) {
        // From the first piece on, turning straight into the next.
        if (canPlay) {
            PrimaryButton(
                onClick = onPlay,
            ) { Text(stringResource(R.string.play)) }
        }
        SecondaryButton(onClick = onAdd) { Text(stringResource(R.string.add_pieces)) }
    }
}

/** Why Play didn't start, or which pieces it passed over. */
@Composable
private fun PlayProblemText(problem: PlayProblem) {
    val text = when (problem) {
        PlayProblem.NoPieces -> stringResource(R.string.setlist_no_pieces)

        is PlayProblem.Skipped -> problem.skipped.map { skip ->
            skippedText(
                LocalResources.current,
                skip,
            )
        }.joinToString("\n")
    }
    Text(text, color = MaterialTheme.colorScheme.error)
}

/** The pieces in [order], each moved by dragging its handle: the one under my finger follows it by [offset]. */
@Composable
private fun PieceRows(
    order: List<SetlistPiece>,
    dragging: PieceKey?,
    offset: () -> Float,
    downloading: Set<String>,
    mixed: Boolean,
    onRemove: (PieceKey) -> Unit,
    onRename: (fileId: String) -> Unit,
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
            .heightIn(min = ROW) // Taller with large text: a second line cut in half helps no one.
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
        PieceName(piece, downloading, mixed, Modifier.weight(1f))
        PieceMenu(file, onRemove, onRename)
    }
}

/** The piece's name, and under it why it can't be played, or else its ensemble (when mixed) and folders. */
@Composable
private fun PieceName(piece: SetlistPiece, downloading: Boolean, mixed: Boolean, modifier: Modifier = Modifier) {
    val file = piece.file
    Column(modifier = modifier) {
        Text(
            file?.shownName ?: stringResource(R.string.no_longer_in_drive),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val note = when {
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

/** A piece's menu: Rename its file, Remove from setlist. */
@Composable
private fun PieceMenu(file: EnsembleFile?, onRemove: () -> Unit, onRename: () -> Unit) {
    MoreMenu(
        if (file == null) {
            stringResource(
                R.string.more_for_piece,
            )
        } else {
            stringResource(R.string.more_for, file.shownName)
        },
        // A piece whose file is gone has no name left to give.
        listOfNotNull(
            (stringResource(R.string.rename) to onRename).takeIf { file != null },
            stringResource(R.string.remove_from_setlist) to onRemove,
        ),
    )
}

/** The handle: three lines, dragged to move the piece. */
@Composable
private fun DragHandle(modifier: Modifier) {
    val dragToMove = stringResource(R.string.drag_to_move)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(TouchTarget).semantics { contentDescription = dragToMove },
    ) {
        // Described on the box: the icon itself is for the eye only.
        Icon(VoltiIcons.DragHandle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The parts to add, from every ensemble, each with its ensemble (the one the setlist was made in first): my parts, or
 * everything, and a search through them. Ticked ones go at the end, in the order shown.
 */
@Composable
private fun AddPieces(candidates: List<PartIn>, onAdd: (List<PieceKey>) -> Unit, onCancel: () -> Unit) {
    // My parts unless I have none; until I pick, also while they load.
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
            // In the order shown, also ones ticked before a search hid them.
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
        title = { Text(title) },
        text = {
            OutlinedTextField(
                colors = fieldColors(),
                value = name,
                onValueChange = { name = it },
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
    ).forEachIndexed { i, p ->
        PieceRow(
            downloading = false, number = i + 1, piece = p, mixed = true, index = i, last = 2,
            onRemove = {}, onRename = {}, onMove = {}, handle = { DragHandle(Modifier) },
        )
    }
}
