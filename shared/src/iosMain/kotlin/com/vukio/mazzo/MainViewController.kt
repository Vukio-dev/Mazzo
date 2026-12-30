package com.vukio.mazzo

import androidx.compose.ui.window.ComposeUIViewController
import androidx.room3.Room
import platform.Foundation.NSHomeDirectory
import platform.UIKit.UIViewController

private val mazzo = openMazzo(
    Room.databaseBuilder<MazzoDatabase>("${NSHomeDirectory()}/Documents/mazzo.db"),
    connection(),
    notifications = null,
    // shortcut: an iPhone would hear of the APK on GitHub. Say where it gets Mazzo from when there is a release for it.
    isFromGooglePlay = false,
)

fun MainViewController(): UIViewController = ComposeUIViewController { App(mazzo) }
