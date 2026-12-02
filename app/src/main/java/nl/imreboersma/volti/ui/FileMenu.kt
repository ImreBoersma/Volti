package nl.imreboersma.volti.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.cleanName
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.ui.components.fieldColors

/**
 * My name for [file], one line in my own convention, starting from the one it has or its cleaned file name. Saving
 * it empty, or "Use the file name", goes back to the file's name: [onSave] gets null then.
 */
@Composable
fun RenameFile(file: EnsembleFile, onSave: (String?) -> Unit, onCancel: () -> Unit) {
    var name by rememberSaveable(file.fileId) { mutableStateOf(file.displayName ?: cleanName(file.name)) }
    fun save() = onSave(chosenName(file, name))
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            // Scrolls: a file name of thousands of characters mustn't push the buttons below out of reach.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    colors = fieldColors(),
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.rename_part_label)) },
                    singleLine = true,
                    // Enter does what Save does (android.md).
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
                // What it is called in Google Drive or where it came from: that stays as it is.
                Text(
                    stringResource(R.string.file_name, file.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (file.displayName != null) {
                    TextButton(
                        onClick = { onSave(null) },
                    ) { Text(stringResource(R.string.use_file_name)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = ::save) { Text(stringResource(R.string.rename)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * The name [typed] for [file] means: null (its file name, following renames in Drive) when empty or when it is the
 * file name itself. The cleaned name the dialogue starts from, saved as it is, is a name I chose: the list shows it.
 */
fun chosenName(file: EnsembleFile, typed: String): String? {
    val name = typed.trim()
    return name.takeUnless { it.isEmpty() || it == file.name }
}
