package com.vukio.mazzo

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

private val mazzo = Mazzo()

fun MainViewController(): UIViewController = ComposeUIViewController { App(mazzo) }
