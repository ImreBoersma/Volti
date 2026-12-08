package nl.imreboersma.volti

import android.app.LocaleManager
import android.os.Bundle
import android.os.LocaleList
import androidx.test.runner.AndroidJUnitRunner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.imreboersma.volti.data.ReaderSettingsStore
import java.io.File

/**
 * The tests match on English text, so Volti runs in English for every device language. The language picked before
 * (none, or one picked on the device) comes back when they are done, also after a run that crashed. A file keeps the
 * language from before until a run restores it. Thus a run after a killed run still knows it.
 *
 * The reader tests are about one page. A tablet on its side shows two, so two pages are off for the run, and my own
 * setting comes back in the same way as the language. `TwoPagesTest` turns two pages on for its own tests.
 *
 * The tests write the diagnostic log as the app does (MainActivity starts it there), so a run shows what the log says.
 */
class VoltiTestRunner : AndroidJUnitRunner() {
    private val locales get() = targetContext.getSystemService(LocaleManager::class.java)

    /** In the app under test's own files (the tests run in its process): only the debug app, never the release one. */
    private val before get() = File(targetContext.filesDir, "language-before-tests")

    private val twoPagesBefore get() = File(targetContext.filesDir, "two-pages-before-tests")

    private val settings get() = ReaderSettingsStore(targetContext)

    override fun onStart() {
        Diagnostics.start(targetContext)
        if (!before.exists()) before.writeText(locales.applicationLocales.toLanguageTags())
        locales.applicationLocales = LocaleList.forLanguageTags("en")
        runBlocking {
            if (!twoPagesBefore.exists()) twoPagesBefore.writeText(settings.settings.first().twoPages.toString())
            settings.setTwoPages(false)
        }
        super.onStart()
    }

    override fun finish(resultCode: Int, results: Bundle?) {
        putBack()
        super.finish(resultCode, results)
    }

    /** A crash ends the run without [finish]: the language goes back here too. */
    override fun onException(obj: Any?, e: Throwable?): Boolean {
        putBack()
        return super.onException(obj, e)
    }

    private fun putBack() {
        val file = before
        if (file.exists()) {
            locales.applicationLocales = LocaleList.forLanguageTags(file.readText())
            file.delete()
        }
        val twoPages = twoPagesBefore
        if (twoPages.exists()) {
            runBlocking { settings.setTwoPages(twoPages.readText().toBoolean()) }
            twoPages.delete()
        }
    }
}
