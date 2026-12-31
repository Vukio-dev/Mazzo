package com.vukio.mazzo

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
        order(mazzo, "OP01-016" to 2)
        order(mazzo, "OP01-016" to 1, "OP01-025" to 1)

        assertEquals(listOf("OP01-016 x3", "OP01-025 x1"), onTheWay(mazzo))
        assertEquals(emptyList(), collection(mazzo))
        assertEquals(emptyList(), mazzo.tray.value)
        mazzo.enlarge(mazzo.search("OP01-016").first { it.printing.id == "OP01-016" }.printing)
        runCurrent()
        assertEquals(0 to 3, mazzo.large.value!!.let { it.quantity to it.onTheWay })
    }

    @Test
    fun undoPutsThemBackInTheTray() = mazzoTest { mazzo ->
        order(mazzo, "OP01-016" to 1)
        order(mazzo, "OP01-016" to 2)

        mazzo.undoEmptying()
        runCurrent()

        assertEquals(listOf("OP01-016 x1"), onTheWay(mazzo))
        assertEquals(2, mazzo.tray.value.sumOf { it.quantity })
        assertEquals(emptyList(), collection(mazzo))
    }

    @Test
    fun aQuantityIsLoweredOrRemoved() = mazzoTest { mazzo ->
        order(mazzo, "OP01-016" to 3, "OP01-025" to 2)

        mazzo.changeOnTheWay(printing(mazzo, "OP01-016"), -1)
        mazzo.changeOnTheWay(printing(mazzo, "OP01-025"), -10)
        runCurrent()

        assertEquals(listOf("OP01-016 x2"), onTheWay(mazzo))
        mazzo.changeOnTheWay(printing(mazzo, "OP01-016"), 20000)
        assertEquals(listOf("OP01-016 x10000"), onTheWay(mazzo))
    }

    @Test
    fun theySyncBetweenPhonesAndALostAnswerNeverCountsTwice() = syncTest { phone ->
        val first = phone()
        order(first, "OP01-016" to 2)
        signIn(first, "Ana")
        val second = signIn(phone(), "Ana")
        assertEquals(listOf("OP01-016 x2"), onTheWay(second))

        server.losesAnswers = true
        order(first, "OP01-016" to 1)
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
        val first = signIn(phone(), "Ana")
        order(first, "OP01-016" to 2)
        first.sync()
        val second = phone()
        order(second, "OP01-016" to 1)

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
        val first = signIn(phone(), "Ana")
        own(first, "OP01-025" to 1)
        first.sync()
        val second = phone()
        order(second, "OP01-016" to 1)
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
        val joined = signIn(phone(), "Ana")
        order(joined, "OP01-016" to 1)
        joined.sync()
        joined.signOut()
        runCurrent()
        assertEquals(emptyList(), onTheWay(joined))

        val unjoined = phone()
        order(unjoined, "OP01-025" to 1)
        unjoined.signIn { GoogleToken("ana", "") }
        runCurrent()
        unjoined.signOut()
        runCurrent()
        assertEquals(listOf("OP01-025 x1"), onTheWay(unjoined))
        assertNull(unjoined.account.value)
    }

    /** Sends Copies from the tray to "On the way", as a player would. */
    private suspend fun TestScope.order(mazzo: Mazzo, vararg quantities: Pair<String, Int>) {
        for ((id, quantity) in quantities) repeat(quantity) { mazzo.putInTray(cardPrinting(mazzo, id)) }
        runCurrent()
        mazzo.sendTrayOnTheWay()
        runCurrent()
    }

    private suspend fun cardPrinting(mazzo: Mazzo, id: String) =
        mazzo.search(id.substringBefore("_")).single { it.printing.id == id }

    private suspend fun printing(mazzo: Mazzo, id: String) = cardPrinting(mazzo, id).printing

    private fun TestScope.onTheWay(mazzo: Mazzo): List<String> {
        runCurrent()
        return text(mazzo.onTheWay.value)
    }

    private fun TestScope.collection(mazzo: Mazzo): List<String> {
        runCurrent()
        return text(mazzo.collection.value!!)
    }

    private fun text(cards: List<OwnedCard>) = cards.flatMap { it.copiesByPrinting }.map { "${it.printing.id} x${it.quantity}" }

    private fun syncTest(test: suspend TestScope.(() -> Mazzo) -> Unit) = runTest {
        val databases = mutableListOf<MazzoDatabase>()
        test { mazzo(testDatabase().also { databases += it }, server = server.device()) }
        databases.forEach { it.close() }
    }
}
