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
 * The back button of the app, before the title of a screen. It is always there, unlike the back button of the
 * reader. That one hides itself, so that it does not cover the music.
 */
@Composable
fun AppBackButton(onBack: () -> Unit, description: String, modifier: Modifier = Modifier) {
    IconButton(onClick = onBack, modifier = modifier) {
        Icon(VoltiIcons.ArrowBack, contentDescription = description)
    }
}

/**
 * The ⋮ at the end of the row of a file: what I can do with the file, other than open it. Thus the row keeps space
 * for its name. [items]: label and action. Drawn, because there is no icon library.
 */
@Composable
fun MoreMenu(description: String, items: List<Pair<String, () -> Unit>>, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) } // Still open after a rotation.
    Box(modifier = modifier) {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = description }) {
            // The description is on the button, because the icon itself is only for the eye.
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
 * The main action on a screen, filled. When disabled, it has a solid dim fill with dark text, not the faded fill of
 * Material. Thus I can still read it, and see it apart from the screen by more than its colour.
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

/** The outline of a [SecondaryButton]: heavier than that of Material, so it is not lost next to a filled button. */
private val SECONDARY_BORDER = 1.5.dp
