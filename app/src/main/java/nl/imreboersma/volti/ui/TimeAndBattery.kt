package nl.imreboersma.volti.ui

import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import nl.imreboersma.volti.R
import nl.imreboersma.volti.ui.components.ComponentPreviews
import nl.imreboersma.volti.ui.components.PreviewSurface
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.TouchTarget
import nl.imreboersma.volti.ui.theme.LocalReaderColors
import java.util.Date

/**
 * The time and the battery, small at the top of the score. On stage the system bars are hidden, and I still want to
 * see how long the rehearsal has to go and if the tablet lasts. Read again at each full minute, only while I see it.
 */
@Composable
fun TimeAndBattery(modifier: Modifier = Modifier, now: Long = minuteClock(0)) {
    val context = LocalContext.current
    // No receiver for each change of the battery: the minute is often enough for a percentage.
    val battery = remember(now) {
        context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }
    TimeAndBatteryText(DateFormat.getTimeFormat(context).format(Date(now)), battery, modifier)
}

/** A device that does not know its battery (none, or no value) shows only the time. */
@Composable
internal fun TimeAndBatteryText(time: String, battery: Int, modifier: Modifier = Modifier) {
    Text(
        if (battery in 0..FULL) stringResource(R.string.time_and_battery_line, time, battery) else time,
        color = LocalReaderColors.current.message,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier
            // Under the row of Back and the title, so that it never covers them, also in a narrow window.
            .windowInsetsPadding(WindowInsets.safeContent.only(WindowInsetsSides.Top))
            .padding(top = Space.s3 + TouchTarget + Space.s1)
            .alpha(FAINT),
    )
}

private const val FULL = 100

@ComponentPreviews
@Composable
internal fun TimeAndBatteryPreview() = PreviewSurface {
    Box(modifier = Modifier.background(LocalReaderColors.current.surround).padding(Space.s2)) {
        TimeAndBatteryText("14:05", 82)
    }
}
