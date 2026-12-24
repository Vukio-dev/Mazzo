package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What opens Mazzo other than its icon, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class OpeningTest {
    @Test
    fun addCardsDoesTheSameAsThePlusAndGoingBackReturnsToTheTrade() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(Opening.AddCards)
        // Another one while adding changes nothing.
        ana.handle(Opening.AddCards)
        assertTrue(ana.navigation.value.isAdding)

        ana.goBack()
        assertFalse(ana.navigation.value.isAdding)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    @Test
    fun newDeckAsksForItsNameInDecksAndCreatesNothingBefore() = mazzoTest { mazzo ->
        create(mazzo, "Zoro")
        mazzo.startAdding()

        mazzo.handle(Opening.NewDeck)

        assertEquals(Tab.Decks, mazzo.navigation.value.screen)
        assertFalse(mazzo.navigation.value.isAdding)
        assertTrue(mazzo.navigation.value.isNamingDeck)

        mazzo.stopNamingDeck()
        assertFalse(mazzo.navigation.value.isNamingDeck)
        assertEquals(Tab.Decks, mazzo.navigation.value.screen)
        assertEquals(listOf("Zoro"), decks(mazzo).map { it.name })
    }

    @Test
    fun newDeckKeepsATradeInAnotherTab() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(Opening.NewDeck)
        assertEquals(Tab.Decks, ana.navigation.value.screen)

        ana.selectTab(Tab.Friends)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    @Test
    fun newDeckKeepsATradeThatStartedInADeck() = tradeTest { ana, luis ->
        create(ana, "Zoro")
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(Opening.NewDeck)
        assertTrue(ana.navigation.value.isNamingDeck)
        ana.createDeck("Nami")
        ana.goBack()

        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    @Test
    fun aShortcutClosesWhatWouldCoverIt() = mazzoTest { mazzo ->
        for (opening in listOf(Opening.AddCards, Opening.NewDeck)) {
            mazzo.enlarge(mazzo.search("OP01-016").first().printing)
            mazzo.importDeck("4xOP01-016")
            runCurrent()
            mazzo.handle(opening)
            runCurrent()
            assertNull(mazzo.large.value)
            assertNull(mazzo.importing.value)
        }
    }

    @Test
    fun aSharedDeckOpensOverATradeAndKeepsIt() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(Opening.SharedDeck("Look at my deck:\n4xOP01-016"))
        runCurrent()
        assertEquals("4/50", assertIs<DeckImport.Ready>(ana.importing.value).counter)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))

        ana.createImported("Nami")
        assertEquals(OpenDeck(decks(ana).single().id), ana.navigation.value.screen)
        ana.selectTab(Tab.Friends)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    /** An image without a text arrives as an empty one. */
    @Test
    fun aShareWithoutADeckSaysSo() = mazzoTest { mazzo ->
        for (text in listOf("", "See you at 18:00 at the shop?")) {
            mazzo.handle(Opening.SharedDeck(text))
            runCurrent()
            assertEquals(DeckImport.NoDeck, mazzo.importing.value)
        }
        assertEquals(emptyList(), decks(mazzo))
    }

    @Test
    fun aSharedDeckTakesThePlaceOfWhatWouldCoverIt() = mazzoTest { mazzo ->
        mazzo.nameNewDeck()
        mazzo.enlarge(mazzo.search("OP01-016").first().printing)
        mazzo.importDeck("4xOP01-016")
        runCurrent()

        mazzo.handle(Opening.SharedDeck("2xOP01-016"))
        runCurrent()

        assertFalse(mazzo.navigation.value.isNamingDeck)
        assertNull(mazzo.large.value)
        assertEquals("2/50", assertIs<DeckImport.Ready>(mazzo.importing.value).counter)
    }

    private fun TestScope.fillIn(mazzo: Mazzo) {
        runCurrent()
        mazzo.changeTrade(isGiven = true, mazzo.collection.value!!.single().copiesByPrinting.single().printing, 1)
        runCurrent()
    }

    private fun given(mazzo: Mazzo) = mazzo.tradeDraft.value?.given?.single()?.quantity

    /** Ana, who has a Copy and is a Friend of Luis. */
    private fun tradeTest(test: suspend TestScope.(ana: Mazzo, luis: Friend) -> Unit) = runTest {
        val server = SimulatedServer()
        val databases = List(2) { testDatabase() }
        val ana = signedIn(databases[0], "Ana", server.device())
        val luis = signedIn(databases[1], "Luis", server.device())
        ana.requestFriend(luis.friends.value!!.code)
        luis.requestFriend(ana.friends.value!!.code)
        ana.sync()
        own(ana, "OP01-016" to 1)
        test(ana, ana.friendList.value.single())
        databases.forEach { it.close() }
    }
}
