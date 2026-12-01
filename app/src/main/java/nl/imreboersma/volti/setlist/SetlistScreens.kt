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
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.ListItemRow
import nl.imreboersma.volti.ui.components.MineOrAllChips
import nl.imreboersma.volti.ui.components.MoreMenu
import nl.imreboersma.volti.ui.components.NAME_LINES
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.SearchField
import nl.imreboersma.volti.ui.components.SectionHeading
import nl.imreboersma.volti.ui.components.Space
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
    showEmpty: Boolean = true,
    viewModel: SetlistsViewModel = viewModel(),
) {
    val setlists by viewModel.setlists.collectAsStateWithLifecycle()
    val all by viewModel.showAll.collectAsStateWithLifecycle()
    var naming by rememberSaveable { mutableStateOf(false) }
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
    (if (all) list else list.take(SHOWN_SETLISTS)).forEach { setlist ->
        ListItemRow(
            setlist.name,
            onClick = { onOpen(setlist.id) },
            onClickLabel = stringResource(R.string.open_setlist, setlist.name),
            detail = stringResource(
                R.string.setlist_made,
                DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(setlist.createdAt)),
            ),
        )
        HorizontalDivider()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        if (list.size > SHOWN_SETLISTS) {
            TextButton(
                onClick = { viewModel.showAll(!all) },
            ) {
                Text(
                    if (all) {
                        stringResource(
                            R.string.fewer,
                        )
                    } else {
                        pluralStringResource(
                            R.plurals.all_setlists,
                            list.size,
                            count(LocalResources.current, list.size),
                        )
                    },
                )
            }
        }
        OutlinedButton(onClick = { naming = true }) { Text(stringResource(R.string.new_setlist)) }
    }
    if (naming) {
        NameDialog(
            title = stringResource(R.string.new_setlist),
            initial = "",
            confirm = stringResource(R.string.make_it),
            onDone = { name ->
                naming = false
                viewModel.create(name, onOpen)
            },
            onCancel = { naming = false },
        )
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

    // The order on screen: one state for the screen's life, so a drag always works on the current list. It follows
    // the stored order, except during a drag: an update then (a sync) mustn't move the piece under the finger.
    var order by remember { mutableStateOf(emptyList<SetlistPiece>()) }
    var dragging by remember { mutableStateOf<PieceKey?>(null) }
    LaunchedEffect(pieces, dragging) { if (dragging == null) order = pieces.orEmpty() }
    var offset by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { ROW.toPx() }
    fun save() = viewModel.order(order.map { it.key })
    // The ensemble on each piece only when they come from more than one: else it says the same on every row.
    val mixed = order.map { it.ensembleId }.distinct().size > 1

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        Column(modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxSize().padding(padding).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Back to where I came from: the library or an ensemble.
                AppBackButton(onBack, stringResource(R.string.back))
                Text(
                    setlist?.name.orEmpty(),
                    style = MaterialTheme.typography.headlineLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.rename)) }
                TextButton(onClick = { deleting = true }) { Text(stringResource(R.string.delete)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                // From the first piece on, turning straight into the next.
                if (!pieces.isNullOrEmpty()) {
                    Button(
                        onClick = { viewModel.play(onPlay) },
                    ) { Text(stringResource(R.string.play)) }
                }
                OutlinedButton(onClick = { adding = true }) { Text(stringResource(R.string.add_pieces)) }
            }
            problem?.let {
                val text = when (it) {
                    PlayProblem.NoPieces -> stringResource(R.string.setlist_no_pieces)

                    is PlayProblem.Skipped -> it.skipped.map { skip ->
                        skippedText(
                            LocalResources.current,
                            skip,
                        )
                    }.joinToString("\n")
                }
                Text(text, color = MaterialTheme.colorScheme.error)
            }
            if (pieces?.isEmpty() == true) {
                Text(stringResource(R.string.no_pieces), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                order.forEachIndexed { index, piece ->
                    key(piece.key) {
                        val dragged = dragging == piece.key
                        PieceRow(
                            downloading = piece.fileId in downloading,
                            number = index + 1,
                            piece = piece,
                            mixed = mixed,
                            onRemove = { viewModel.remove(piece.key) },
                            onRename = { renamingFile = piece.fileId },
                            onMove = { to ->
                                order = order.moved(index, to)
                                save()
                            },
                            last = order.lastIndex,
                            index = index,
                            handle = {
                                DragHandle(
                                    Modifier.pointerInput(piece.key) {
                                        detectDragGestures(
                                            onDragStart = {
                                                dragging = piece.key
                                                offset = 0f
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                offset += amount.y
                                                // Past half a row: the piece takes its neighbour's place.
                                                val at = order.indexOfFirst { it.key == piece.key }
                                                if (offset > rowPx / 2 && at < order.lastIndex) {
                                                    order = order.moved(at, at + 1)
                                                    offset -= rowPx
                                                } else if (offset < -rowPx / 2 && at > 0) {
                                                    order = order.moved(at, at - 1)
                                                    offset += rowPx
                                                }
                                            },
                                            onDragEnd = {
                                                dragging = null
                                                offset = 0f
                                                save()
                                            },
                                            onDragCancel = {
                                                dragging = null
                                                offset = 0f
                                                save()
                                            },
                                        )
                                    },
                                )
                            },
                            modifier = Modifier
                                .zIndex(if (dragged) 1f else 0f)
                                .graphicsLayer { translationY = if (dragged) offset else 0f },
                        )
                    }
                }
            }
        }
    }
    renamingFile?.let { fileId ->
        // Only once the pieces are in: back after the process ended, they are still loading.
        pieces?.let { list ->
            val file = list.firstOrNull { it.fileId == fileId }?.file
            if (file == null) {
                LaunchedEffect(fileId) { renamingFile = null } // Gone meanwhile.
            } else {
                RenameFile(file, onSave = { name ->
                    viewModel.renameFile(fileId, name)
                    renamingFile = null
                }, onCancel = { renamingFile = null })
            }
        }
    }
    if (adding) {
        // Only while choosing: every part of every ensemble, sorted, isn't worth keeping up to date during a sync.
        val candidates by viewModel.candidates.collectAsStateWithLifecycle()
        AddPieces(candidates, onAdd = { ids ->
            adding = false
            viewModel.add(ids)
        }, onCancel = { adding = false })
    }
    if (renaming) {
        NameDialog(
            stringResource(
                R.string.rename_setlist,
            ),
            setlist?.name.orEmpty(),
            stringResource(R.string.rename),
            onDone = {
                renaming = false
                viewModel.rename(it)
            },
            onCancel = { renaming = false },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_title, setlist?.name.orEmpty())) },
            text = { Text(stringResource(R.string.delete_setlist_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    viewModel.delete(onDeleted)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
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
        Column(modifier = Modifier.weight(1f)) {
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
}

/** The handle: three lines, dragged to move the piece. */
@Composable
private fun DragHandle(modifier: Modifier) {
    val dragToMove = stringResource(R.string.drag_to_move)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(48.dp).semantics { contentDescription = dragToMove },
    ) {
        val ink = MaterialTheme.colorScheme.onSurfaceVariant
        Canvas(modifier = Modifier.size(24.dp)) {
            listOf(0.3f, 0.5f, 0.7f).forEach { y ->
                drawLine(
                    ink,
                    Offset(0f, size.height * y),
                    Offset(size.width, size.height * y),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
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
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
                LazyColumn {
                    items(shown, key = { it.id() }) { part ->
                        val file = part.file
                        val on = part.id() in ticked
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(value = on, role = Role.Checkbox) {
                                    ticked = if (it) ticked + part.id() else ticked - part.id()
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            Checkbox(checked = on, onCheckedChange = null)
                            Column(modifier = Modifier.padding(start = 8.dp)) {
                                Text(file.shownName, maxLines = NAME_LINES, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (listOf(part.ensemble) + file.folders).joinToString(" / "),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = NAME_LINES,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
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
