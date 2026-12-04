package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** When I turn the tablet, I do not leave. The sync and the part that Volti opens continue. When I leave, they stop. */
@RunWith(AndroidJUnit4::class)
class LeftEffectTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var left = 0

    @Test
    fun turningTheTabletIsNotLeaving() {
        compose.setContent { LeftEffect { left++ } }
        compose.waitForIdle()
        compose.activityRule.scenario.recreate()
        assertEquals("the screen was only made again", 0, left)
    }

    @Test
    fun goingToAnotherAppIsLeaving() {
        compose.setContent { LeftEffect { left++ } }
        compose.waitForIdle()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertEquals("the screen went away", 1, left)
    }
}
