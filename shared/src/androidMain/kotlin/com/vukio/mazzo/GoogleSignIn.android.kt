package com.vukio.mazzo

import android.app.Activity
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import kotlin.uuid.Uuid

@Composable
actual fun rememberGoogleSignIn(): (suspend () -> GoogleToken?)? {
    val activity = LocalActivity.current ?: return null
    return remember(activity) { { askGoogle(activity) } }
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
