package nl.imreboersma.volti

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * Volti's log on the device, for the developer after a rehearsal: what Volti warns about, its errors, and the trace of
 * annotating (#5). Each line also goes to logcat, which forgets within hours. The file is in Volti's own folder in
 * Android/data. No other app can read it, and adb can pull it from every build:
 * `adb pull /sdcard/Android/data/<application id>/files/volti.log`. Nothing leaves the device. A folder's URI has the
 * names of my folders and files, so the file has only a hash of it, and a log can go into a public issue. The isolated PDF
 * process has no files, so its lines go only to logcat.
 */
object Diagnostics {
    private const val TAG = "Volti"

    /** Two files of this size stay: the newest and the one before it. Weeks of rehearsals, in about 1 MB. */
    private const val MAX_BYTES = 512 * 1024L

    /** The lines of a stack trace that stay. The cause and where it came from are at the top. */
    private const val TRACE_LINES = 12

    private val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    // One thread: no disk on the main thread, and the lines stay in order.
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "volti-log").apply { isDaemon = true } }

    @Volatile
    private var file: File? = null

    /** Set at [start], before the file is open: a line right after start queues behind it and is not lost. */
    @Volatile
    private var started = false

    /** A folder's URI has the names of its folders and files: in the file, only a short hash of it. */
    private val CONTENT_URI = Regex("""content://[^\s,;)\]]+""")

    /** From here on, the lines also go into the file. Lines before this go only to logcat. */
    fun start(context: Context) {
        val app = context.applicationContext
        started = true
        writer.execute {
            if (file != null) return@execute
            file = File(app.getExternalFilesDir(null) ?: return@execute, "volti.log")
            write(
                "I",
                "Volti ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE}), " +
                    "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                LocalDateTime.now(),
            )
        }
    }

    /** An expected failure (messages.md): `w("Can't <verb> <what>", e)`. */
    fun w(message: String, e: Throwable? = null) {
        Log.w(TAG, message, e)
        add("W", message, e)
    }

    /** A bug: a state that the code thought was not possible. */
    fun e(message: String, e: Throwable? = null) {
        Log.e(TAG, message, e)
        add("E", message, e)
    }

    /** One step of annotating, for #5. In logcat only in a debug build (R8 removes Log.d), always in the file. */
    fun trace(message: String) {
        Log.d(TAG, message)
        add("T", message, null)
    }

    private fun add(level: String, message: String, e: Throwable?) {
        if (!started) return
        val at = LocalDateTime.now() // When it happened, not when the thread writes it.
        val text = e?.let { message + "\n" + it.stackTraceToString().lines().take(TRACE_LINES).joinToString("\n") }
        writer.execute { write(level, withoutNames(text ?: message), at) }
    }

    /** Each folder URI as `content://#` and its hash: the same file has the same hash, and no name is in the file. */
    internal fun withoutNames(text: String) = CONTENT_URI.replace(text) {
        "content://#" + Integer.toHexString(it.value.hashCode())
    }

    private fun write(level: String, message: String, at: LocalDateTime) {
        val log = file ?: return
        try {
            if (log.length() > MAX_BYTES) log.renameTo(File(log.parentFile, "volti.1.log"))
            log.appendText("${time.format(at)} $level $message\n")
        } catch (e: IOException) {
            Log.w(TAG, "Can't write the diagnostic log", e) // A full device: logcat still has it.
        }
    }
}
