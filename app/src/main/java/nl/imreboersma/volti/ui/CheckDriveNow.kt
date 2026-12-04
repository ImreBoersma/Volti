package nl.imreboersma.volti.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import nl.imreboersma.volti.R

/**
 * A pull down to check Google Drive is a gesture. For TalkBack and a switch, the same is an action on the title of
 * the screen, where TalkBack lands at the top of the list. It is not on the list that it pulls, because TalkBack does
 * not go there. Only [inDrive], with a folder in Drive to check.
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
