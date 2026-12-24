package com.vukio.mazzo

import androidx.compose.runtime.Composable

/** Shows [content] over everything else, also behind the system bars. */
@Composable
expect fun FullScreenDialog(onClose: () -> Unit, content: @Composable () -> Unit)
