package nl.imreboersma.volti.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * [onLeft] when I leave the screen: another screen, another app, the screen off. Not when the tablet turns. Then
 * Volti only makes the screen again, and what it does (a sync, a part that opens) continues.
 */
@Composable
fun LeftEffect(onLeft: () -> Unit) {
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (activity?.isChangingConfigurations != true) onLeft() }
}
