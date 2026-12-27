package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What an update brings, at the app seam. Each Mazzo over the same database stands for closing the app and opening it again. */
@OptIn(ExperimentalCoroutinesApi::class)
class WhatsNewTest {
    private val changelog = listOf(
        VersionNews("1.10.0", es = "Tercera", en = "Third"),
        VersionNews("1.9.0", es = "Segunda", en = "Second"),
        VersionNews("1.1.0", es = "Primera", en = "First"),
    )

    @Test
    fun aFirstInstallShowsNothing() = whatsNewTest { database ->
        assertEquals(emptyList(), shown(opened(database, "1.1.0")))
        assertEquals(emptyList(), shown(opened(database, "1.1.0")))
    }

    @Test
    fun anUpdateShowsEveryMissedVersionOnceNewestFirst() = whatsNewTest { database ->
        opened(database, "1.1.0")

        val updated = opened(database, "1.10.0")
        // Never connected, and with the text in both languages for the screen to choose.
        assertEquals(changelog.take(2), updated.whatsNew.value)
        // Until the player closes it, it was not seen.
        assertEquals(listOf("1.10.0", "1.9.0"), shown(opened(database, "1.10.0")))

        updated.closeWhatsNew()
        assertEquals(emptyList(), shown(updated))
        assertEquals(emptyList(), shown(opened(database, "1.10.0")))
    }

    @Test
    fun profileShowsEveryVersionAgain() = whatsNewTest { database ->
        val mazzo = opened(database, "1.9.0")

        mazzo.showWhatsNew()
        assertEquals(listOf("1.9.0", "1.1.0"), shown(mazzo))

        mazzo.closeWhatsNew()
        assertEquals(emptyList(), shown(mazzo))
    }

    @Test
    fun afterALinkOrANotificationItWaitsForTheNextNormalOpening() = whatsNewTest { database ->
        opened(database, "1.1.0")
        val link = Opening.FriendLink("https://mazzo.vukio.dev/add/MZ-7K4QP")
        for (opening in listOf(link, Opening.Friends, Opening.Trades, Opening.Communities)) {
            val updated = opened(database, "1.9.0", opening)
            assertEquals(emptyList(), shown(updated))

            updated.closed()
            updated.opened()
            assertEquals(listOf("1.9.0"), shown(updated))
        }
    }

    /** Android may say what opened it before or after showing it. */
    @Test
    fun aNotificationThatOpensMazzoAgainHidesIt() = whatsNewTest { database ->
        opened(database, "1.1.0")
        val updated = opened(database, "1.9.0")
        assertEquals(listOf("1.9.0"), shown(updated))

        updated.closed()
        updated.opened()
        updated.handle(Opening.Trades)
        assertEquals(emptyList(), shown(updated))
        assertEquals(listOf("1.9.0"), shown(opened(database, "1.9.0")))
    }

    private fun whatsNewTest(test: suspend TestScope.(MazzoDatabase) -> Unit) = runTest {
        val database = testDatabase()
        test(database)
        database.close()
    }

    /** The app of that [version], after [opening] or else its icon opened it. */
    private fun TestScope.opened(database: MazzoDatabase, version: String, opening: Opening? = null): Mazzo {
        val mazzo = mazzo(database, changelog = changelog.dropWhile { it.version != version })
        opening?.let(mazzo::handle)
        mazzo.opened()
        runCurrent()
        return mazzo
    }

    private fun TestScope.shown(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.whatsNew.value.map { it.version }
    }
}
