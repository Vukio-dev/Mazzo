package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Marking Printings as Kept and what others see of it, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class KeptTest {
    private val server = SimulatedServer()
    private val databases = mutableListOf<MazzoDatabase>()

    @Test
    fun aMarkCoversEveryCopyAndStaysWithoutAnyUntilItIsRemoved() = keptTest {
        val database = database()
        val mazzo = mazzo(database)
        own(mazzo, "OP01-016" to 1, "OP01-016_p1" to 2)

        keep(mazzo, "OP01-016")
        assertEquals(listOf("OP01-016 x1 Kept", "OP01-016_p1 x2"), printings(mazzo))

        mazzo.removeOne(copies(mazzo, "OP01-016"))
        assertEquals(listOf("OP01-016 x0 Kept", "OP01-016_p1 x2"), printings(mazzo))
        // Without an account, after closing the app and with a new Copy.
        val reopened = mazzo(database)
        own(reopened, "OP01-016" to 1)
        assertEquals(listOf("OP01-016 x1 Kept", "OP01-016_p1 x2"), printings(reopened))

        keep(reopened, "OP01-016", isKept = false)
        assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x2"), printings(reopened))
    }

    @Test
    fun theFilterLeavesOnlyTheKeptPrintingsAndThePlaysetStillCountsEveryCopy() = keptTest {
        val mazzo = mazzo(database())
        own(mazzo, "OP01-016" to 4, "OP01-016_p1" to 1, "OP01-025" to 4, "OP02-024" to 5)
        keep(mazzo, "OP01-016_p1", "OP01-025")

        mazzo.browse(Browsing(isKept = true))
        assertEquals(1, mazzo.browsing.value.filters)
        assertEquals(listOf("OP01-016_p1 x1 Kept", "OP01-025 x4 Kept"), printings(mazzo))
        assertEquals(listOf("5/4", "4/4"), mazzo.collection.value!!.map { it.total })

        mazzo.browse(Browsing(playset = PlaysetFilter.Exceeded))
        assertEquals(listOf("OP01-016 x4", "OP01-016_p1 x1 Kept", "OP02-024 x5"), printings(mazzo))
        mazzo.browse(Browsing(playset = PlaysetFilter.Exceeded, isKept = true))
        assertEquals(listOf("OP01-016_p1 x1 Kept"), printings(mazzo))
    }

    @Test
    fun aPrintingThatIsNoLongerKeptStaysUntilTheFilterChanges() = keptTest {
        val mazzo = mazzo(database())
        own(mazzo, "OP01-016" to 1, "OP01-025" to 1)
        keep(mazzo, "OP01-016", "OP01-025")
        mazzo.browse(Browsing(isKept = true))

        keep(mazzo, "OP01-016", isKept = false)
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1 Kept"), printings(mazzo))

        mazzo.browse(Browsing(text = "zoro", isKept = true))
        mazzo.browse(Browsing(isKept = true))
        assertEquals(listOf("OP01-025 x1 Kept"), printings(mazzo))
    }

    @Test
    fun theFilterStillShowsAKeptPrintingWithoutCopiesAfterReopening() = keptTest {
        val database = database()
        val mazzo = mazzo(database)
        own(mazzo, "OP01-016" to 1)
        keep(mazzo, "OP01-016")
        mazzo.removeOne(copies(mazzo, "OP01-016"))
        runCurrent()
        assertTrue(copies(mazzo, "OP01-016").isJustRemoved)

        val reopened = mazzo(database)
        assertEquals(emptyList(), printings(reopened))
        assertTrue(reopened.hasKept.first())
        reopened.browse(Browsing(isKept = true))
        assertEquals(listOf("OP01-016 x0 Kept"), printings(reopened))
        assertEquals(listOf("0/4"), reopened.collection.value!!.map { it.total })
        assertEquals(listOf(1), reopened.collection.value!!.map { it.printings })
        assertFalse(copies(reopened, "OP01-016").isJustRemoved)

        keep(reopened, "OP01-016", isKept = false)
        reopened.browse(Browsing())
        reopened.browse(Browsing(isKept = true))
        assertEquals(emptyList(), printings(reopened))
        assertFalse(reopened.hasKept.first())
    }

    @Test
    fun severalAreChosenAcrossSearchesAndFilters() = keptTest {
        val mazzo = mazzo(database())
        own(mazzo, "OP01-016" to 1, "OP01-016_p1" to 1, "OP01-025" to 1, "OP02-024" to 1)
        mazzo.startChoosingToKeep()
        mazzo.browse(Browsing(text = "nami"))
        listOf("OP01-016", "OP01-016_p1").forEach { mazzo.chooseToKeep(PrintingId("en", it)) }
        mazzo.browse(Browsing(types = setOf("Stage")))
        mazzo.chooseToKeep(PrintingId("en", "OP02-024"))
        mazzo.browse(Browsing())
        // A second tap.
        mazzo.chooseToKeep(PrintingId("en", "OP01-016"))
        assertEquals(setOf(PrintingId("en", "OP01-016_p1"), PrintingId("en", "OP02-024")), mazzo.chosenToKeep.value)

        mazzo.keepChosen(true)
        assertNull(mazzo.chosenToKeep.value)
        assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x1 Kept", "OP01-025 x1", "OP02-024 x1 Kept"), printings(mazzo))

        mazzo.startChoosingToKeep()
        listOf("OP01-025", "OP02-024").forEach { mazzo.chooseToKeep(PrintingId("en", it)) }
        mazzo.keepChosen(false)
        assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x1 Kept", "OP01-025 x1", "OP02-024 x1"), printings(mazzo))
    }

    @Test
    fun goingBackOrLeavingStopsChoosingAndMarksNothing() = keptTest {
        for (leave in listOf<(Mazzo) -> Unit>({ it.goBack() }, { it.selectTab(Tab.Decks) }, { it.startAdding() }, { it.stopChoosingToKeep() })) {
            val mazzo = mazzo(database())
            own(mazzo, "OP01-016" to 1)
            mazzo.startChoosingToKeep()
            mazzo.chooseToKeep(PrintingId("en", "OP01-016"))

            leave(mazzo)

            assertNull(mazzo.chosenToKeep.value)
            mazzo.keepChosen(true)
            assertEquals(listOf("OP01-016 x1"), printings(mazzo))
        }
    }

    @Test
    fun theLastMarkToReachTheServerWins() = keptTest {
        val (first, second) = List(2) { mazzo(database(), server = server.device()) }
        own(first, "OP01-016" to 1, "OP01-025" to 1)
        listOf(first, second).forEach { signIn(it, "Ana") }
        keep(first, "OP01-016")
        first.sync()
        second.sync()
        assertEquals(listOf("OP01-016 x1 Kept", "OP01-025 x1"), printings(second))

        // Offline, the first one stops keeping it later than the second one does the opposite, but arrives before.
        server.isReachable = false
        keep(second, "OP01-016", isKept = false)
        keep(second, "OP01-016")
        keep(first, "OP01-016", isKept = false)
        keep(first, "OP01-025")
        server.isReachable = true
        first.sync()
        second.sync()
        first.sync()

        for (phone in listOf(first, second)) assertEquals(listOf("OP01-016 x1 Kept", "OP01-025 x1 Kept"), printings(phone))
    }

    @Test
    fun aMarkWhoseAnswerWasLostDoesNotArriveAgainOverALaterOne() = keptTest {
        val (first, second) = List(2) { mazzo(database(), server = server.device()) }
        own(first, "OP01-016" to 1)
        listOf(first, second).forEach { signIn(it, "Ana") }
        server.losesAnswers = true
        keep(first, "OP01-016")
        first.sync()
        server.losesAnswers = false
        second.sync()
        assertEquals(listOf("OP01-016 x1 Kept"), printings(second))
        keep(second, "OP01-016", isKept = false)
        second.sync()

        first.sync()
        second.sync()

        for (phone in listOf(first, second)) assertEquals(listOf("OP01-016 x1"), printings(phone))
    }

    @Test
    fun aMarkMadeDuringASyncIsSentLater() = keptTest {
        val (first, second) = List(2) { mazzo(database(), server = server.device()) }
        own(first, "OP01-016" to 1)
        listOf(first, second).forEach { signIn(it, "Ana") }
        keep(first, "OP01-016")
        server.whileAnswering = {
            server.whileAnswering = {}
            keep(first, "OP01-016", isKept = false)
        }
        first.sync()
        assertEquals(listOf("OP01-016 x1"), printings(first))

        first.sync()
        second.sync()
        assertEquals(listOf("OP01-016 x1"), printings(second))
    }

    @Test
    fun marksAloneNeverRaiseTheQuestionWhenSigningIn() = keptTest {
        val withCopies = mazzo(database(), server = server.device())
        own(withCopies, "OP01-016" to 1, "OP01-025" to 1)
        keep(withCopies, "OP01-025")
        signIn(withCopies, "Ana")
        // It had a Copy, and gave it away.
        val onlyMarks = mazzo(database(), server = server.device())
        own(onlyMarks, "OP01-016" to 1)
        keep(onlyMarks, "OP01-016")
        onlyMarks.removeOne(copies(onlyMarks, "OP01-016"))
        runCurrent()

        signIn(onlyMarks, "Ana")

        assertNull(onlyMarks.joinChoice.value)
        assertEquals(SyncState.Synced, onlyMarks.syncState.value)
        withCopies.sync()
        for (phone in listOf(withCopies, onlyMarks)) assertEquals(listOf("OP01-016 x1 Kept", "OP01-025 x1 Kept"), printings(phone))
    }

    @Test
    fun addingThePhoneToTheAccountKeepsTheMarksOfBothAndKeepingTheAccountOnlyItsOwn() = keptTest {
        val first = mazzo(database(), server = server.device())
        own(first, "OP01-016" to 1, "OP01-025" to 1)
        keep(first, "OP01-016")
        signIn(first, "Ana")

        val adding = mazzo(database(), server = server.device())
        own(adding, "OP01-016" to 1, "OP01-025" to 1)
        keep(adding, "OP01-025")
        val onlyAccount = mazzo(database(), server = server.device())
        own(onlyAccount, "OP02-024" to 1)
        keep(onlyAccount, "OP02-024")

        signIn(onlyAccount, "Ana")
        onlyAccount.keepOnlyAccount()
        assertEquals(listOf("OP01-016 x1 Kept", "OP01-025 x1"), printings(onlyAccount))
        // Not even the mark of a Printing that it no longer shows.
        own(onlyAccount, "OP02-024" to 1)
        assertEquals(listOf("OP01-016 x1 Kept", "OP01-025 x1", "OP02-024 x1"), printings(onlyAccount))
        onlyAccount.sync()

        signIn(adding, "Ana")
        adding.addToAccount()
        runCurrent()
        first.sync()
        for (phone in listOf(first, adding)) {
            assertEquals(listOf("OP01-016 x2 Kept", "OP01-025 x2 Kept", "OP02-024 x1"), printings(phone))
        }
    }

    @Test
    fun signingOutTakesTheMarksAwayFromThePhone() = keptTest {
        val mazzo = mazzo(database(), server = server.device())
        own(mazzo, "OP01-016" to 1)
        keep(mazzo, "OP01-016")
        signIn(mazzo, "Ana")

        mazzo.signOut()
        own(mazzo, "OP01-016" to 1)

        assertEquals(listOf("OP01-016 x1"), printings(mazzo))
    }

    @Test
    fun aFriendSeesWhatIsKeptWithItsQuantity() = keptTest {
        val (eva, ana) = friends("Eva", "Ana")
        own(ana, "OP01-016" to 2, "OP01-016_p1" to 3)
        keep(ana, "OP01-016_p1")
        ana.sync()
        eva.sync()
        assertEquals(listOf("OP01-016 x2", "OP01-016_p1 x3 Kept"), ofFriend(eva))

        // Without a change to any quantity.
        keep(ana, "OP01-016_p1", isKept = false)
        keep(ana, "OP01-016")
        ana.sync()
        eva.sync()
        assertEquals(listOf("OP01-016 x2 Kept", "OP01-016_p1 x3"), ofFriend(eva))
    }

    @Test
    fun aDeckCountsOnTheCopiesThatAFriendDoesNotKeepAndOnAllOfThePlayer() = keptTest {
        val (eva, ana, luis) = friends("Eva", "Ana", "Luis")
        own(eva, "OP01-016" to 1)
        keep(eva, "OP01-016")
        own(ana, "OP01-016" to 1, "OP01-016_p1" to 4)
        keep(ana, "OP01-016_p1")
        own(luis, "OP01-016" to 4)
        keep(luis, "OP01-016")
        listOf(ana, luis, eva).forEach { it.sync() }
        put(eva, create(eva, "Nami"), "OP01-016" to 4)

        val row = decks(eva).single().main.single()
        assertEquals(listOf("Ana: OP01-016 x1"), row.asked.map { asked -> "${asked.giver.name}: " + asked.copies.joinToString { it.asText() } })
        assertEquals(listOf(1, 2), listOf(row.owned, row.toBuy))
        assertEquals(listOf("Ana"), row.asked.map { it.giver.name } + row.otherFriends.map { it.name })
    }

    @Test
    fun aPhoneWithAnOlderVersionNeitherSeesNorErasesTheMarks() = keptTest {
        val new = mazzo(database(), server = server.device())
        own(new, "OP01-016" to 1)
        keep(new, "OP01-016")
        signIn(new, "Ana")

        val old = mazzo(database(), server = server.device(isOld = true))
        old.signIn { GoogleToken("ana", "") }
        assertEquals(listOf("OP01-016 x1"), printings(old))
        old.removeOne(copies(old, "OP01-016"))
        runCurrent()
        own(old, "OP01-016" to 2)
        old.sync()
        new.sync()

        assertEquals(listOf("OP01-016 x2 Kept"), printings(new))
    }

    private fun keptTest(test: suspend TestScope.() -> Unit) = runTest {
        test()
        databases.forEach { it.close() }
    }

    private fun TestScope.database() = testDatabase().also { databases += it }

    /** The first one is a Friend of all the others. */
    private suspend fun TestScope.friends(vararg names: String): List<Mazzo> {
        val phones = names.map { signedIn(database(), it, server.device()) }
        for (other in phones.drop(1)) {
            other.requestFriend(phones.first().friends.value!!.code)
            phones.first().requestFriend(other.friends.value!!.code)
            runCurrent()
        }
        return phones
    }

    private fun TestScope.keep(mazzo: Mazzo, vararg ids: String, isKept: Boolean = true) {
        mazzo.keep(ids.map { PrintingId("en", it) }.toSet(), isKept)
        runCurrent()
    }

    private fun TestScope.copies(mazzo: Mazzo, id: String): PrintingCopies {
        runCurrent()
        return mazzo.collection.value!!.flatMap { it.copiesByPrinting }.single { it.printing.id == id }
    }

    private fun PrintingCopies.asText() = "${printing.id} x$quantity" + if (isKept) " Kept" else ""

    private fun TestScope.printings(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.collection.value!!.flatMap { it.copiesByPrinting }.map { it.asText() }
    }

    private suspend fun TestScope.ofFriend(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.friendCollection(mazzo.friendList.value.single().player).first().flatMap { it.copiesByPrinting }.map { it.asText() }
    }
}
