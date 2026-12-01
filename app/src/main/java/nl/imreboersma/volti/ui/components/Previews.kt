package nl.imreboersma.volti.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import nl.imreboersma.volti.ui.theme.VoltiTheme

/**
 * Each component as the guidelines check it: light and dark, and at font scale 2.0, where nothing may be cut off.
 * In Android Studio's Design view; the same states are rendered to pictures for the design system (ComponentShots).
 */
@Preview(name = "Light", widthDp = PREVIEW_WIDTH)
@Preview(name = "Dark", widthDp = PREVIEW_WIDTH, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Large text", widthDp = PREVIEW_WIDTH, fontScale = 2f)
annotation class ComponentPreviews

/** A phone's width: where a row has the least room. */
const val PREVIEW_WIDTH = 400

/** A component on the app's own ground, in the theme, its states one under the other. */
@Composable
fun PreviewSurface(content: @Composable () -> Unit) {
    VoltiTheme {
        Surface {
            Column(modifier = Modifier.width(PREVIEW_WIDTH.dp).padding(Space.s4)) { content() }
        }
    }
}
