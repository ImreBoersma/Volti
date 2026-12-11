package nl.imreboersma.volti.data

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The parser on the lines that OCR read from my own scans (#113), without the device: `scripts/ocr-bench.sh <folder>
 * --parse` runs it. It reads lines.tsv, which OcrBench wrote, and writes results.tsv as OcrBench does.
 */
class CreditsBench {
    @Test
    fun parseEachScan() {
        val folder = System.getenv("OCR_BENCH")
        assumeTrue(folder != null)
        val lines = File(folder, "lines.tsv").readLines().filter(String::isNotBlank).map { it.split('\t') }
        val byScan = lines.groupBy({ it[0] }) { cells ->
            val (left, top, height, width) = cells.subList(1, 5).map(String::toFloat)
            TextLine(cells[5], left, top, height, width)
        }
        val scans = File(folder).listFiles { file -> file.name.endsWith(".pdf", ignoreCase = true) }.orEmpty()
        val rows = scans.map { it.name }.sorted().map { name ->
            val read = byScan[name].orEmpty()
            val credits = readCredits(read, scan = true)
            listOf(
                name,
                credits.composer,
                credits.arranger,
                credits.title,
                credits.part,
                "-",
                read.joinToString(" | ") { it.text },
            )
                .joinToString("\t") { it.orEmpty() }
        }
        val header = listOf("file", "composer", "arranger", "title", "part", "ms", "lines").joinToString("\t")
        File(folder, "results.tsv").writeText((listOf(header) + rows).joinToString("\n", postfix = "\n"))
    }
}
