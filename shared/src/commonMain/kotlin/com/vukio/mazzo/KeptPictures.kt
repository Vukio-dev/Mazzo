package com.vukio.mazzo

import kotlinx.coroutines.CancellationException
import okio.FileSystem
import okio.IOException
import okio.Path

/** How the phone reaches the internet. A Wi-Fi network that charges for data counts as [Mobile]. */
enum class Connection { None, Mobile, WiFi }

/** Below this many bytes free, no more pictures are downloaded, so that they never fill the phone. */
private const val LEAST_FREE_SPACE = 200L * 1024 * 1024

/** The full-size pictures that stay on the phone, in a [directory] that has nothing else. */
class KeptPictures(
    private val directory: Path,
    private val files: FileSystem,
    /** In bytes. */
    private val freeSpace: () -> Long,
    /** Gives the picture at an address, compressed, or fails. */
    private val download: suspend (url: String) -> ByteArray,
) {
    private fun file(printing: PrintingId) = directory / "${printing.language}-${printing.id}"

    /** The picture of [printing], or null if it is not on the phone. */
    fun find(printing: Printing): Path? = file(printing.identity).takeIf(files::exists)

    /** Deletes the pictures of any other Printing, and what an interrupted download left. */
    fun keepOnly(printings: List<PrintingId>) {
        val kept = printings.map(::file).toSet()
        try {
            files.listOrNull(directory).orEmpty().filter { it !in kept }.forEach { files.delete(it) }
        } catch (_: IOException) {
            // The next time tries again.
        }
    }

    // shortcut: a picture that the source replaces is not downloaded again. Keep its address too if that happens.
    /** Downloads the pictures of [printings] that are missing, in their order. */
    suspend fun download(printings: List<Printing>) {
        for (printing in printings) {
            if (find(printing) != null) continue
            if (freeSpace() < LEAST_FREE_SPACE) return
            val picture = try {
                download(printing.picture)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The others may work. This one is tried again the next time.
                continue
            }
            if (!save(picture, file(printing.identity))) return
        }
    }

    /** False if it does not fit. */
    private fun save(picture: ByteArray, file: Path): Boolean {
        val unfinished = directory / "unfinished"
        return try {
            files.createDirectories(directory)
            files.write(unfinished) { write(picture) }
            files.atomicMove(unfinished, file)
            true
        } catch (_: IOException) {
            try {
                files.delete(unfinished)
            } catch (_: IOException) {
                // It may not exist, and [keepOnly] deletes it otherwise.
            }
            false
        }
    }
}
