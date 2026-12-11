package nl.imreboersma.volti.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.data.NAME_FORMAT
import nl.imreboersma.volti.data.NameFormat
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.data.dataStore
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The format of names that I choose in Settings is saved, and the screen shows it when it is made again. The
 * ViewModel and the DataStore stay in memory, so this does not prove a new process.
 */
@RunWith(AndroidJUnit4::class)
class NameFormatSettingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ReaderSettingsStore(context)
    private var before: String? = null

    @Before
    fun remember() = runBlocking {
        before = context.dataStore.data.first()[NAME_FORMAT]
        store.setNameFormat(NameFormat.COMPOSER_TITLE_PART)
    }

    /** As it was: also no format at all, as on a device that never chose one. */
    @After
    fun putBack() = runBlocking {
        context.dataStore.edit { prefs -> before?.let { prefs[NAME_FORMAT] = it } ?: prefs.remove(NAME_FORMAT) }
        Unit
    }

    @Test
    fun aChosenFormatStays() {
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.openSettingsSection("Appearance")
        compose.onNodeWithText("Bizet - Farandole - F Horn").performClick()
        compose.onNodeWithText("Farandole (Bizet) - F Horn").performClick()
        compose.waitUntil(5_000) { runBlocking { store.settings.first().nameFormat } == NameFormat.TITLE_COMPOSER_PART }

        compose.activityRule.scenario.recreate()
        compose.setContent { VoltiTheme { SettingsScreen(onBack = {}) } }
        compose.openSettingsSection("Appearance")
        compose.onNodeWithText("Farandole (Bizet) - F Horn").assertIsDisplayed()
        assertEquals(
            NameFormat.TITLE_COMPOSER_PART,
            runBlocking { ReaderSettingsStore(compose.activity).settings.first().nameFormat },
        )
    }
}
