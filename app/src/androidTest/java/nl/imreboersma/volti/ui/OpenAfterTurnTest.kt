package nl.imreboersma.volti.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.MainActivity
import nl.imreboersma.volti.db.Ensemble
import nl.imreboersma.volti.db.VoltiDatabase
import nl.imreboersma.volti.drive.Syncer
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/** I tap a part and turn the tablet before it opens. It still opens, in the screen made again. */
@RunWith(AndroidJUnit4::class)
class OpenAfterTurnTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = VoltiDatabase.get(context)
    private val syncer = Syncer.get(context)

    @After
    fun clean() = runBlocking {
        db.ensembles().all().first().filter { it.name == "Turn test" }.forEach { syncer.remove(it) }
    }

    @Test
    fun aPartTappedBeforeTheTabletTurnedStillOpens() {
        runBlocking {
            val ensemble = db.ensembles().add(Ensemble(name = "Turn test", instrument = "Horn"))
            val doc = PdfDocument()
            repeat(2) { i ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
                page.canvas.drawRect(100f, 100f, 300f, 300f, Paint().apply { color = Color.BLACK })
                doc.finishPage(page)
            }
            val bytes = ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray().also { doc.close() }
            val file = java.io.File(context.cacheDir, "Turn part.pdf").apply { writeBytes(bytes) }
            val received = syncer.imports.receive(listOf(Uri.fromFile(file))).await()
            syncer.imports.import(ensemble, emptyList(), received, replace = false).await()
        }
        // Other tests can leave ensembles in the library: then mine is further down the list.
        val library = hasScrollToNodeAction()
        compose.waitUntil(10_000) { compose.onAllNodes(library).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(library).onFirst().performScrollToNode(hasText("Turn test"))
        compose.onNodeWithText("Turn test").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Turn part").fetchSemanticsNodes().isNotEmpty() }
        // A busy storage. The part opens only after the tablet turned.
        val busy = Thread { db.runInTransaction { Thread.sleep(BUSY_MS) } }.apply { start() }
        compose.onNodeWithText("Turn part").performClick()
        compose.activityRule.scenario.recreate()
        busy.join()
        compose.waitUntil(10_000) {
            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Page 1 of 2"))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val BUSY_MS = 2_000L
    }
}
