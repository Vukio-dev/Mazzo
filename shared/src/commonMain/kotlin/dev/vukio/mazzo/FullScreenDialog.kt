package dev.vukio.mazzo

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties

/** Shows [content] over everything else, also behind the system bars. */
@Composable
expect fun FullScreenDialog(onClose: () -> Unit, content: @Composable () -> Unit)

/** For a dialog that keeps itself above the keyboard with its own padding. */
expect val aboveKeyboard: DialogProperties
