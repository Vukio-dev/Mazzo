package com.vukio.mazzo

import android.content.Context
import androidx.room3.Room
import kotlin.concurrent.thread

fun openMazzo(context: Context, notifications: Notifications?): Mazzo {
    // Versions 1.0.x downloaded there the pictures of every owned card, and nothing else deletes them.
    thread { context.noBackupFilesDir.resolve("pictures").deleteRecursively() }
    return openMazzo(
        Room.databaseBuilder<MazzoDatabase>(context, "mazzo.db"),
        connection(context),
        notifications,
        isFromGooglePlay = context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName == "com.android.vending",
    )
}
