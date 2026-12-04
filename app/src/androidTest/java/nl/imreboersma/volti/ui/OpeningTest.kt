package nl.imreboersma.volti.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A score that opens at once shows nothing in between. A score that is slow to open says that it is opening. */
@RunWith(AndroidJUnit4::class)
class OpeningTest {
    @get:Rule
    val compose = createComposeRule()

    private fun shows() = compose.onAllNodesWithText("Opening…").fetchSemanticsNodes().isNotEmpty()

    @Test
    fun saysOpeningOnlyAfter400Milliseconds() {
        compose.mainClock.autoAdvance = false
        compose.setContent { VoltiTheme { Opening() } }
        compose.mainClock.advanceTimeBy(390)
        assertTrue("not yet: a fast open shows nothing", !shows())
        compose.mainClock.advanceTimeBy(20)
        assertTrue("after 400 ms it says so", shows())
    }
}
