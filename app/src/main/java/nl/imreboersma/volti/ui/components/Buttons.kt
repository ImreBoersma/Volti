package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The app's back button, before a screen's title: always there, unlike the reader's, which hides itself so it
 * doesn't cover the music.
 */
@Composable
fun AppBackButton(onBack: () -> Unit, description: String, modifier: Modifier = Modifier) {
    IconButton(onClick = onBack, modifier = modifier) {
        Icon(VoltiIcons.ArrowBack, contentDescription = description)
    }
}

/**
 * The ⋮ at the end of a file's row: what I can do with it besides opening it, so the row keeps room for its name.
 * [items]: label and action. Drawn, as there is no icon library.
 */
@Composable
fun MoreMenu(description: String, items: List<Pair<String, () -> Unit>>, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) } // Still open after a rotation.
    Box(modifier = modifier) {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = description }) {
            // Described on the button: the icon itself is for the eye only.
            Icon(VoltiIcons.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    action()
                })
            }
        }
    }
}

@ComponentPreviews
@Composable
internal fun ButtonsPreview() = PreviewSurface {
    Row {
        AppBackButton(onBack = {}, description = "Back to the library")
        MoreMenu("More for Bolero - Hoorn 1", listOf("Rename" to {}, "Delete" to {}))
    }
}

/**
 * The main action on a screen, filled. Disabled, it is a solid dim fill with dark text rather than Material's faded
 * one, so it still reads, and can be told apart from the screen by more than its colour.
 */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        content = content,
    )
}

/** A second action beside a [PrimaryButton], or one on its own: outlined in ink, its words in ink, full contrast. */
@Composable
fun SecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        border = BorderStroke(SECONDARY_BORDER, if (enabled) ink else MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = ink),
        content = content,
    )
}

/** The outline of a [SecondaryButton]: heavier than Material's, so it holds its own next to a filled button. */
private val SECONDARY_BORDER = 1.5.dp
