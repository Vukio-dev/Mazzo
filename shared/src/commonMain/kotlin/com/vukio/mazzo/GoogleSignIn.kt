package com.vukio.mazzo

import androidx.compose.runtime.Composable

/** Asks the player for a Google account and returns null if they cancel. Null on a phone where it does not work yet. */
@Composable
expect fun rememberGoogleSignIn(): (suspend () -> GoogleToken?)?
