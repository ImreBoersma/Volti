package nl.imreboersma.volti.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import nl.imreboersma.volti.R

/**
 * Pulling down to check Google Drive is a gesture: for TalkBack and a switch the same as an action, on the screen's
 * title, where TalkBack lands at the top of the list. Not on the list it pulls: that is no place TalkBack goes. Only
 * [inDrive]: with a folder in Drive to check.
 */
@Composable
fun Modifier.checkDriveNow(inDrive: Boolean = true, onCheck: () -> Unit): Modifier {
    val label = stringResource(R.string.check_drive_now)
    if (!inDrive) return this
    return semantics {
        customActions = listOf(
            CustomAccessibilityAction(label) {
                onCheck()
                true
            },
        )
    }
}
