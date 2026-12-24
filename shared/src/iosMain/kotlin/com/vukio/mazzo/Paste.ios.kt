package com.vukio.mazzo

import androidx.compose.runtime.Composable
import platform.UIKit.UIPasteboard

@Composable
actual fun rememberPaste(): () -> String? = { UIPasteboard.generalPasteboard.string }
