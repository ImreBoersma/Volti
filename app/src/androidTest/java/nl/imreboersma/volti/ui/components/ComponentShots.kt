package nl.imreboersma.volti.ui.components

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.imreboersma.volti.annotate.ReaderMessagesPreview
import nl.imreboersma.volti.annotate.ToolbarPreview
import nl.imreboersma.volti.setlist.PieceRowPreview
import nl.imreboersma.volti.setlist.SetlistBannerPreview
import nl.imreboersma.volti.ui.CornerButtonPreview
import nl.imreboersma.volti.ui.PieceTitlePreview
import nl.imreboersma.volti.ui.TimeAndBatteryPreview
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Every component's previews, as the app draws them. They render in light, in dark and at font scale 2.0, so a preview
 * that no longer draws fails here. With `-Pandroid.testInstrumentationRunnerArguments.writeShots=1`, the test also
 * saves them as pictures, for the design system (`scripts/component-shots.sh`).
 */
@RunWith(AndroidJUnit4::class)
class ComponentShots {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** By the name the design system shows them under. */
    private val catalog: List<Pair<String, @Composable () -> Unit>> = listOf(
        "PartRow" to { PartRowPreview() },
        "ListRows" to { ListRowsPreview() },
        "CardRows" to { CardRowsPreview() },
        "ChoiceRow" to { ChoiceRowPreview() },
        "Controls" to { ControlsPreview() },
        "Buttons" to { ButtonsPreview() },
        "Toolbar" to { ToolbarPreview() },
        "ReaderMessages" to { ReaderMessagesPreview() },
        "CornerButton" to { CornerButtonPreview() },
        "PieceTitle" to { PieceTitlePreview() },
        "TimeAndBattery" to { TimeAndBatteryPreview() },
        "PieceRow" to { PieceRowPreview() },
        "SetlistBanner" to { SetlistBannerPreview() },
    )

    private class Variant(val name: String, val dark: Boolean, val fontScale: Float)

    private val variants = listOf(
        Variant("light", false, 1f),
        Variant("dark", true, 1f),
        Variant("large-text", false, 2f),
    )

    private val write = InstrumentationRegistry.getArguments().getString("writeShots") == "1"
    private val out = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "component-shots")

    @Test
    fun everyComponentRenders() {
        var current by mutableComponent()
        compose.setContent {
            val (component, variant) = current
            val base = LocalConfiguration.current
            val configuration = Configuration(base).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (variant.dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalDensity provides Density(LocalDensity.current.density, variant.fontScale),
            ) {
                Box(modifier = Modifier.testTag(SHOT)) { catalog.first { it.first == component }.second() }
            }
        }
        if (write) out.mkdirs()
        for ((name, _) in catalog) {
            for (variant in variants) {
                compose.runOnUiThread { current = name to variant }
                compose.waitForIdle()
                val bitmap = compose.onNodeWithTag(SHOT).captureToImage().asAndroidBitmap()
                assertTrue("$name ${variant.name} drew nothing", bitmap.width > 0 && bitmap.height > 0)
                if (write) {
                    File(
                        out,
                        "$name-${variant.name}.png",
                    ).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        }
    }

    private fun mutableComponent() = androidx.compose.runtime.mutableStateOf<Pair<String, Variant>>(
        catalog.first().first to variants.first(),
    )

    private companion object {
        const val SHOT = "shot"
    }
}
