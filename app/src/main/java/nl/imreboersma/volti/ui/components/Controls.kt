package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.imreboersma.volti.R
import nl.imreboersma.volti.ui.theme.BauhausBlue
import nl.imreboersma.volti.ui.theme.BlueLight
import nl.imreboersma.volti.ui.theme.Ochre
import nl.imreboersma.volti.ui.theme.YellowLight

/**
 * What is new about a part, or how many parts are ("New", "Changed", "2 new"): a word, outlined. Blue for new, ochre
 * (yellow on ink) for changed, and for a name in Rename that OCR read and that I must check. Red is for errors only. Not filled, because a filled chip next to it ("Your part") is
 * a control that is on, and this is not a control.
 */
@Composable
fun StatusLabel(text: String, modifier: Modifier = Modifier, status: Status = Status.New) {
    val onCream = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val color = when (status) {
        Status.New -> if (onCream) BauhausBlue else BlueLight
        Status.Changed -> if (onCream) Ochre else YellowLight
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        modifier = modifier
            .border(1.dp, color, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = Space.s2, vertical = Space.s1),
    )
}

/** A search over a list, with Clear when I have typed something. [modifier]: focus and similar, from the screen. */
@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = { onQuery(it.oneLine()) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) TextButton(onClick = { onQuery("") }) { Text(stringResource(R.string.clear)) }
        },
        colors = fieldColors(),
        modifier = modifier.fillMaxWidth(),
    )
}

/** `singleLine` is only the layout: a return that I paste, or that a keyboard sends, stays in the text without this. */
fun String.oneLine() = replace(RETURNS, " ")

private val RETURNS = Regex("\\R+") // Also the line and paragraph separators that pasted text can have.

/** My parts, or every part: the same two chips wherever parts are listed. */
@Composable
fun MineOrAllChips(showAll: Boolean, onShowAll: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), modifier = modifier) {
        ToggleChip(!showAll, { onShowAll(false) }, stringResource(R.string.your_parts))
        ToggleChip(showAll, { onShowAll(true) }, stringResource(R.string.all_parts))
    }
}

/** The name of a section of a screen: a heading, so TalkBack can jump from one to the next. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier, top: Dp = Space.s6) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = top, bottom = Space.s2).semantics { heading() },
    )
}

/**
 * A line that says how something stands ("Signed out of Google Drive.", "Synced 4 min ago") and, if there is one, the
 * one thing to do about it. [action] is filled when Volti expects me to do it (sign in), else outlined (try again).
 */
@Composable
fun StatusLine(
    text: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    filled: Boolean = true,
    onAction: () -> Unit = {
    },
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s4),
        modifier = modifier,
    ) {
        Text(text, modifier = Modifier.weight(1f, fill = false))
        action?.let {
            if (filled) {
                PrimaryButton(
                    onClick = onAction,
                ) { Text(it) }
            } else {
                SecondaryButton(onClick = onAction) { Text(it) }
            }
        }
    }
}

@ComponentPreviews
@Composable
internal fun ControlsPreview() = PreviewSurface {
    SectionHeading("Ensembles")
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
        StatusLabel("New")
        StatusLabel("Changed", status = Status.Changed)
        StatusLabel("2 new")
    }
    SearchField(
        "farandole",
        onQuery = {},
        placeholder = "Search every ensemble",
        modifier = Modifier.padding(vertical = Space.s2),
    )
    MineOrAllChips(showAll = false, onShowAll = {})
    StatusLine(
        "Signed out of Google Drive.",
        action = "Sign in to Google Drive",
        modifier = Modifier.padding(vertical = Space.s3),
    )
    StatusLine("Couldn't reach Google Drive. Synced 2 hours ago.", action = "Try again", filled = false)
}

/**
 * A chip that is on or off ("Your part", "All parts"). On: filled ink (cream on the dark theme) with a check in front,
 * so it says so without colour, and not in the blue of actions or of "New". Off: a dark outline and ink words.
 * [tickOnly]: only the check, also when off, where the words take the room of more important text. Then filled or
 * outlined says it. The words stay its label.
 */
@Composable
fun ToggleChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    tickOnly: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        // The check in the place of the words, so it is in the middle of the chip.
        label = { if (tickOnly) Icon(VoltiIcons.Check, contentDescription = null) else Text(label) },
        leadingIcon = if (selected && !tickOnly) {
            { Icon(VoltiIcons.Check, contentDescription = null) } // The chip's state says it to TalkBack.
        } else {
            null
        },
        colors = FilterChipDefaults.filterChipColors(
            labelColor = scheme.onSurface,
            selectedContainerColor = scheme.secondaryContainer,
            selectedLabelColor = scheme.onSecondaryContainer,
            selectedLeadingIconColor = scheme.onSecondaryContainer,
        ),
        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected, borderColor = scheme.outline),
        modifier = if (tickOnly) modifier.semantics { contentDescription = label } else modifier,
    )
}

/**
 * A text field's colours: filled as the lists' cards, with a dark outline, so the place to type is clear against the
 * screen around it. Not white, because white is too stark on the cream.
 */
@Composable
fun fieldColors(): TextFieldColors {
    val field = MaterialTheme.colorScheme.surfaceContainer
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = field,
        unfocusedContainerColor = field,
        disabledContainerColor = field,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    )
}
