package com.vukio.mazzo

import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.SYSTEM

/** The full-size pictures of the cards that the player and their Friends own, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class FullPicturesTest {
    private val directory = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "mazzo-${Random.nextLong()}"
    private val connection = MutableStateFlow(Connection.WiFi)
    private var freeSpace = Long.MAX_VALUE
    private var failsToWrite = false

    /** The addresses asked for, by the id of their Printing. */
    private val asked = mutableListOf<String>()
    private var download: suspend (id: String) -> String = { "picture of $it" }

    private val files = object : ForwardingFileSystem(FileSystem.SYSTEM) {
        override fun atomicMove(source: Path, target: Path) {
            if (failsToWrite) throw IOException("No space left on device")
            super.atomicMove(source, target)
        }
    }

    @AfterTest
    fun deleteFiles() = FileSystem.SYSTEM.deleteRecursively(directory)

    @Test
    fun onWiFiThoseOfThePlayerArriveBeforeThoseOfFriends() = runTest {
        val ana = friendOfLuis(own = "OP02-024", ofLuis = "OP01-016")
        assertEquals(emptyList(), asked, "With the app closed")

        ana.opened()

        assertEquals(listOf("OP01-016", "OP02-024"), kept(ana))
        assertEquals(listOf("OP02-024", "OP01-016"), asked)
    }

    @Test
    fun onMobileDataNothingIsDownloadedUntilThereIsWiFi() = pictureTest { mazzo ->
        connection.value = Connection.Mobile
        mazzo.opened()
        own(mazzo, "OP01-016" to 1)
        assertEquals(emptyList(), kept(mazzo))
        assertEquals(emptyList(), asked)

        connection.value = Connection.WiFi

        assertEquals(listOf("OP01-016"), kept(mazzo))
    }

    @Test
    fun aPictureGoesWithTheLastCopyEvenWithoutAConnection() = pictureTest { mazzo ->
        mazzo.opened()
        own(mazzo, "OP01-016" to 2, "OP01-025" to 1)
        assertEquals(listOf("OP01-016", "OP01-025"), kept(mazzo))
        connection.value = Connection.None

        mazzo.removeOne(copies(mazzo, "OP01-016"))
        assertEquals(listOf("OP01-016", "OP01-025"), kept(mazzo))
        mazzo.removeOne(copies(mazzo, "OP01-016"))

        assertEquals(listOf("OP01-025"), kept(mazzo))
    }

    @Test
    fun thoseThatOnlyAFriendOwnsGoWithTheFriendship() = runTest {
        val ana = friendOfLuis(own = "OP02-024", ofLuis = "OP01-016")
        ana.opened()
        assertEquals(listOf("OP01-016", "OP02-024"), kept(ana))

        ana.endFriendship(ana.friendList.value.single())

        assertEquals(listOf("OP02-024"), kept(ana))
    }

    @Test
    fun signingOutDeletesThemAll() = runTest {
        val ana = friendOfLuis(own = "OP02-024", ofLuis = "OP01-016")
        ana.opened()
        assertEquals(listOf("OP01-016", "OP02-024"), kept(ana))

        ana.signOut()

        assertEquals(emptyList(), kept(ana))
        assertEquals(emptyList(), FileSystem.SYSTEM.list(directory))
    }

    @Test
    fun anInterruptedDownloadContinuesWithWhatIsMissing() = pictureTest { mazzo ->
        own(mazzo, "OP01-016" to 1, "OP01-025" to 1)
        download = { if (it == "OP01-025") CompletableDeferred<String>().await() else "picture of $it" }
        mazzo.opened()
        assertEquals(listOf("OP01-016"), kept(mazzo))
        mazzo.closed()
        runCurrent()

        download = { "picture of $it" }
        mazzo.opened()

        assertEquals(listOf("OP01-016", "OP01-025"), kept(mazzo))
        assertEquals(listOf("OP01-016", "OP01-025", "OP01-025"), asked)
    }

    @Test
    fun onePictureThatFailsDoesNotStopTheOthers() = pictureTest { mazzo ->
        own(mazzo, "OP01-016" to 1, "OP01-025" to 1)
        download = { if (it == "OP01-016") error("Not found") else "picture of $it" }

        mazzo.opened()

        assertEquals(listOf("OP01-025"), kept(mazzo))
    }

    @Test
    fun aFullPhoneWaitsForRoom() = pictureTest { mazzo ->
        own(mazzo, "OP01-016" to 1, "OP01-025" to 1)
        freeSpace = 1_000_000
        mazzo.opened()
        assertEquals(emptyList(), kept(mazzo))
        assertEquals(emptyList(), asked)

        // It can also fill up in the middle.
        freeSpace = Long.MAX_VALUE
        failsToWrite = true
        reopen(mazzo)
        assertEquals(emptyList(), kept(mazzo))
        assertEquals(1, asked.size)
        assertEquals(emptyList(), FileSystem.SYSTEM.list(directory), "Nothing half written")

        failsToWrite = false
        reopen(mazzo)
        assertEquals(listOf("OP01-016", "OP01-025"), kept(mazzo))
    }

    private fun TestScope.reopen(mazzo: Mazzo) {
        mazzo.closed()
        runCurrent()
        mazzo.opened()
    }

    private fun pictureTest(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        test(phone(database))
        database.close()
    }

    private fun TestScope.phone(database: MazzoDatabase, server: Server = SimulatedServer().device()) =
        mazzo(database, server = server, connection = connection, pictures = pictures())

    private fun pictures() = KeptPictures(directory, files, { freeSpace }) { url ->
        val id = url.substringAfterLast("/").removeSuffix(".png")
        asked += id
        download(id).encodeToByteArray()
    }

    /** Ana, whose app is not open yet, with a Copy of [own] and a Friend who has one of [ofLuis]. */
    private suspend fun TestScope.friendOfLuis(own: String, ofLuis: String): Mazzo {
        val server = SimulatedServer()
        val luis = signedIn(testDatabase(), "Luis", server.device())
        own(luis, ofLuis to 1)
        luis.sync()
        val ana = signIn(phone(testDatabase(), server.device()), "Ana")
        own(ana, own to 1)
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        runCurrent()
        return ana
    }

    private fun copies(mazzo: Mazzo, id: String) =
        mazzo.collection.value!!.flatMap { it.copiesByPrinting }.single { it.printing.id == id }

    /** The Printings whose whole picture can be seen offline. */
    private suspend fun TestScope.kept(mazzo: Mazzo): List<String> {
        runCurrent()
        return listOf("OP01-016", "OP01-025", "OP02-024").filter { id ->
            val picture = mazzo.keptPicture(mazzo.search(id).first { it.printing.id == id }.printing) ?: return@filter false
            assertEquals("picture of $id", FileSystem.SYSTEM.read(picture) { readUtf8() })
            true
        }
    }
}
