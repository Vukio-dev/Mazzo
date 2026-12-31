package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * What the maintainer tells players and the line about a newer version, at the app seam. Each Mazzo over the same database
 * stands for closing the app and opening it again from scratch.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NoticesTest {
    private val server = SimulatedServer()

    private val older = Notice(id = 1, es = "Hola", en = "Hello")
    private val newer = Notice(id = 2, es = "Adiós", en = "Goodbye")
    private val update = Notice(id = 3, es = "Actualiza", en = "Update", highestVersion = "1.9.0", hasUpdate = true)

    @Test
    fun oneShowsAtATimeFromTheNewestAndAClosedOneDoesNotComeBack() = noticesTest { database ->
        server.notices = Notices(listOf(newer, older))
        val mazzo = opened(database)
        // Without an account, and with the text in both languages for the screen to choose.
        assertEquals(newer, mazzo.notice.value)

        mazzo.closeNotice(newer)
        runCurrent()
        assertEquals(older, mazzo.notice.value)

        val again = opened(database)
        assertEquals(older, again.notice.value)
        again.closeNotice(older)
        runCurrent()
        assertEquals(null, again.notice.value)
        assertEquals(null, opened(database).notice.value)
    }

    @Test
    fun oneWithUpdateReturnsEachTimeThatMazzoOpensFromScratchUntilThePlayerUpdates() = noticesTest { database ->
        server.notices = Notices(listOf(update))
        repeat(2) {
            val mazzo = opened(database, "1.9.0")
            assertEquals(update, mazzo.notice.value)

            mazzo.closeNotice(update)
            // Coming back to it is not opening it from scratch.
            mazzo.closed()
            mazzo.opened()
            runCurrent()
            assertEquals(null, mazzo.notice.value)
        }
        assertEquals(null, opened(database, "1.10.0").notice.value)
    }

    @Test
    fun oneForOlderVersionsLeavesItsPlaceToTheNext() = noticesTest { database ->
        server.notices = Notices(listOf(update, older))

        assertEquals(update, opened(database, "1.2.0").notice.value)
        assertEquals(older, opened(database, "1.10.0").notice.value)
    }

    @Test
    fun oneThatEndsGoesTheNextTimeThatMazzoComesToTheFront() = noticesTest { database ->
        server.notices = Notices(listOf(older))
        val mazzo = opened(database)
        assertEquals(older, mazzo.notice.value)

        server.notices = Notices()
        mazzo.closed()
        mazzo.opened()
        runCurrent()
        assertEquals(null, mazzo.notice.value)
    }

    @Test
    fun theLineAboutANewVersionStaysQuietOnceClosedUntilTheNext() = noticesTest { database ->
        server.notices = Notices(latestVersion = "1.9.0")
        val mazzo = opened(database, "1.2.0")
        assertEquals("1.9.0", mazzo.newVersion.value)

        mazzo.closeNewVersion("1.9.0")
        runCurrent()
        assertEquals(null, mazzo.newVersion.value)
        assertEquals(null, opened(database, "1.2.0").newVersion.value)

        server.notices = Notices(latestVersion = "1.10.0")
        assertEquals("1.10.0", opened(database, "1.2.0").newVersion.value)
        assertEquals(null, opened(database, "1.10.0").newVersion.value)
        // One that was not announced yet.
        assertEquals(null, opened(database, "1.11.0").newVersion.value)
    }

    @Test
    fun theLineIsHiddenWhileANoticeWithUpdateShows() = noticesTest { database ->
        server.notices = Notices(listOf(update), latestVersion = "1.10.0")
        val mazzo = opened(database, "1.9.0")
        assertEquals(null, mazzo.newVersion.value)

        mazzo.closeNotice(update)
        runCurrent()
        assertEquals("1.10.0", mazzo.newVersion.value)

        server.notices = Notices(listOf(older), latestVersion = "1.10.0")
        val withoutUpdate = opened(database, "1.9.0")
        assertEquals(older, withoutUpdate.notice.value)
        assertEquals("1.10.0", withoutUpdate.newVersion.value)
    }

    @Test
    fun updatingLeadsToWhereMazzoWasInstalledFrom() = noticesTest { database ->
        server.notices = Notices(listOf(update), latestVersion = "1.10.0")

        val fromGitHub = opened(database, "1.9.0")
        assertEquals("https://github.com/Vukio-dev/Mazzo/releases/latest", fromGitHub.updateAddress)

        val fromPlay = opened(database, "1.9.0", isFromGooglePlay = true)
        assertEquals(update, fromPlay.notice.value)
        assertEquals("https://play.google.com/store/apps/details?id=dev.vukio.mazzo", fromPlay.updateAddress)
        // Google Play updates its own.
        fromPlay.closeNotice(update)
        runCurrent()
        assertEquals(null, fromPlay.newVersion.value)
    }

    @Test
    fun withoutAConnectionNothingShowsAndMazzoWorks() = noticesTest { database ->
        server.notices = Notices(listOf(older), latestVersion = "1.10.0")
        val mazzo = opened(database, "1.9.0")
        assertEquals(older, mazzo.notice.value)

        server.isReachable = false
        for (offline in listOf(mazzo.also { it.closed(); it.opened() }, opened(database, "1.9.0"))) {
            runCurrent()
            assertEquals(null, offline.notice.value)
            assertEquals(null, offline.newVersion.value)
        }
        own(mazzo, "OP01-016" to 1)
        assertEquals(1, mazzo.collection.value!!.size)
    }

    private fun noticesTest(test: suspend TestScope.(MazzoDatabase) -> Unit) = runTest {
        val database = testDatabase()
        test(database)
        database.close()
    }

    /** The app of that [version], on a phone without an account. */
    private fun TestScope.opened(database: MazzoDatabase, version: String = "1.1.0", isFromGooglePlay: Boolean = false): Mazzo {
        val mazzo = mazzo(
            database, server = server.device(), changelog = listOf(VersionNews(version, es = "", en = "")), isFromGooglePlay = isFromGooglePlay,
        )
        mazzo.opened()
        runCurrent()
        return mazzo
    }
}
