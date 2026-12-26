package com.vukio.mazzo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.room3.Room
import java.io.ByteArrayOutputStream
import okio.Path.Companion.toOkioPath

fun openMazzo(context: Context, notifications: Notifications?): Mazzo {
    // Outside the backup, which has a limit of 25 MB.
    val files = context.noBackupFilesDir
    return openMazzo(
        Room.databaseBuilder<MazzoDatabase>(context, "mazzo.db"),
        connection(context),
        files.toOkioPath() / "pictures",
        freeSpace = files::getUsableSpace,
        compress = ::compress,
        notifications,
        isFromGooglePlay = context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName == "com.android.vending",
    )
}

private fun compress(picture: ByteArray): ByteArray {
    val bitmap = checkNotNull(BitmapFactory.decodeByteArray(picture, 0, picture.size)) { "Not a picture" }
    val compressed = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, compressed)) { "Not compressed" }
    return compressed.toByteArray()
}
