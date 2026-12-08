package nl.imreboersma.volti.render

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SharedMemory
import android.system.Os
import android.system.OsConstants
import android.util.Log
import nl.imreboersma.volti.BuildConfig
import nl.imreboersma.volti.Diagnostics
import nl.imreboersma.volti.data.MIN_RENDER_AREA
import nl.imreboersma.volti.data.PageArea
import nl.imreboersma.volti.data.PageNotThereException
import nl.imreboersma.volti.data.PasswordProtectedException
import nl.imreboersma.volti.data.PixelSize
import nl.imreboersma.volti.data.ScoreDocument
import nl.imreboersma.volti.data.TEXT_LINE_VALUES
import nl.imreboersma.volti.data.checkArea
import nl.imreboersma.volti.drive.BYTES_PER_MB
import java.io.File

/**
 * Errors reach the app as SecurityException (password) or IllegalStateException (anything else).
 *
 * Runs PDFium in an isolated process (see the manifest): no permissions, no folder grant, only the file
 * descriptors that the app gives it. A native crash stops this process only. If a call hangs, the watchdog
 * kills this process. That also frees the process-wide lock of PDFium.
 */

private const val BYTES_PER_KB = 1024L
class PdfRenderService : Service() {
    private val documents = mutableMapOf<Int, ScoreDocument>()
    private var ocr: Ocr? = null
    private var nextId = 1
    private val watchdog = Watchdog(
        timeoutMillis = CALL_TIMEOUT_MILLIS,
        memoryGrowthLimitBytes = MEMORY_GROWTH_LIMIT_BYTES,
        memoryUsed = ::residentBytes,
    ) { reason ->
        Diagnostics.w("PDF renderer $reason; stopping it")
        Process.killProcess(Process.myPid())
    }

    /**
     * Runs [block] under the one lock that the renderer needs, and kills this process if it takes longer than
     * [timeoutMillis].
     */
    // Untrusted input, sent back across binder. Only the message crosses, so the cause is not kept.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun <T> guarded(timeoutMillis: Long = CALL_TIMEOUT_MILLIS, block: () -> T): T = synchronized(this) {
        val result = try {
            watchdog.guard(timeoutMillis, block)
        } catch (_: PasswordProtectedException) {
            // Binder only carries a few exception types back to the app. SecurityException means a password.
            throw SecurityException("Password-protected PDF")
        } catch (e: PageNotThereException) {
            throw IllegalArgumentException(e.message) // And IllegalArgumentException means a page that is not there.
        } catch (e: Exception) {
            // Untrusted input. Whatever the parser throws means that Volti cannot show the file.
            throw IllegalStateException(e.toString())
        }
        // Debug only, for measurement. R8 removes Log.d from release, but not a call in its argument.
        if (BuildConfig.DEBUG) Log.d("Volti", "Renderer peak memory: ${peakResidentBytes() / BYTES_PER_MB} MB")
        result
    }

    private fun document(id: Int) = documents[id] ?: throw IllegalStateException("No document $id")

    private val binder = object : IPdfRenderer.Stub() {
        override fun open(fd: ParcelFileDescriptor): Int = guarded {
            val id = nextId++
            documents[id] = openPdf(fd)
            id
        }

        override fun pageCount(doc: Int): Int = guarded { document(doc).pageCount }

        // A small render. It stops much sooner than a page, so one stuck page does not delay the open of the score.
        override fun scanPage(doc: Int, index: Int): FloatArray = guarded(SCAN_TIMEOUT_MILLIS) {
            document(doc).scanPage(index).let { (a, c) ->
                floatArrayOf(
                    a.left,
                    a.top,
                    a.right,
                    a.bottom,
                    ((c shr 16) and 0xff).toFloat(),
                    ((c shr 8) and 0xff).toFloat(),
                    (c and 0xff).toFloat(),
                )
            }
        }

        // Short, as a scan: Rename waits for it, and a page full of text must not hold the lock that the reader needs.
        override fun pageText(doc: Int, index: Int, boxes: FloatArray): Array<String> = guarded(SCAN_TIMEOUT_MILLIS) {
            val lines = document(doc).pageText(index).take(boxes.size / TEXT_LINE_VALUES)
            lines.forEachIndexed { i, line ->
                floatArrayOf(line.left, line.top, line.height, line.width).copyInto(boxes, i * TEXT_LINE_VALUES)
            }
            lines.map { it.text }.toTypedArray()
        }

        // Only the top of the first page has the credits. The models load once, at the first scan, and stay. It has
        // its own time limit: a scan full of specks must not hold the lock for a reader that is open.
        override fun readText(doc: Int, index: Int, boxes: FloatArray): Array<String> = guarded(OCR_TIMEOUT_MILLIS) {
            val top = document(doc)
                .renderPage(index, PixelSize(OCR_WIDTH, OCR_WIDTH), area = PageArea(0f, 0f, 1f, CREDITS))
            val lines = try {
                (ocr ?: Ocr(assets).also { ocr = it }).lines(top, CREDITS)
                    .sortedBy { it.top }.take(boxes.size / TEXT_LINE_VALUES)
            } finally {
                top.recycle()
            }
            lines.forEachIndexed { i, line ->
                floatArrayOf(line.left, line.top, line.height, line.width).copyInto(boxes, i * TEXT_LINE_VALUES)
            }
            lines.map { it.text }.toTypedArray()
        }

        override fun renderPage(
            doc: Int,
            index: Int,
            maxWidth: Int,
            maxHeight: Int,
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            pixels: SharedMemory,
        ): IntArray = // Closes this process's copy of the descriptor, whatever happens.
            pixels.use {
                guarded {
                    val area = checkArea(floatArrayOf(left, top, right, bottom), min = MIN_RENDER_AREA)
                    val bitmap = document(doc).renderPage(index, PixelSize(maxWidth, maxHeight), area = area)
                    val buffer = pixels.mapReadWrite()
                    try {
                        bitmap.copyPixelsToBuffer(buffer)
                    } finally {
                        SharedMemory.unmap(buffer)
                    }
                    intArrayOf(bitmap.width, bitmap.height).also { bitmap.recycle() }
                }
            }

        override fun close(doc: Int) = guarded {
            documents.remove(doc)?.close()
            Unit
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    companion object {
        /** Longer than any sane page render (about 100 ms for a 200 dpi scan), short enough to recover on stage. */
        const val CALL_TIMEOUT_MILLIS = 10_000L

        /** A look at a page for the crop: a 400 px render, about 55 ms. */
        const val SCAN_TIMEOUT_MILLIS = 2_000L

        /** The top of a page that OCR reads: where the title, the composer and the part are. */
        const val CREDITS = 0.3f

        /** OCR of the top of a page, the first load of the models included. An emulator needs about 0.3 s. */
        const val OCR_TIMEOUT_MILLIS = 5_000L

        /** The width that OCR reads the top of a page at: about 190 dpi on A4, enough for small print. */
        const val OCR_WIDTH = 1600

        /**
         * A crafted PDF can make PDFium grow by 500 MB a second (form-bomb.pdf). That squeezes the whole device. On
         * the CI emulator it crashed the system. One normal render adds far less (see docs/decisions.md, milestone 2).
         * Volti polls every 50 ms, so a fast runaway overshoots by what it touches in that time.
         */
        const val MEMORY_GROWTH_LIMIT_BYTES = 300L shl 20

        private val pageSize = Os.sysconf(OsConstants._SC_PAGESIZE)

        /** Resident memory of this process, from /proc/self/statm: cheap enough to read every 50 ms. */
        fun residentBytes(): Long = File("/proc/self/statm").readText().split(' ')[1].toLong() * pageSize

        /** The most this process has had resident, from /proc/self/status (VmHWM). */
        fun peakResidentBytes(): Long = File("/proc/self/status").useLines { lines ->
            lines.first { it.startsWith("VmHWM:") }.filter(Char::isDigit).toLong() * BYTES_PER_KB // VmHWM is in kB.
        }
    }
}
