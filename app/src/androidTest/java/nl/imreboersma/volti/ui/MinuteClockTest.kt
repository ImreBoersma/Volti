package nl.imreboersma.volti.ui

import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import nl.imreboersma.volti.drive.SyncState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The tablet stays on the stand with the list open: "Synced just now" turns into "Synced 1 min ago". */
@RunWith(AndroidJUnit4::class)
class MinuteClockTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun syncedAgoCountsOn() {
        val synced = System.currentTimeMillis() - 50_000
        compose.setContent { Text(syncText(LocalResources.current, SyncState.Idle, synced, minuteClock(synced))) }
        compose.onNodeWithText("Synced just now").assertExists()
        Thread.sleep(11_000) // The minute passes on the wall clock.
        compose.mainClock.advanceTimeBy(60_000)
        compose.onNodeWithText("Synced 1 min ago").assertExists()
    }
}
