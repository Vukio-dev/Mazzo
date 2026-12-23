package com.vukio.mazzo

import androidx.compose.runtime.Composable

/** The iPhone version will need Google's own library, and Sign in with Apple beside it. */
@Composable
actual fun rememberGoogleSignIn(): (suspend () -> GoogleToken?)? = null
