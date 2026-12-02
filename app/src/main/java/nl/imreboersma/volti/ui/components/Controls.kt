package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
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
 * (yellow on ink) for changed: red is for errors only. Not filled: a filled chip right beside it ("Your part") is a
 * control that is switched on, and this is none.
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

/** A search over a list, with Clear once something is typed. [modifier]: focus and the like, from the screen. */
@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(placeholder) },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) TextButton(onClick = { onQuery("") }) { Text(stringResource(R.string.clear)) }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

/** My parts, or every part: the same two chips wherever parts are listed. */
@Composable
fun MineOrAllChips(showAll: Boolean, onShowAll: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), modifier = modifier) {
        FilterChip(
            selected = !showAll,
            onClick = { onShowAll(false) },
            label = { Text(stringResource(R.string.your_parts)) },
        )
        FilterChip(
            selected = showAll,
            onClick = { onShowAll(true) },
            label = { Text(stringResource(R.string.all_parts)) },
        )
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
 * one thing to do about it: [action] filled when it is what I'm expected to do (sign in), else outlined (try again).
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
            if (filled) Button(onClick = onAction) { Text(it) } else OutlinedButton(onClick = onAction) { Text(it) }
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
