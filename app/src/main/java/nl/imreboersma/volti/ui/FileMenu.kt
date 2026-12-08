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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.cleanName
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.ui.components.fieldColors

/**
 * My name for [file], on one line in my own convention. It starts from the name the file has, or its cleaned file name.
 * If I save it empty, or tap "Use the file name", it returns to the name of the file, and [onSave] gets null. A part
 * without a name of my own gets the name from its first page, in my format, from [suggestions], unless I typed first.
 */
@Composable
fun RenameFile(file: EnsembleFile, suggestions: NameSuggestions, onSave: (String?) -> Unit, onCancel: () -> Unit) {
    var name by rememberSaveable(file.fileId) { mutableStateOf(file.displayName ?: cleanName(file.name)) }
    var typed by rememberSaveable(file.fileId) { mutableStateOf(false) }
    val suggestion by suggestions.state.collectAsStateWithLifecycle()
    // Only for a part without a name of my own: a name I chose is never replaced.
    val mine = suggestion?.takeIf { it.fileId == file.fileId && file.displayName == null }
    DisposableEffect(file.fileId) {
        suggestions.suggest(file)
        onDispose(suggestions::stop)
    }
    LaunchedEffect(mine?.name) { if (!typed) mine?.name?.let { name = it } }
    fun save() = onSave(chosenName(file, name))
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            // Scrolls, because a file name of thousands of characters must not push the buttons below out of reach.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    colors = fieldColors(),
                    value = name,
                    onValueChange = {
                        name = it
                        typed = true
                    },
                    label = { Text(stringResource(R.string.rename_part_label)) },
                    singleLine = true,
                    // Enter does what Save does (android.md).
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
                if (mine != null && !mine.done && !typed) {
                    Text(
                        stringResource(R.string.reading_first_page),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // The name in Google Drive or in the place it came from. That name stays as it is.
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
 * What the name [typed] for [file] means. It is null (its file name, which follows renames in Drive) when it is empty
 * or when it is the file name itself. The cleaned name that the dialogue starts from is a name I chose if I save it as
 * it is. The list shows it.
 */
fun chosenName(file: EnsembleFile, typed: String): String? {
    val name = typed.trim()
    return name.takeUnless { it.isEmpty() || it == file.name }
}
