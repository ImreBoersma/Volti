package nl.imreboersma.volti.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import nl.imreboersma.volti.db.EnsembleFile
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** At a large font, on a phone, I can still read the title of a part that has two chips (#133). */
@RunWith(AndroidJUnit4::class)
class LargeFontRowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theTitleOfAChangedPartOfMineIsNotCut() {
        // Mine, and changed in Drive: the "Changed" chip and the "Your part" chip.
        val file = EnsembleFile(
            1, "danse", null, "Danse macabre - Hoorn 1.pdf", listOf("Concert"), "1".repeat(32), 1,
            localMd5 = "2".repeat(32),
            seenMd5 = "1".repeat(32),
            mine = true,
        )
        var scale by mutableFloatStateOf(LARGER)
        var asked: Boolean? = null
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(scale)) {
                VoltiTheme {
                    PartRow(
                        file, false, "Concert", null,
                        onOpen = {}, onMine = { asked = it }, onRename = {}, onDelete = {},
                        modifier = Modifier.width(PHONE_LIST),
                    )
                }
            }
        }
        for (each in listOf(LARGER, LARGEST)) {
            scale = each
            compose.waitForIdle()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNode(hasText("Danse macabre - Hoorn 1"), useUnmergedTree = true).fetchSemanticsNode()
                .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val title = layouts.single()
            assertFalse("at $each the title ends in …", (0 until title.lineCount).any(title::isLineEllipsized))
        }

        // Only the check shows, and it is still the "Your part" chip.
        compose.onNode(hasContentDescription("Your part")).assertIsSelected().performClick()
        assertEquals("it unmarks the part", false, asked)
    }

    private companion object {
        /** A list of parts on a phone of 400 dp: the screen and the card each take Space.s4 at both sides. */
        val PHONE_LIST = 336.dp
        const val LARGER = 1.3f
        const val LARGEST = 2f
    }
}
