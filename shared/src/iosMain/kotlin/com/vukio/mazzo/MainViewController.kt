package com.vukio.mazzo

import androidx.compose.ui.window.ComposeUIViewController
import androidx.room3.Room
import platform.Foundation.NSHomeDirectory
import platform.UIKit.UIViewController

private val mazzo = openMazzo(Room.databaseBuilder<MazzoDatabase>("${NSHomeDirectory()}/Documents/mazzo.db"), connection())

fun MainViewController(): UIViewController = ComposeUIViewController { App(mazzo) }
