package nl.imreboersma.volti.render

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.imreboersma.volti.data.readCredits
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * How well OCR reads my own scans (#113). Only `scripts/ocr-bench.sh` runs it: it puts the scans in ocr-bench/ of the
 * app's folder, and compares results.tsv with what each page says. The scans never go into the repository.
 */
@RunWith(AndroidJUnit4::class)
class OcrBench {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun readEachScan() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ocrBench") == "true")
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "ocr-bench")
        val scans = folder.listFiles { file -> file.extension.equals("pdf", ignoreCase = true) }.orEmpty().sorted()
        val rows = scans.map { scan ->
            val start = System.nanoTime()
            // Always OCR, also for a PDF with text: this measures the OCR.
            val lines = openIsolated(instrumentation.targetContext, Uri.fromFile(scan)).use { it.readText(0) }
            val millis = (System.nanoTime() - start) / 1_000_000
            val credits = readCredits(lines)
            listOf(
                scan.name,
                credits.composer,
                credits.title,
                credits.part,
                millis.toString(),
                lines.joinToString(" | ") { it.text },
            ).joinToString("\t") { it.orEmpty().replace('\t', ' ') }
        }
        File(folder, "results.tsv").writeText(rows.joinToString("\n", postfix = "\n"))
    }
}
