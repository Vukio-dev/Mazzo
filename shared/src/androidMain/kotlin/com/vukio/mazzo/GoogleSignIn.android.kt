package com.vukio.mazzo

import android.app.Activity
import android.content.Intent
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.core.util.Consumer
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import kotlin.uuid.Uuid
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.select

@Composable
actual fun rememberGoogleSignIn(): (suspend () -> GoogleToken?)? {
    val activity = LocalActivity.current as? ComponentActivity ?: return null
    return remember(activity) { { askUntilReopened(activity) } }
}

/** Android closes Google's sheet when something opens Mazzo again, even its icon, and then Google never answers. */
private suspend fun askUntilReopened(activity: ComponentActivity): GoogleToken? {
    val reopened = Job()
    val onReopened = Consumer<Intent> { reopened.complete() }
    activity.addOnNewIntentListener(onReopened)
    // Outside the caller's scope and never cancelled here, or Google says so in a notice that covers Mazzo for a while.
    val token = activity.lifecycleScope.async { askGoogle(activity) }
    return try {
        select {
            token.onAwait { it }
            reopened.onJoin { null }
        }
    } finally {
        activity.removeOnNewIntentListener(onReopened)
    }
}

private suspend fun askGoogle(activity: Activity): GoogleToken? {
    // Google signs the hash, and Supabase checks it against the original, so that a stolen token cannot be used again.
    val nonce = Uuid.random().toString()
    val hash = MessageDigest.getInstance("SHA-256").digest(nonce.toByteArray()).toHexString()
    val option = GetSignInWithGoogleOption.Builder(serverConfig().googleClientId).setNonce(hash).build()
    return try {
        val answer = CredentialManager.create(activity).getCredential(activity, GetCredentialRequest(listOf(option)))
        GoogleToken(GoogleIdTokenCredential.createFrom(answer.credential.data).idToken, nonce)
    } catch (e: GetCredentialCancellationException) {
        // It is also what an app signed with a key that Google does not know gets.
        Log.w("Mazzo", "Google sign-in was cancelled", e)
        null
    }
}
