package com.vukio.mazzo

import androidx.compose.ui.window.ComposeUIViewController
import androidx.room3.Room
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import okio.Path.Companion.toPath
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSNumber
import platform.Foundation.create
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIViewController
import platform.posix.memcpy

private val mazzo = openMazzo(
    Room.databaseBuilder<MazzoDatabase>("${NSHomeDirectory()}/Documents/mazzo.db"),
    connection(),
    // Outside the backup. The system only empties it when the phone is full, and then they download again.
    "${NSHomeDirectory()}/Library/Caches/full-pictures".toPath(),
    ::freeSpace,
    ::compress,
    notifications = null,
    // shortcut: an iPhone would hear of the APK on GitHub. Say where it gets Mazzo from when there is a release for it.
    isFromGooglePlay = false,
)

fun MainViewController(): UIViewController = ComposeUIViewController { App(mazzo) }

@OptIn(ExperimentalForeignApi::class)
private fun freeSpace(): Long {
    val attributes = NSFileManager.defaultManager.attributesOfFileSystemForPath(NSHomeDirectory(), error = null)
    return (attributes?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: 0
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun compress(picture: ByteArray): ByteArray {
    val data = picture.usePinned { NSData.create(bytes = it.addressOf(0), length = picture.size.toULong()) }
    val compressed = checkNotNull(UIImage.imageWithData(data)?.let { UIImageJPEGRepresentation(it, 0.7) }) { "Not a picture" }
    return ByteArray(compressed.length.toInt()).also { bytes ->
        bytes.usePinned { memcpy(it.addressOf(0), compressed.bytes, compressed.length) }
    }
}
