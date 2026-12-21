package nl.imreboersma.volti.annotate

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/**
 * Every pen colour and symbol in the toolbar, in Volti's order, as the tests of the toolbar expect it (#120). What
 * this device had comes back after the test.
 */
class StandardMarkChoices : ExternalResource() {
    private val store = MarkChoicesStore(InstrumentationRegistry.getInstrumentation().targetContext)
    private lateinit var before: MarkChoices

    override fun before() = runBlocking {
        before = store.choices.first()
        store.changeColors { colorsOf(null) }
        store.changeStamps { stampsOf(null) }
    }

    override fun after() = runBlocking {
        store.changeColors { before.colors }
        store.changeStamps { before.stamps }
    }
}
