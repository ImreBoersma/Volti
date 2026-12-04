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
 * The time now, read again at each full minute [since] the last sync, while I can see the screen. "Synced 5 min
 * ago" counts on time while the tablet stays on the stand. A sync that ends starts it again from "just now".
 * Out of sight, it does not wake for nothing.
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
