package com.vukio.mazzo

import androidx.compose.runtime.Composable

/** Reads the text that the player copied last, or null if it is something else. Nothing is read until it is called. */
@Composable
expect fun rememberPaste(): () -> String?
