package nl.imreboersma.volti.ui

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.Reader
import nl.imreboersma.volti.VoltiApp
import nl.imreboersma.volti.annotate.InkReady
import nl.imreboersma.volti.annotate.PenColorStore
import nl.imreboersma.volti.data.ReaderSettingsStore
import nl.imreboersma.volti.db.VoltiDatabase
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

/** #117: with White on black, the paper is black and the notes are cream. My red pen stays red. */
@RunWith(AndroidJUnit4::class)
class InvertedScoreTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var nav: NavHostController
    private lateinit var settings: ReaderSettingsStore
    private var before = false

    @Before
    fun whiteOnBlack() = runBlocking {
        settings = ReaderSettingsStore(compose.activity)
        before = settings.settings.first().inverted
        settings.setInverted(true)
    }

    @After
    fun putBack() = runBlocking { settings.setInverted(before) }

    /** Opens [file] in the reader, in the light or the [dark] theme. */
    private fun open(file: File, dark: Boolean = false) {
        compose.setContent {
            nav = rememberNavController()
            VoltiTheme(darkTheme = dark) { VoltiApp(nav) }
        }
        compose.runOnUiThread { nav.navigate(Reader(Uri.fromFile(file).toString())) }
    }

    /** A score of one page: a black block where notes are, and a red one where a red mark is printed. */
    private fun score(): File {
        val file = File(tmp.root, "score.pdf")
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        page.canvas.drawRect(100f, 100f, 495f, 300f, Paint().apply { color = Color.BLACK })
        page.canvas.drawRect(100f, 500f, 495f, 700f, Paint().apply { color = Color.RED })
        doc.finishPage(page)
        file.outputStream().use(doc::writeTo)
        doc.close()
        return file
    }

    private val reader = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Page 1 of 1")

    private fun light(c: Int) = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3

    private fun pixels(image: android.graphics.Bitmap) =
        (0 until image.width step 7).flatMap { x -> (0 until image.height step 7).map { image.getPixel(x, it) } }

    @Test
    fun thePaperIsBlackAndTheNotesAreCream() {
        open(score())
        compose.waitUntil(10_000) { compose.onAllNodes(reader).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()

        val pixels = pixels(compose.onNode(reader).captureToImage().asAndroidBitmap())
        val dark = pixels.count { light(it) < 40 }
        val cream = pixels.count { light(it) > 200 && Color.red(it) - Color.blue(it) in 5..60 }
        val red = pixels.count { Color.red(it) > 180 && Color.green(it) < 150 && Color.blue(it) < 150 }
        assertTrue("most of the screen is black: $dark of ${pixels.size}", dark > pixels.size / 2)
        assertTrue("the black block is cream: $cream", cream > pixels.size / 50)
        assertTrue("the red block is still red: $red", red > pixels.size / 50)
    }

    /** In the dark theme, a score that does not open still says so: the message is not ink on ink. */
    @Test
    fun aMessageShowsInTheDarkTheme() {
        val broken = File(tmp.root, "broken.pdf").apply { writeText("not a pdf") }
        open(broken, dark = true)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Can't open this part.")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        val pixels = pixels(compose.onRoot().captureToImage().asAndroidBitmap())
        assertTrue("the message is light on black", pixels.count { light(it) > 150 } > 10)
    }

    /** I draw with white on black. The stroke keeps the colour I chose, not the cream that it shows in. */
    @Test
    fun aStrokeKeepsMyColour() {
        val file = score()
        val key = "local:" + MessageDigest.getInstance(
            "MD5",
        ).digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        val pen = runBlocking { PenColorStore(compose.activity).last() }
        open(file)
        compose.waitUntil(
            10_000,
        ) { compose.onAllNodes(SemanticsMatcher.keyIsDefined(InkReady)).fetchSemanticsNodes().isNotEmpty() }
        val view = compose.activity.window.decorView
        val (x, y) = view.width * 0.3f to view.height * 0.4f
        val down = SystemClock.uptimeMillis()
        listOf(
            MotionEvent.ACTION_DOWN to 0f,
            MotionEvent.ACTION_MOVE to 40f,
            MotionEvent.ACTION_MOVE to 80f,
            MotionEvent.ACTION_UP to 80f,
        )
            .forEach { (action, dx) ->
                val properties = arrayOf(
                    MotionEvent.PointerProperties().apply {
                        id = 0
                        toolType = MotionEvent.TOOL_TYPE_STYLUS
                    },
                )
                val coords = arrayOf(
                    MotionEvent.PointerCoords().apply {
                        this.x = x + dx
                        this.y = y
                        pressure = 1f
                    },
                )
                val event = MotionEvent.obtain(
                    down, SystemClock.uptimeMillis(), action, 1, properties, coords,
                    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_STYLUS, 0,
                )
                InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true)
                event.recycle()
            }
        val db = VoltiDatabase.get(compose.activity)
        fun colours() = db.openHelper.readableDatabase.query(
            "SELECT color FROM annotation_stroke WHERE scoreKey = ?",
            arrayOf(key),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getInt(0)) } }
        try {
            compose.waitUntil(5_000) { colours().isNotEmpty() }
            assertEquals(listOf(pen.argb), colours())
        } finally {
            db.openHelper.writableDatabase.execSQL("DELETE FROM annotation_stroke WHERE scoreKey = ?", arrayOf(key))
        }
    }
}
