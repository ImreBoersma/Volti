package nl.imreboersma.volti.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import nl.imreboersma.volti.Diagnostics
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Read-only access to the files I can see, shared folders included. Nothing else is asked for. */
private const val DRIVE_READONLY = "https://www.googleapis.com/auth/drive.readonly"

sealed interface DriveAccess {
    data class Granted(val token: String) : DriveAccess

    /** Google wants me to pick an account or agree first: [intent] shows that, and its result goes to [tokenFrom]. */
    data class NeedsConsent(val intent: PendingIntent) : DriveAccess
}

/**
 * An access token for Drive from Google Play services' Authorization API. Play services keeps the grant and
 * refreshes the token. Volti never holds more than a short-lived token in memory.
 */
class DriveAuth(context: Context) {
    private val client = Identity.getAuthorizationClient(context.applicationContext)

    @Throws(IllegalStateException::class)
    suspend fun authorize(): DriveAccess {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_READONLY))).build()
        val result = client.authorize(request).await()
        val token = result.accessToken
        val consent = result.pendingIntent.takeIf { result.hasResolution() }
        return when {
            consent != null -> DriveAccess.NeedsConsent(consent)
            token != null -> DriveAccess.Granted(token)
            else -> throw IllegalStateException("Authorization returned neither a token nor a resolution")
        }
    }

    /** The token after the consent screen, or null when I cancelled it. */
    fun tokenFrom(data: Intent?): String? = if (data == null) {
        null
    } else {
        try {
            client.getAuthorizationResultFromIntent(data).accessToken
        } catch (e: ApiException) {
            Diagnostics.w("Can't read the consent screen's answer", e) // Cancelled, or Google said no.
            null
        }
    }

    /** Discards a token that Drive refused (401), so the next [authorize] gets a new one. */
    suspend fun forget(token: String) {
        client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}
