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
 * How well OCR reads my own scans (#113). Only `scripts/ocr-bench.sh` runs this test. The script puts the scans in
 * ocr-bench/ of the app's folder. The test reads each scan as Rename does and writes results.tsv. The script then
 * compares results.tsv with what each page says. The scans never go into the repository.
 */
@RunWith(AndroidJUnit4::class)
class OcrBench {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun readEachScan() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ocrBench") == "true")
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "ocr-bench")
        val scans = folder.listFiles { file -> file.name.endsWith(".pdf", ignoreCase = true) }.orEmpty().sorted()
        val found = mutableListOf<String>()
        val rows = scans.map { scan ->
            // The time includes the start of the renderer, and for the first scan the load of the models.
            val start = System.nanoTime()
            // Always OCR, also for a PDF with text: this measures the OCR. A scan that fails gets a row of its own.
            val read = runCatching {
                openIsolated(instrumentation.targetContext, Uri.fromFile(scan)).use { it.readText(0) }
            }
            val millis = (System.nanoTime() - start) / 1_000_000
            val lines = read.getOrDefault(emptyList())
            // Each line with its place, so that CreditsBench can try the parser again without the device.
            lines.forEach { line ->
                found += listOf(scan.name, line.left, line.top, line.height, line.width, line.text.replace('\t', ' '))
                    .joinToString("\t")
            }
            val credits = readCredits(lines, scan = true)
            listOf(
                scan.name,
                credits.composer,
                credits.arranger,
                credits.title,
                credits.part,
                millis.toString(),
                read.exceptionOrNull()?.let { "ERROR ${it.javaClass.simpleName}" } ?: lines.joinToString(
                    " | ",
                ) { it.text },
            ).joinToString("\t") { it.orEmpty().replace('\t', ' ').replace('\n', ' ') }
        }
        val header = listOf("file", "composer", "arranger", "title", "part", "ms", "lines").joinToString("\t")
        File(folder, "results.tsv").writeText((listOf(header) + rows).joinToString("\n", postfix = "\n"))
        File(folder, "lines.tsv").writeText(found.joinToString("\n", postfix = "\n"))
    }
}
