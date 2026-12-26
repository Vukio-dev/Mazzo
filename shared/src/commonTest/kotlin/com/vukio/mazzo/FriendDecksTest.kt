package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The warning before asking a Friend for what one of their Decks uses, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendDecksTest {
    private val server = SimulatedServer()

    @Test
    fun aProposalWarnsOnlyFromTheCopyThatWouldLeaveTheDeckShort() = decksTest { ana, dani ->
        own(dani, "OP01-016" to 8, "OP01-025" to 1)
        put(dani, create(dani, "Zoro"), "OP01-016" to 4)
        syncAll(dani, ana)

        assertFalse(warns(ana, "OP01-016" to 2))
        assertFalse(warns(ana, "OP01-016" to 4))
        assertTrue(warns(ana, "OP01-016" to 5))
        // In no Deck.
        assertFalse(warns(ana, "OP01-025" to 1))
        // It is only a warning.
        ana.startTrade(ana.friendList.value.single(), isProposed = true)
        ask(ana, "OP01-016" to 5)
        assertEquals(ProposeResult.Done, ana.proposeTrade())
    }

    @Test
    fun theDeckThatUsesTheMostCountsWithEveryPrintingAlsoTheKeptOnes() = decksTest { ana, dani ->
        own(dani, "OP01-016" to 3, "OP01-016_p1" to 2)
        dani.keep(setOf(PrintingId("en", "OP01-016_p1")), isKept = true)
        // Neither is finished, and the second one is not Legal.
        put(dani, create(dani, "Zoro"), "OP01-016" to 2)
        put(dani, create(dani, "Kin'emon"), "OP01-016" to 3, "OP01-001" to 1, "OP01-040" to 5)
        syncAll(dani, ana)

        assertFalse(warns(ana, "OP01-016" to 2))
        assertTrue(warns(ana, "OP01-016" to 3))
    }

    @Test
    fun thePrintingsOfACardAreAskedForTogether() = decksTest { ana, dani ->
        own(dani, "OP01-016" to 2, "OP01-016_p1" to 2)
        put(dani, create(dani, "Zoro"), "OP01-016" to 2)
        syncAll(dani, ana)

        assertTrue(warns(ana, "OP01-016" to 2, "OP01-016_p1" to 1))
    }

    @Test
    fun recordingWhatAlreadyHappenedNeverWarns() = decksTest { ana, dani ->
        own(dani, "OP01-016" to 1)
        put(dani, create(dani, "Zoro"), "OP01-016" to 1)
        syncAll(dani, ana)

        assertFalse(warns(ana, "OP01-016" to 1, isProposed = false))
    }

    @Test
    fun aDeckWarnsBesideTheFriendAndCountsOnThemAnyway() = decksTest { ana, dani ->
        own(dani, "OP01-016" to 4, "OP01-025" to 4)
        put(dani, create(dani, "Zoro"), "OP01-016" to 2, "OP01-025" to 3)
        syncAll(dani, ana)
        put(ana, create(ana, "Nami"), "OP01-016" to 2, "OP01-025" to 2)

        val deck = decks(ana).single()
        val asked = deck.toAsk.single()
        assertEquals("Dani", asked.friend.name)
        assertEquals(
            listOf(Triple("OP01-016", 2, false), Triple("OP01-025", 2, true)),
            asked.cards.map { Triple(it.row.card.number, it.copies.quantity, it.copies.leavesDeckShort) },
        )
        assertEquals(0, deck.copiesToBuy)
    }

    @Test
    fun itWorksOfflineAndFollowsTheDecksOfTheFriend() = decksTest { ana, dani ->
        own(dani, "OP01-016" to 4)
        val deck = create(dani, "Zoro")
        put(dani, deck, "OP01-016" to 1)
        syncAll(dani, ana)

        server.isReachable = false
        assertFalse(warns(ana, "OP01-016" to 3))
        assertTrue(warns(ana, "OP01-016" to 4))

        server.isReachable = true
        put(dani, deck, "OP01-016" to 1)
        // The second time nothing is new, and what the phone knows stays.
        repeat(2) { syncAll(dani, ana) }
        assertTrue(warns(ana, "OP01-016" to 3))

        dani.deleteDeck(deck)
        runCurrent()
        syncAll(dani, ana)
        assertFalse(warns(ana, "OP01-016" to 4))
    }

    /** Whether the row of the first of these Printings warns when Ana asks Dani for them all. */
    private suspend fun TestScope.warns(ana: Mazzo, vararg asked: Pair<String, Int>, isProposed: Boolean = true): Boolean {
        ana.startTrade(ana.friendList.value.single(), isProposed = isProposed)
        ask(ana, *asked)
        val draft = ana.tradeDraft.value!!
        return draft.leavesDeckShort(draft.received.single { it.printing.id == asked.first().first })
    }

    private suspend fun TestScope.ask(ana: Mazzo, vararg asked: Pair<String, Int>) {
        for ((id, copies) in asked) {
            val printing = ana.search(id.substringBefore('_')).single { it.printing.id == id }.printing
            ana.changeTrade(isGiven = false, printing, copies)
        }
        runCurrent()
    }

    private suspend fun TestScope.syncAll(vararg phones: Mazzo) {
        runCurrent()
        phones.forEach { it.sync() }
        runCurrent()
    }

    private fun decksTest(test: suspend TestScope.(ana: Mazzo, dani: Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, dani) = databases.zip(listOf("Ana", "Dani")) { database, name -> signedIn(database, name, server.device()) }
        dani.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(dani.friends.value!!.code)
        runCurrent()
        test(ana, dani)
        databases.forEach { it.close() }
    }
}
