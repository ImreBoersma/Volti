package nl.imreboersma.volti.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A return that I paste, or that a keyboard sends, does not get into a name. */
@RunWith(AndroidJUnit4::class)
class OneLineFieldTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aReturnBecomesASpace() {
        var query by mutableStateOf("")
        compose.setContent { VoltiTheme { SearchField(query, { query = it }, "Search") } }

        compose.onNode(hasSetTextAction()).performTextInput("Brass\r\nBand\u2028")

        compose.runOnIdle { assertEquals("Brass Band ", query) }
    }
}
