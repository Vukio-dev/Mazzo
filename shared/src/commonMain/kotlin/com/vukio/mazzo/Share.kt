package com.vukio.mazzo

import androidx.compose.runtime.Composable

/** Opens the phone's share menu with a plain text. */
@Composable
expect fun rememberShare(): (text: String) -> Unit
