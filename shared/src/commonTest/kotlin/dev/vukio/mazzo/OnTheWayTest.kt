package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Cards bought that have not arrived yet, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnTheWayTest {
    private val server = SimulatedServer()

    @Test
    fun theTrayGoesOnTheWayAndAddsUpWithoutCountingAsCopies() = mazzoTest { mazzo ->
        sendOnTheWay(mazzo, "OP01-016" to 2)
        sendOnTheWay(mazzo, "OP01-016" to 1, "OP01-025" to 1)

        assertEquals(listOf("OP01-016 x3", "OP01-025 x1"), onTheWay(mazzo))
        assertEquals(emptyList(), collection(mazzo))
        assertEquals(emptyList(), mazzo.tray.value)
        mazzo.enlarge(mazzo.search("OP01-016").first { it.printing.id == "OP01-016" }.printing)
        runCurrent()
        assertEquals(0 to 3, mazzo.large.value!!.let { it.quantity to it.onTheWay })
    }

    @Test
    fun undoPutsThemBackInTheTray() = mazzoTest { mazzo ->
        sendOnTheWay(mazzo, "OP01-016" to 1)
        sendOnTheWay(mazzo, "OP01-016" to 2)

        mazzo.undoEmptying()
        runCurrent()

        assertEquals(listOf("OP01-016 x1"), onTheWay(mazzo))
        assertEquals(2, mazzo.tray.value.sumOf { it.quantity })
        assertEquals(emptyList(), collection(mazzo))
    }

    @Test
    fun aQuantityIsLoweredOrRemoved() = mazzoTest { mazzo ->
        sendOnTheWay(mazzo, "OP01-016" to 3, "OP01-025" to 2)

        mazzo.changeOnTheWay(printing(mazzo, "OP01-016"), -1)
        mazzo.changeOnTheWay(printing(mazzo, "OP01-025"), -10)
        runCurrent()

        assertEquals(listOf("OP01-016 x2"), onTheWay(mazzo))
        mazzo.changeOnTheWay(printing(mazzo, "OP01-016"), 20000)
        assertEquals(listOf("OP01-016 x10000"), onTheWay(mazzo))
    }

    @Test
    fun theySyncBetweenPhonesAndALostAnswerNeverCountsTwice() = syncTest { phone ->
        val first = phone(false)
        sendOnTheWay(first, "OP01-016" to 2)
        signIn(first, "Ana")
        val second = signIn(phone(false), "Ana")
        assertEquals(listOf("OP01-016 x2"), onTheWay(second))

        server.losesAnswers = true
        sendOnTheWay(first, "OP01-016" to 1)
        first.sync()
        server.losesAnswers = false
        second.changeOnTheWay(printing(second, "OP01-016"), -1)
        runCurrent()
        repeat(2) { listOf(first, second).forEach { it.sync() } }

        assertEquals(listOf("OP01-016 x2"), server.onTheWay("ana"))
        assertEquals(listOf("OP01-016 x2"), onTheWay(first))
        assertEquals(listOf("OP01-016 x2"), onTheWay(second))
        assertEquals(emptyList(), server.collection("ana"))
    }

    @Test
    fun theyRaiseTheQuestionAboutDataInBothPlacesAndAddingSumsThem() = syncTest { phone ->
        val first = signIn(phone(false), "Ana")
        sendOnTheWay(first, "OP01-016" to 2)
        first.sync()
        val second = phone(false)
        sendOnTheWay(second, "OP01-016" to 1)

        second.signIn { GoogleToken("ana", "") }
        runCurrent()
        assertEquals(JoinChoice(Amounts(1, 0), Amounts(2, 0)), second.joinChoice.value)
        second.addToAccount()
        runCurrent()

        assertEquals(listOf("OP01-016 x3"), server.onTheWay("ana"))
        assertEquals(listOf("OP01-016 x3"), onTheWay(second))
    }

    @Test
    fun keepingOnlyTheAccountRemovesThoseOfThePhone() = syncTest { phone ->
        val first = signIn(phone(false), "Ana")
        own(first, "OP01-025" to 1)
        first.sync()
        val second = phone(false)
        sendOnTheWay(second, "OP01-016" to 1)
        second.signIn { GoogleToken("ana", "") }
        runCurrent()

        second.keepOnlyAccount()
        runCurrent()

        assertEquals(emptyList(), onTheWay(second))
        assertEquals(listOf("OP01-025 x1"), collection(second))
        assertEquals(emptyList(), server.onTheWay("ana"))
    }

    @Test
    fun signingOutRemovesThemOnlyIfTheyWerePartOfTheAccount() = syncTest { phone ->
        val joined = signIn(phone(false), "Ana")
        sendOnTheWay(joined, "OP01-016" to 1)
        joined.sync()
        joined.signOut()
        runCurrent()
        assertEquals(emptyList(), onTheWay(joined))

        val unjoined = phone(false)
        sendOnTheWay(unjoined, "OP01-025" to 1)
        unjoined.signIn { GoogleToken("ana", "") }
        runCurrent()
        unjoined.signOut()
        runCurrent()
        assertEquals(listOf("OP01-025 x1"), onTheWay(unjoined))
        assertNull(unjoined.account.value)
    }

    @Test
    fun partOfAQuantityAllOfItOrTheWholeListArrives() = mazzoTest { mazzo ->
        sendOnTheWay(mazzo, "OP01-016" to 3, "OP01-025" to 2)

        mazzo.arrive(printing(mazzo, "OP01-016"), 2)
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), onTheWay(mazzo))
        assertEquals(listOf("OP01-016 x2"), collection(mazzo))
        // Never more than is on the way.
        mazzo.arrive(printing(mazzo, "OP01-016"), 9)
        assertEquals(listOf("OP01-025 x2"), onTheWay(mazzo))
        sendOnTheWay(mazzo, "OP01-016" to 1)
        mazzo.arriveAll()

        assertEquals(emptyList(), onTheWay(mazzo))
        assertEquals(listOf("OP01-016 x4", "OP01-025 x2"), collection(mazzo).sorted())
    }

    @Test
    fun theListClosesWhenNothingIsLeftOnTheWay() = mazzoTest { mazzo ->
        sendOnTheWay(mazzo, "OP01-016" to 2)
        mazzo.open(OpenOnTheWay)

        mazzo.arrive(printing(mazzo, "OP01-016"), 1)
        runCurrent()
        assertEquals(OpenOnTheWay, mazzo.navigation.value.screen)
        mazzo.arrive(printing(mazzo, "OP01-016"), 1)
        runCurrent()

        assertEquals(Tab.Collection, mazzo.navigation.value.screen)
    }

    @Test
    fun twoPhonesThatMarkTheSameOnesGetThemOnce() = syncTest { phone ->
        val (first, second) = twoPhones(phone, "OP01-016" to 4)

        first.arrive(printing(first, "OP01-016"), 4)
        second.arriveAll()
        runCurrent()
        listOf(first, second, first).forEach { it.sync() }

        assertEquals(listOf("OP01-016 x4"), server.collection("ana"))
        assertEquals(emptyList(), server.onTheWay("ana"))
        for (mazzo in listOf(first, second)) {
            assertEquals(listOf("OP01-016 x4"), collection(mazzo))
            assertEquals(emptyList(), onTheWay(mazzo))
        }
    }

    @Test
    fun aLostAnswerNeverCountsAnArrivalTwice() = syncTest { phone ->
        val (first, second) = twoPhones(phone, "OP01-016" to 4)

        server.losesAnswers = true
        first.arrive(printing(first, "OP01-016"), 3)
        runCurrent()
        first.sync()
        server.losesAnswers = false
        repeat(2) { listOf(first, second).forEach { it.sync() } }

        assertEquals(listOf("OP01-016 x3"), server.collection("ana"))
        assertEquals(listOf("OP01-016 x1"), server.onTheWay("ana"))
        for (mazzo in listOf(first, second)) {
            assertEquals(listOf("OP01-016 x3"), collection(mazzo))
            assertEquals(listOf("OP01-016 x1"), onTheWay(mazzo))
        }
    }

    @Test
    fun whatTheAccountHasNoRoomForStaysOnTheWayOnThePhoneToo() = syncTest { phone ->
        val (first) = twoPhones(phone, "OP01-016" to 2)
        server.mostPrintings = 0

        first.arriveAll()
        runCurrent()
        first.sync()

        assertEquals(emptyList(), server.collection("ana"))
        assertEquals(listOf("OP01-016 x2"), server.onTheWay("ana"))
        assertEquals(listOf("OP01-016 x2"), onTheWay(first))
        assertEquals(emptyList(), collection(first).filterNot { it.endsWith("x0") })
    }

    @Test
    fun anArrivalMarkedDuringASyncMovesOnlyWhatTheOtherPhoneLeft() = syncTest { phone ->
        val (first, second) = twoPhones(phone, "OP01-016" to 4)
        first.arrive(printing(first, "OP01-016"), 3)
        runCurrent()
        first.sync()

        whileSecondSyncs(second) { second.arriveAll() }

        assertEquals(listOf("OP01-016 x4"), collection(second))
        assertEquals(emptyList(), onTheWay(second))
    }

    @Test
    fun anArrivalMarkedDuringASyncFitsWhatIsNowOnTheWay() = syncTest { phone ->
        val (first, second) = twoPhones(phone, "OP01-016" to 4)
        // Only what is on the way changes in the account.
        first.changeOnTheWay(printing(first, "OP01-016"), -3)
        runCurrent()
        first.sync()

        whileSecondSyncs(second) { second.arriveAll() }

        assertEquals(listOf("OP01-016 x1"), collection(second))
        assertEquals(emptyList(), onTheWay(second))
    }

    @Test
    fun anArrivalMarkedDuringASyncStaysOverTheCopiesOfTheOtherPhone() = syncTest { phone ->
        val (first, second) = twoPhones(phone, "OP01-016" to 4)
        // Only the Copies change in the account.
        own(first, "OP01-016" to 2)
        first.sync()

        whileSecondSyncs(second) {
            second.arrive(printing(second, "OP01-016"), 3)
        }

        assertEquals(listOf("OP01-016 x5"), collection(second))
        assertEquals(listOf("OP01-016 x1"), onTheWay(second))
        second.sync()
        assertEquals(listOf("OP01-016 x5"), server.collection("ana"))
        assertEquals(listOf("OP01-016 x5"), collection(second))
    }

    @Test
    fun theOldVersionGetsWhatArrivesAsCopies() = syncTest { phone ->
        val (first) = twoPhones(phone, "OP01-016" to 2)
        val old = signIn(phone(true), "Ana")

        first.arriveAll()
        runCurrent()
        first.sync()
        old.sync()

        assertEquals(listOf("OP01-016 x2"), collection(old))
    }

    /** Both in Ana's account, with those on the way. */
    private suspend fun TestScope.twoPhones(phone: (Boolean) -> Mazzo, vararg coming: Pair<String, Int>): List<Mazzo> {
        val first = phone(false)
        sendOnTheWay(first, *coming)
        signIn(first, "Ana")
        return listOf(first, signIn(phone(false), "Ana"))
    }

    /** What the player does on a phone before the answer of its sync arrives, after which it loses the connection. */
    private suspend fun TestScope.whileSecondSyncs(mazzo: Mazzo, act: suspend () -> Unit) {
        server.whileAnswering = {
            server.whileAnswering = {}
            act()
            runCurrent()
            server.isReachable = false
        }
        mazzo.sync()
        runCurrent()
        server.isReachable = true
    }

    private suspend fun cardPrinting(mazzo: Mazzo, id: String) =
        mazzo.search(id.substringBefore("_")).single { it.printing.id == id }

    private suspend fun printing(mazzo: Mazzo, id: String) = cardPrinting(mazzo, id).printing

    private fun TestScope.collection(mazzo: Mazzo): List<String> {
        runCurrent()
        return text(mazzo.collection.value!!)
    }

    private fun text(cards: List<OwnedCard>) = cards.flatMap { it.copiesByPrinting }.map { "${it.printing.id} x${it.quantity}" }

    private fun syncTest(test: suspend TestScope.((isOld: Boolean) -> Mazzo) -> Unit) = runTest {
        val databases = mutableListOf<MazzoDatabase>()
        test { mazzo(testDatabase().also { databases += it }, server = server.device(it)) }
        databases.forEach { it.close() }
    }
}
