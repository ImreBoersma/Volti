package nl.imreboersma.volti.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.data.ReaderSettings
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.db.localKey
import nl.imreboersma.volti.ui.theme.VoltiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

/** The line of a half turn, dragged up between two systems: kept for that page, and a tap still turns. */
@RunWith(AndroidJUnit4::class)
class HalfTurnLineTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private lateinit var scoreKey: String
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private val settings = ReaderSettingsStore(context)
    private lateinit var before: ReaderSettings
    private lateinit var score: File

    @Before
    fun makeAScore() {
        before = runBlocking { settings.settings.first() }
        score = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        repeat(3) { i ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            page.canvas.drawRect(100f, 100f, 150f + 50f * i, 700f, Paint().apply { color = Color.BLACK })
            doc.finishPage(page)
        }
        score.outputStream().use(doc::writeTo)
        doc.close()
        scoreKey = localKey(
            MessageDigest.getInstance("MD5").digest(score.readBytes()).joinToString("") { "%02x".format(it) },
        )
    }

    @After
    fun cleanUp() {
        db.openHelper.writableDatabase.execSQL("DELETE FROM annotation_half_turn WHERE scoreKey = ?", arrayOf(scoreKey))
        runBlocking { settings.setHalfPageTurns(before.halfPageTurns) }
    }

    private fun waitFor(description: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, description))
            .fetchSemanticsNodes().isNotEmpty()
    }

    private fun line(): Float? = db.openHelper.readableDatabase.query(
        "SELECT y FROM annotation_half_turn WHERE scoreKey = ? AND page = 0 AND top = 1",
        arrayOf(scoreKey),
    ).use { if (it.moveToNext()) it.getFloat(0) else null }

    /** Where the line is, as TalkBack says it. */
    private fun where() = compose.onNodeWithContentDescription(LINE).fetchSemanticsNode()
        .config[SemanticsProperties.StateDescription]

    /** The line held, then dragged by [by] of the screen's height. */
    private fun drag(by: Float) {
        val screen = compose.onRoot().fetchSemanticsNode().size.height
        compose.onNodeWithContentDescription(LINE).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            repeat(STEPS) { moveBy(Offset(0f, screen * by / STEPS)) }
            up()
        }
    }

    @Test
    fun theLineDraggedUpStaysForThatPage() {
        runBlocking { settings.setHalfPageTurns(true) }
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(score).toString())) }
        waitFor("Page 1 of 3")
        compose.onRoot().performTouchInput { click(Offset(width * 0.75f, height * 0.5f)) }
        waitFor("Page 1 and the top of 2 of 3")

        drag(by = -0.2f)
        compose.waitUntil(5_000) { (line() ?: 1f) < 0.5f }
        val up = line()!!
        val shown = where()
        waitFor("Page 1 and the top of 2 of 3") // Held and dragged, not a turn.

        // A tap on the line still turns.
        compose.onRoot().performTouchInput { click(Offset(width * 0.75f, height * 0.3f)) }
        waitFor("Page 2 of 3")
        compose.onRoot().performTouchInput { click(Offset(width * 0.25f, height * 0.5f)) }
        waitFor("Page 1 and the top of 2 of 3")

        // Back where I left it.
        assertEquals("the line where I left it", shown, where())
        drag(by = 0.3f)
        compose.waitUntil(5_000) { (line() ?: 0f) > up }
        assertTrue("further down the page", line()!! > up)
    }

    private companion object {
        const val LINE = "The line between the pages"
        const val STEPS = 10
    }
}
