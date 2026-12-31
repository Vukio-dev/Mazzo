package dev.vukio.mazzo

import androidx.compose.runtime.Composable

/** On iPhone cards are only added by hand. */
@Composable
actual fun rememberScanner(): Scanner? = null

@Composable
actual fun rememberCameraSettings(): (() -> Unit)? = null
