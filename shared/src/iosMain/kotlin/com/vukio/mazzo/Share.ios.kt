package com.vukio.mazzo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.uikit.LocalUIViewController
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIPasteboard

@Composable
actual fun rememberShare(): (text: String) -> Unit {
    val screen = LocalUIViewController.current
    return remember(screen) {
        { text ->
            screen.presentViewController(UIActivityViewController(listOf(text), null), animated = true, completion = null)
        }
    }
}

@Composable
actual fun rememberCopy(): (text: String) -> Unit = remember { { text -> UIPasteboard.generalPasteboard.string = text } }
