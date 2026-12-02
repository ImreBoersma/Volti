package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.imreboersma.volti.R
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.ui.device
import nl.imreboersma.volti.ui.theme.CreamFaded
import nl.imreboersma.volti.ui.theme.InkFaded

/** A sheet's place in what is being downloaded. */
enum class Download { Now, Waiting }

/** [fileId]'s download: now (whatever for: [downloading] holds them all), waiting its turn in the sync, or none. */
fun downloadOf(fileId: String, sync: SyncState, downloading: Set<String>): Download? = when {
    fileId in downloading -> Download.Now
    sync is SyncState.Downloading && fileId in sync.waiting -> Download.Waiting
    else -> null
}

/**
 * A PDF, with what changed about it and whether it is mine. One that isn't on the device yet is downloaded when I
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
) {
    val downloaded = file.localMd5 != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpen(file) }
            .padding(vertical = if (folders == null) Space.s4 else Space.s3),
    ) {
        // Not on the device yet: a cloud in front, and faded, so it shows at a glance and not by colour alone. TalkBack
        // reads the cloud as words; no text for it at the end, where it took the name's room on a phone.
        val faded = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) InkFaded else CreamFaded
        val notHere = stringResource(
            device().pick(R.string.not_on_this_tablet, R.string.not_on_this_phone, R.string.not_on_this_device),
        )
        Box(modifier = Modifier.padding(end = Space.s3).size(24.dp), contentAlignment = Alignment.Center) {
            if (!downloaded) Icon(VoltiIcons.Cloud, contentDescription = notHere, tint = faded)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                file.shownName,
                style = MaterialTheme.typography.bodyLarge,
                color = if (downloaded) Color.Unspecified else faded,
                maxLines = NAME_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            folders?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (downloaded) Color.Unspecified else faded,
                    maxLines = NAME_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Why it didn't open when I tapped it: here, by the part, not above the list.
            problem?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            // Under the name, not after it: at the end, a long status took the name's room on a phone.
            if (downloaded && file.removed) {
                Text(
                    stringResource(R.string.removed_from_drive),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            // The turning circle says it; in words for TalkBack. A word here took the name's room on a phone.
            download == Download.Now -> {
                val downloading = stringResource(R.string.downloading)
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp).semantics { contentDescription = downloading },
                    strokeWidth = 2.dp,
                )
            }

            // Quiet: it comes later in this sync. Only for one not here yet: one that is opens already.
            !downloaded && download == Download.Waiting ->
                Icon(
                    VoltiIcons.Download,
                    contentDescription = stringResource(R.string.waiting_to_download),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )

            !downloaded -> Unit

            // The cloud says it.
            file.removed -> Unit

            // Said under its name.
            file.changed -> StatusLabel(stringResource(R.string.changed), status = Status.Changed)

            new -> StatusLabel(stringResource(R.string.new_label))
        }
        FilterChip(
            selected = file.mine,
            onClick = { onMine(!file.mine) },
            label = { Text(stringResource(R.string.your_part)) },
            modifier = Modifier.padding(start = Space.s3),
        )
        // A Drive file comes and goes with the folder; only what I imported is mine to delete.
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
 * is from) under it, [detail] smaller below that (how it synced, when it was made); [trailing] at the end.
 */
@Composable
fun ListItemRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onClickLabel: String? = null,
    subtitle: String? = null,
    detail: String? = null,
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
 * A part to tick, with where it is under its name ([detail]; none at an ensemble's top): the whole row toggles, and is
 * at least a touch target high, also without the second line.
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
        )
        HorizontalDivider()
    }
    row(previewPart("Bolero - Hoorn 1", mine = true), false, null)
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
    ListItemRow("Your parts", onClick = {}, subtitle = "From every ensemble")
    HorizontalDivider()
    ListItemRow(
        "Koperensemble",
        onClick = {},
        subtitle = "Hoorn 1",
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
