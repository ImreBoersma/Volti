package nl.imreboersma.volti

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

/** What Volti warns about stays on the device after logcat forgets it, where adb can pull it. */
@RunWith(AndroidJUnit4::class)
class DiagnosticsTest {
    private val log = File(
        InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),
        "volti.log",
    )

    @Test
    fun aWarningWithItsCauseIsInTheFile() {
        val mark = UUID.randomUUID().toString()
        Diagnostics.w("Can't test $mark", IOException("No disk"))
        Diagnostics.trace("Stroke $mark lifted")
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline && !(log.exists() && log.readText().contains("T Stroke $mark"))) {
            Thread.sleep(50)
        }
        // The file can roll over to volti.1.log between the two lines.
        val text = File(log.parentFile, "volti.1.log").takeIf { it.exists() }?.readText().orEmpty() + log.readText()
        assertTrue("the warning", text.contains(" W Can't test $mark\njava.io.IOException: No disk"))
        assertTrue("the trace", text.contains(" T Stroke $mark lifted"))
    }
}
