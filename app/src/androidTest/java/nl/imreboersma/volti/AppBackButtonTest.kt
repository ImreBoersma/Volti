package nl.imreboersma.volti

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppBackButtonTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    @Before
    fun setUp() {
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) } // As MainActivity shows it.
        }
        compose.waitForIdle()
    }

    private fun on(check: (androidx.navigation.NavDestination) -> Boolean) = nav.currentDestination?.let(check) == true

    @Test
    fun theHomeScreenHasNoBackButton() {
        assertTrue(
            "no Back on the home screen",
            compose.onAllNodesWithContentDescription("Back to the library").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun backFromAnImportQuestionGoesHome() {
        compose.runOnUiThread { nav.navigate(ImportInto("batch-gone")) }
        compose.waitUntil(
            5_000,
        ) { compose.onAllNodesWithContentDescription("Don't import").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Don't import").performClick()
        compose.waitForIdle()
        assertTrue("home again", on { it.hasRoute<Home>() })
    }

    @Test
    fun backFromTheSettingsGoesHome() {
        compose.onNodeWithText("Settings").performClick()
        compose.waitForIdle()
        assertTrue("in the settings", on { it.hasRoute<Settings>() })
        settle()
        compose.onNodeWithContentDescription("Back to the library").performClick()
        compose.waitForIdle()
        assertTrue("home again", on { it.hasRoute<Home>() })
    }

    @Test
    fun backFromAddingAnEnsembleGoesHome() {
        compose.runOnUiThread { nav.navigate(AddEnsemble()) }
        compose.waitForIdle()
        settle()
        compose.onNodeWithContentDescription("Back to the library").performClick()
        compose.waitForIdle()
        assertTrue("home again", on { it.hasRoute<Home>() })
    }

    @Test
    fun aDoubleTapGoesBackOnce() {
        // Settings, then the screen to add an ensemble. Both have Back in the same corner.
        compose.runOnUiThread {
            nav.navigate(Settings)
            nav.navigate(AddEnsemble())
        }
        compose.waitForIdle()
        settle()
        val at = compose.onNodeWithContentDescription("Back to the library").fetchSemanticsNode().boundsInRoot.center
        // Two quick taps on that spot. The second lands on the Back of the settings, just shown, which lets it pass.
        compose.onRoot().performTouchInput { click(at) }
        compose.onRoot().performTouchInput { click(at) }
        compose.waitForIdle()
        assertTrue("one screen back, not two", on { it.hasRoute<Settings>() })
    }

    /** A screen that just showed ignores Back for 300 ms (a double tap goes back once). Tests wait for that first. */
    private fun settle() = Thread.sleep(350)
}
