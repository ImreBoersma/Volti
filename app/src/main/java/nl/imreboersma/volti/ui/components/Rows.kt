package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.VoltiColour
import nl.imreboersma.volti.data.nameParts
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.db.NameParts
import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.ui.device
import nl.imreboersma.volti.ui.theme.CreamFaded
import nl.imreboersma.volti.ui.theme.InkFaded

/**
 * A PDF, with what changed about it and whether it is mine. Volti downloads one that is not on the device yet when I
 * open it.
 */
@Composable
fun PartRow(
    file: EnsembleFile,
    new: Boolean,
    folders: String?,
    download: Download?,
    onOpen: (EnsembleFile) -> Unit,
    onMine: (Boolean) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    problem: String? = null,
    colour: VoltiColour? = null,
    format: NameFormat = NameFormat.COMPOSER_TITLE_PART,
) {
    val downloaded = file.localMd5 != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpen(file) }
            .padding(vertical = if (folders == null) Space.s4 else Space.s3),
    ) {
        // Not on the device yet: faded, with a cloud in front of the name (PartText), so it shows at a glance and not by
        // colour alone. There is no text for it at the end, where it took the room of the name on a phone.
        val faded = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) InkFaded else CreamFaded
        PartText(file, folders, colour, problem, format, faded = if (downloaded) Color.Unspecified else faded)
        PartStatus(file, new, download)
        ToggleChip(
            file.mine,
            { onMine(!file.mine) },
            stringResource(R.string.your_part),
            Modifier.padding(start = Space.s3),
        )
        // A Drive file comes and goes with the folder. Only what I imported is mine to delete.
        MoreMenu(
            stringResource(R.string.more_for, file.shownName),
            listOfNotNull(
                stringResource(R.string.rename) to onRename,
                (stringResource(R.string.delete) to onDelete).takeIf { file.imported },
            ),
        )
    }
}

/** A folder in an ensemble, as a path reads: bold, with a trailing slash. */
@Composable
fun FolderRow(name: String, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text = "$name/",
        style = MaterialTheme.typography.bodyLarge,
        maxLines = NAME_LINES,
        overflow = TextOverflow.Ellipsis,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = Space.s4),
    )
}

/** Inside a folder, first: one folder up, to [parent] (the folder above, or the ensemble's name at its top). */
@Composable
fun UpRow(parent: String, onUp: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.up_to, parent),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.SemiBold,
        maxLines = NAME_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth().clickable(onClick = onUp).padding(vertical = Space.s4),
    )
}

/**
 * A row that opens something: an ensemble, a setlist, my parts. [title] in bold, [subtitle] (what I play, where it
 * is from) under it, [detail] smaller below that (how it synced, when it was made). [trailing] at the end.
 */
@Composable
fun ListItemRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onClickLabel: String? = null,
    subtitle: String? = null,
    detail: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s3),
        modifier = modifier.fillMaxWidth().clickable(
            onClickLabel = onClickLabel,
            onClick = onClick,
        ).padding(vertical = Space.s3),
    ) {
        leading?.invoke()
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = NAME_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = NAME_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            detail?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

private const val CLOUD = "cloud"

/**
 * The title of the piece, large, so that I find the piece first (#126). Under it, small: the composer, the arranger and
 * the instrument. The names of the parts that are here start at the left edge. A part that is not here has a small
 * cloud in the line of its title, so only its first line moves.
 */
@Composable
private fun PartName(file: EnsembleFile, format: NameFormat, faded: Color) {
    val parts = file.nameParts(format)
    val arranged = parts.arranger?.let { stringResource(R.string.arranged_by, it) }
    val under = listOfNotNull(parts.composer, arranged, parts.instrument).joinToString(" · ")
    val notHere = stringResource(
        device().pick(R.string.not_on_this_tablet, R.string.not_on_this_phone, R.string.not_on_this_device),
    )
    val here = file.localMd5 != null
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        buildAnnotatedString {
            if (!here) {
                appendInlineContent(CLOUD, notHere)
                append(" ")
            }
            append(parts.title)
        },
        style = MaterialTheme.typography.bodyLarge,
        color = faded,
        maxLines = NAME_LINES,
        overflow = TextOverflow.Ellipsis,
        inlineContent = mapOf(
            CLOUD to InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
                Icon(VoltiIcons.Cloud, null, Modifier.fillMaxSize(), tint = faded)
            },
        ),
        onTextLayout = { layout = it },
        // The whole name in one line, as I gave it, not the alternate text of the cloud that the string holds. The
        // cloud as words. Its layout stays readable, so a test can count its lines.
        modifier = Modifier.clearAndSetSemantics {
            text = AnnotatedString(file.shownName)
            if (!here) contentDescription = notHere
            getTextLayoutResult { layouts -> layout?.let(layouts::add) != null }
        },
    )
    if (under.isNotEmpty()) {
        Text(
            under,
            style = MaterialTheme.typography.bodySmall,
            color = faded.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant },
            maxLines = NAME_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A part's name, where it is, and what is wrong with it or about it: faded ([faded]) while it is not here yet. */
@Composable
private fun RowScope.PartText(
    file: EnsembleFile,
    folders: String?,
    colour: VoltiColour?,
    problem: String?,
    format: NameFormat,
    faded: Color,
) {
    Column(modifier = Modifier.weight(1f)) {
        PartName(file, format, faded)
        folders?.let {
            // The ensemble's colour in front, where the list holds more than one: which orchestra, at a glance.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.s2),
            ) {
                colour?.let { EnsembleDot(it) }
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = faded,
                    maxLines = NAME_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // Why it did not open when I tapped it: here, by the part, not above the list.
        problem?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        // Under the name, not after it. At the end, a long status took the room of the name on a phone.
        if (file.localMd5 != null && file.removed) {
            Text(
                stringResource(R.string.removed_from_drive),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** What happens with a part, after its name: downloading, waiting to download, changed, or new. */
@Composable
private fun PartStatus(file: EnsembleFile, new: Boolean, download: Download?) {
    when {
        // The spinner says it, in words for TalkBack. A word here took the room of the name on a phone.
        download == Download.Now -> {
            val downloading = stringResource(R.string.downloading)
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp).semantics { contentDescription = downloading },
                strokeWidth = 2.dp,
            )
        }

        // Quiet: it comes later in this sync. Only for a part that is not here yet. A part that is here opens already.
        file.localMd5 == null && download == Download.Waiting ->
            Icon(
                VoltiIcons.Download,
                contentDescription = stringResource(R.string.waiting_to_download),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )

        file.localMd5 == null -> Unit

        // The cloud says it.
        file.removed -> Unit

        // Said under its name.
        file.changed -> StatusLabel(stringResource(R.string.changed), status = Status.Changed)

        new -> StatusLabel(stringResource(R.string.new_label))
    }
}

/**
 * A short list on its own card: a lighter paper than the screen, with a line around it, so the list is clear against
 * the background. Rows go in [content], a divider between them.
 */
@Composable
fun ListCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = Space.s4),
        content = content,
    )
}

/**
 * One row of a long, lazy list, drawn as one [ListCard]. Each row draws its section of the card: the rounded top on the
 * [first], the rounded bottom on the [last], the sides on all. A lazy list in one card is not lazy any more, and a
 * list of parts can be hundreds long. A [selected] row (the open section beside its page) has a darker fill and a bar
 * at its start, so it is not shown by colour only.
 */
@Composable
fun Modifier.cardRow(first: Boolean, last: Boolean, selected: Boolean = false): Modifier {
    val scheme = MaterialTheme.colorScheme
    val fill = if (selected) scheme.surfaceContainerHighest else scheme.surfaceContainer
    val line = scheme.outlineVariant
    val bar = scheme.primary
    val corner = with(LocalDensity.current) { CARD_CORNER.toPx() }
    return drawBehind {
        val stroke = 1.dp.toPx()
        // The rounded rectangle of the card, longer than this row where the card continues, and cut to this row.
        val top = if (first) stroke / 2 else -2 * corner
        val bottom = if (last) size.height - stroke / 2 else size.height + 2 * corner
        clipRect {
            drawRoundRect(fill, Offset(0f, top), Size(size.width, bottom - top), CornerRadius(corner))
            drawRoundRect(
                line,
                Offset(stroke / 2, top),
                Size(size.width - stroke, bottom - top),
                CornerRadius(corner),
                style = Stroke(stroke),
            )
            if (selected) {
                val inset = Space.s2.toPx()
                drawRect(bar, Offset(stroke, inset), Size(SELECTED_BAR.toPx(), size.height - 2 * inset))
            }
        }
    }.padding(horizontal = Space.s4)
}

/** How wide the bar at the start of a selected card row is. */
private val SELECTED_BAR = 4.dp

/** A card's corners, as [ListCard]'s shape (Material's medium). */
private val CARD_CORNER = 12.dp

/** A setting that is on or off: the whole row toggles, with what it does under its name. */
@Composable
fun SwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s4),
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = Space.s3),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null) // The whole row toggles.
    }
}

/**
 * A part to tick, with its location under its name ([detail], none at the top of an ensemble). The whole row toggles.
 * It is at least a touch target high, also without the second line.
 */
@Composable
fun CheckRow(
    name: String,
    detail: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = TouchTarget)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = Space.s2),
    ) {
        Checkbox(checked = checked, onCheckedChange = null) // The whole row toggles.
        Column(modifier = Modifier.padding(start = Space.s2)) {
            Text(name, maxLines = NAME_LINES, overflow = TextOverflow.Ellipsis)
            detail?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = NAME_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** An md5 in hex, as a preview part's versions are written. */
private const val MD5_DIGITS = 32

private fun previewPart(
    name: String,
    here: Boolean = true,
    mine: Boolean = false,
    changed: Boolean = false,
    removed: Boolean = false,
) = EnsembleFile(
    1, name, null, "$name.pdf", listOf("Concert"), "1".repeat(MD5_DIGITS), 1,
    localMd5 = if (here) (if (changed) "2" else "1").repeat(MD5_DIGITS) else null,
    seenMd5 = if (here) "1".repeat(MD5_DIGITS) else null,
    mine = mine, removed = removed,
)

@ComponentPreviews
@Composable
internal fun PartRowPreview() = PreviewSurface {
    val row = @Composable { file: EnsembleFile, new: Boolean, download: Download? ->
        PartRow(
            file,
            new,
            file.folders.joinToString(" / "),
            download,
            onOpen = {},
            onMine = {},
            onRename = {},
            onDelete = {},
            colour = VoltiColour.Blue,
        )
        HorizontalDivider()
    }
    val arranged = NameParts("Bolero", "Ravel", "Smith", "Hoorn 1")
    row(previewPart("Ravel - Bolero - Hoorn 1", mine = true).copy(parts = arranged), false, null)
    row(previewPart("Farandole - Hoorn 1", mine = true, changed = true), false, null)
    row(previewPart("Er is nog zomer - Hoorn 1"), true, null)
    row(previewPart("Danse macabre - Hoorn 1", here = false), false, null)
    row(previewPart("Finlandia - Hoorn 1", here = false), false, Download.Now)
    row(previewPart("Hymne - Hoorn 1", here = false), false, Download.Waiting)
    row(previewPart("Mars der Medici - Hoorn 1", removed = true), false, null)
    row(
        previewPart("Bizet - L\'Arlésienne Suite nr. 2 - Farandole - Hoorn in F 1 en 2, met de lange naam uit de map"),
        false,
        null,
    )
}

@ComponentPreviews
@Composable
internal fun ListRowsPreview() = PreviewSurface {
    UpRow("Concert", onUp = {})
    HorizontalDivider()
    FolderRow("Kerstconcert", onOpen = {})
    HorizontalDivider()
    ListItemRow("Your parts", onClick = {}, subtitle = "From every ensemble", leading = { MyPartsBadge() })
    HorizontalDivider()
    ListItemRow(
        "Koperensemble",
        onClick = {},
        subtitle = "Hoorn 1",
        leading = { EnsembleBadge("Koperensemble", VoltiColour.Ochre) },
        detail = "Synced 4 min ago",
        trailing = { StatusLabel("2 new") },
    )
    HorizontalDivider()
    ListItemRow("Concert 14 December", onClick = {}, detail = "Made 2 Nov 2026")
    HorizontalDivider()
    SwitchRow(
        "Crop margins",
        "Leave out the white around the music, so the notes are bigger.",
        checked = true,
        onChange = {},
    )
    HorizontalDivider()
    CheckRow("Farandole - Hoorn 1", detail = null, checked = true, onChange = {})
    CheckRow("Stille Nacht - Hoorn 2", detail = "Harmonie / Kerstconcert", checked = false, onChange = {})
}

/** A long list as the screens draw it, one card of rows from [cardRow], and a short list on its [ListCard]. */
@ComponentPreviews
@Composable
internal fun CardRowsPreview() = PreviewSurface {
    val rows = listOf("Farandole", "Stille Nacht", "Hallelujah")
    rows.forEachIndexed { i, name ->
        Column(Modifier.cardRow(first = i == 0, last = i == rows.lastIndex)) {
            ListItemRow(name, onClick = {}, subtitle = "Hoorn 1")
            if (i < rows.lastIndex) HorizontalDivider()
        }
    }
    Spacer(Modifier.height(Space.s4))
    ListCard { ListItemRow("Language", onClick = {}, detail = "English") }
}
