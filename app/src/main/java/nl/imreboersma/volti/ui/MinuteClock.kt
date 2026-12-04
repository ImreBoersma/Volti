package nl.imreboersma.volti.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

private const val MINUTE_MS = 60_000L

/**
 * The time now, read again as each minute [since] the last sync is full, while I can see the screen: "Synced 5 min
 * ago" counts on while the tablet stays on the stand, on time, and a sync that ends starts it again from "just now".
 * Out of sight, it doesn't wake up for nothing.
 */
@Composable
fun minuteClock(since: Long?): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle, since) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                val age = if (since == null) 0 else (now - since).coerceAtLeast(0)
                delay(MINUTE_MS - age % MINUTE_MS)
            }
        }
    }
    return now
}
