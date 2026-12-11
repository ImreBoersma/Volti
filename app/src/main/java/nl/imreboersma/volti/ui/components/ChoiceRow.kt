package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import nl.imreboersma.volti.R

/**
 * A setting with a few choices. The row says the [label] and what I chose. A tap opens a dialogue where a tap on one
 * of the [choices] chooses it. [detail] tells in the dialogue what the setting does.
 */
@Composable
fun <T> ChoiceRow(
    label: String,
    chosen: T,
    choices: List<T>,
    name: @Composable (T) -> String,
    onPick: (T) -> Unit,
    detail: String? = null,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().clickable { choosing = true }.padding(vertical = Space.s3)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(
            name(chosen),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (!choosing) return
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(label) },
        text = {
            Column(modifier = Modifier.selectableGroup()) {
                detail?.let { Text(it, modifier = Modifier.padding(bottom = Space.s3)) }
                choices.forEach { choice ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = choice == chosen, role = Role.RadioButton) {
                                choosing = false
                                onPick(choice)
                            }
                            .padding(vertical = Space.s3),
                    ) {
                        RadioButton(selected = choice == chosen, onClick = null)
                        Text(name(choice), modifier = Modifier.padding(start = Space.s4))
                    }
                }
            }
        },
        // A tap on one makes the choice. The only button is the way out.
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@ComponentPreviews
@Composable
internal fun ChoiceRowPreview() = PreviewSurface {
    ChoiceRow("Toolbar", "Bottom", listOf("Bottom", "Left", "Right"), name = { it }, onPick = {})
}
