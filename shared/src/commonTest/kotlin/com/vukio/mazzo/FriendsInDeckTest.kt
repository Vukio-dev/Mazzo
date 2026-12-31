package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What Friends can cover of a Deck, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendsInDeckTest {
    private var today = Clock.System.now()
    private val clock = object : Clock {
        override fun now() = today
    }
    private val server = SimulatedServer().also { it.clock = clock }

    @Test
    fun ownedCopiesCountFirstThenFriendsThenBuy() = deckTest("Ana", "Luis") { eva, (ana, luis) ->
        own(eva, "OP01-016" to 1)
        give(ana, "OP01-016_p1" to 1)
        give(luis, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 4)

        assertEquals(listOf("OP01-016: 1 · Ana 1 · Luis 1 · Buy 1"), sources(eva))
        assertEquals(sources(eva), eva.searchForDeck(deck, Browsing("nami")).first().map { it.asText() })
        assertEquals("1x Nami (OP01-016)", decks(eva).single().shoppingText)
        // The Deck still lacks them all.
        assertEquals(3, decks(eva).single().missing)
    }

    @Test
    fun theFewestFriendsAreAskedAcrossTheWholeDeck() = deckTest("Ana", "Bea", "Cleo") { eva, (ana, bea, cleo) ->
        // Ana has the most Cards, but with her all three would be needed.
        give(ana, "OP01-016" to 1, "OP01-025" to 1, "OP02-024" to 1, "OP02-068" to 1)
        give(bea, "OP01-016" to 1, "OP01-025" to 1, "OP01-040" to 1)
        give(cleo, "OP02-024" to 1, "OP02-068" to 1, "OP02-108" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1, "OP01-025" to 1, "OP01-040" to 1, "OP02-024" to 1, "OP02-068" to 1, "OP02-108" to 1)

        assertEquals(
            listOf(
                "OP01-016: 0 · Bea 1 · Buy 0", "OP01-025: 0 · Bea 1 · Buy 0", "OP01-040: 0 · Bea 1 · Buy 0",
                "OP02-024: 0 · Cleo 1 · Buy 0", "OP02-068: 0 · Cleo 1 · Buy 0", "OP02-108: 0 · Cleo 1 · Buy 0",
            ),
            sources(eva),
        )
    }

    @Test
    fun askingFewerFriendsNeverMeansBuyingMore() = deckTest("Ana", "Bea", "Cleo") { eva, (ana, bea, cleo) ->
        give(ana, "OP01-016" to 1, "OP01-025" to 1)
        give(bea, "OP01-016" to 3)
        give(cleo, "OP01-025" to 4)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 4, "OP01-025" to 4)

        // Ana is needed for one Card, but not for the other.
        assertEquals(listOf("OP01-016: 0 · Bea 3 · Ana 1 · Buy 0", "OP01-025: 0 · Cleo 4 · Buy 0"), sources(eva))
    }

    @Test
    fun tappingAnotherFriendOfARowSwitchesToThem() = deckTest("Ana", "Bea", "Cleo") { eva, friends ->
        friends.forEach { give(it, "OP01-016" to 1) }
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 2)
        assertEquals(listOf("Ana: 1x Nami (OP01-016), or Cleo", "Bea: 1x Nami (OP01-016), or Cleo"), toAsk(eva))

        switch(eva, "Ana", to = "Cleo")
        // Bea stays, because the player did not touch her row.
        assertEquals(listOf("Bea: 1x Nami (OP01-016), or Ana", "Cleo: 1x Nami (OP01-016), or Ana"), toAsk(eva))

        switch(eva, "Bea", to = "Ana")
        assertEquals(listOf("Ana: 1x Nami (OP01-016), or Bea", "Cleo: 1x Nami (OP01-016), or Bea"), toAsk(eva))
    }

    @Test
    fun aFriendChosenForACardIsAskedForOthersTooIfThatMeansFewerFriends() = deckTest("Ana", "Bea") { eva, friends ->
        friends.forEach { give(it, "OP01-016" to 1, "OP01-025" to 1) }
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1, "OP01-025" to 1)
        assertEquals(listOf("Ana: 1x Nami (OP01-016), or Bea; 1x Roronoa Zoro (OP01-025), or Bea"), toAsk(eva))

        switch(eva, "Ana", to = "Bea")

        assertEquals(listOf("Bea: 1x Nami (OP01-016), or Ana; 1x Roronoa Zoro (OP01-025), or Ana"), toAsk(eva))
    }

    @Test
    fun aFriendWithFewerCopiesCoversThoseAndTheRestStays() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        give(ana, "OP01-016" to 3)
        give(bea, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 3)

        switch(eva, "Ana", to = "Bea")

        assertEquals(listOf("OP01-016: 0 · Bea 1 · Ana 2 · Buy 0"), sources(eva))
    }

    @Test
    fun buyInsteadStopsCountingOnThatFriendForThatCardUntilItIsUndone() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        give(ana, "OP01-016" to 1, "OP01-025" to 1)
        give(bea, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1, "OP01-025" to 1)
        val nami = decks(eva).single().main.first().card

        // Bea can still cover it, and Ana the other Card.
        eva.buyInstead(deck, nami, friend(eva, "Ana"))
        assertEquals(listOf("OP01-016: 0 · Bea 1 · Buy 0", "OP01-025: 0 · Ana 1 · Buy 0"), sources(eva))
        eva.buyInstead(deck, nami, friend(eva, "Bea"))
        assertEquals("OP01-016: 0 · Buy 1", sources(eva).first())
        // Whom the row offers to ask again.
        assertEquals(listOf("Ana", "Bea"), decks(eva).single().toBuy.single().otherFriends.map { it.name })

        eva.askAgain(deck, nami, friend(eva, "Bea"))
        assertEquals("OP01-016: 0 · Bea 1 · Buy 0", sources(eva).first())
        // Switching to someone counts on them again too.
        switch(eva, "Bea", to = "Ana")
        assertEquals("OP01-016: 0 · Ana 1 · Buy 0", sources(eva).first())
    }

    @Test
    fun undoingBuyInsteadKeepsTheFriendThatWasChosen() = deckTest("Ana", "Bea") { eva, friends ->
        friends.forEach { give(it, "OP01-016" to 1) }
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1)
        val nami = decks(eva).single().main.single().card
        switch(eva, "Ana", to = "Bea")

        eva.buyInstead(deck, nami, friend(eva, "Bea"))
        eva.askAgain(deck, nami, friend(eva, "Bea"))

        assertEquals(listOf("OP01-016: 0 · Bea 1 · Buy 0"), sources(eva))
    }

    @Test
    fun theChoicesSyncWithTheirDeckAndOnlyThatOne() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        listOf(ana, bea).forEach { give(it, "OP01-016" to 1, "OP01-025" to 1) }
        val deck = create(eva, "Zoro")
        val other = create(eva, "Another")
        listOf(deck, other).forEach { put(eva, it, "OP01-016" to 1, "OP01-025" to 1) }
        val (nami, zoro) = decks(eva).first().main.map { it.card }
        eva.sync()
        runCurrent()
        val row = decks(eva).single { it.id == deck }.toAsk.single().cards.first()
        eva.switchGiver(deck, row, friend(eva, "Bea"))
        listOf("Ana", "Bea").forEach { eva.buyInstead(deck, zoro, friend(eva, it)) }
        runCurrent()
        eva.sync()

        val database = testDatabase()
        val tablet = signedIn(database, "Eva", server.device())

        for (phone in listOf(eva, tablet)) {
            assertEquals(
                listOf(
                    "OP01-016: 0 · Ana 1 · Buy 0", "OP01-025: 0 · Ana 1 · Buy 0",
                    "OP01-016: 0 · Bea 1 · Buy 0", "OP01-025: 0 · Buy 1",
                ),
                decks(phone).flatMap { it.main }.map { it.asText() },
            )
        }
        // From the other phone back to this one.
        tablet.buyInstead(deck, nami, friend(tablet, "Bea"))
        runCurrent()
        tablet.sync()
        eva.sync()
        assertEquals("OP01-016: 0 · Ana 1 · Buy 0", decks(eva).last().main.first().asText())
        // Friends get no Deck, and so none of its choices.
        ana.sync()
        assertEquals(emptyList(), decks(ana))
        database.close()
    }

    @Test
    fun whatAFormerFriendCoveredMovesAndTheChoicesWorkAgainIfTheyReturn() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        listOf(ana, bea).forEach { give(it, "OP01-016" to 1) }
        give(bea, "OP01-025" to 1, "OP02-024" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1, "OP01-025" to 1, "OP02-024" to 1)
        // Ana by default would need two Friends, so what puts her here is the choice.
        assertEquals("OP01-016: 0 · Bea 1 · Buy 0", sources(eva).first())
        switch(eva, "Bea", to = "Ana")
        eva.buyInstead(deck, decks(eva).single().main.last().card, friend(eva, "Bea"))
        val chosen = listOf("OP01-016: 0 · Ana 1 · Buy 0", "OP01-025: 0 · Bea 1 · Buy 0", "OP02-024: 0 · Buy 1")
        assertEquals(chosen, sources(eva))

        listOf("Ana", "Bea").forEach { eva.endFriendship(friend(eva, it)) }
        assertEquals(listOf("OP01-016: 0 · Buy 1", "OP01-025: 0 · Buy 1", "OP02-024: 0 · Buy 1"), sources(eva))
        assertEquals(emptyList(), decks(eva).single().toBuy.flatMap { it.otherFriends })

        befriend(eva, bea)
        assertEquals(listOf("OP01-016: 0 · Bea 1 · Buy 0") + chosen.drop(1), sources(eva))
        befriend(eva, ana)
        assertEquals(chosen, sources(eva))
    }

    @Test
    fun aProposalToAFriendHasTheirCopiesFilledIn() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 1, "OP01-016_p1" to 3)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 3)
        eva.sync()

        eva.proposeTrades(decks(eva).single().tradesToPropose)
        runCurrent()

        val draft = eva.tradeDraft.value!!
        assertEquals("Ana", draft.other.name)
        assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x2"), draft.received.map { "${it.printing.id} x${it.quantity}" })
        assertEquals(emptyList(), draft.given)
        assertTrue(draft.isProposed)

        assertEquals(ProposeResult.Done, eva.proposeTrade())
        assertEquals(OpenDeck(deck), eva.navigation.value.screen)
    }

    @Test
    fun aSingleProposalHasEverythingThatAFriendIsAskedFor() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 1, "OP01-016_p1" to 3, "OP01-025" to 2)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 3, "OP01-025" to 1)
        eva.sync()

        eva.proposeTrades(decks(eva).single().tradesToPropose)
        runCurrent()

        val received = eva.tradeDraft.value!!.received.map { "${it.printing.id} x${it.quantity}" }
        assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x2", "OP01-025 x1"), received)
    }

    @Test
    fun aTradeTakesThePlaceOfTheOneHalfFilledInInAnotherTab() = deckTest("Ana", "Luis") { eva, (ana) ->
        give(ana, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1)
        eva.sync()
        val tradesToPropose = decks(eva).single().tradesToPropose

        // With another Friend and with the same one.
        for (name in listOf("Luis", "Ana")) {
            eva.selectTab(Tab.Friends)
            eva.startTrade(friend(eva, name))
            eva.handle(Opening.NewDeck)
            eva.stopNamingDeck()
            eva.open(OpenDeck(deck))

            eva.proposeTrades(tradesToPropose)
            assertEquals(OpenTrade(friend(eva, "Ana").player), eva.navigation.value.screen)

            eva.goBack()
            assertEquals(OpenDeck(deck), eva.navigation.value.screen)
            eva.selectTab(Tab.Friends)
            assertEquals(Tab.Friends, eva.navigation.value.screen)
            assertFalse(eva.navigation.value.canGoBack)
        }
    }

    @Test
    fun aFriendIsAskedUntilTheyAcceptTheTrade() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 2)
        eva.sync()

        proposeAll(eva)
        assertEquals(listOf("OP01-016: 0 · Ana 1 · Buy 1"), sources(eva))

        ana.sync()
        ana.acceptTrade(ana.trades.value!!.single())
        assertEquals(listOf("OP01-016: 1 · Buy 1"), sources(eva))
    }

    @Test
    fun cardsOnTheWayGoBeforeFriendsAndAnAgreedTradeNeverCountsThemTwice() = deckTest("Ana") { eva, (ana) ->
        own(eva, "OP01-016" to 1)
        give(ana, "OP01-016" to 3)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 4)
        eva.sync()
        proposeAll(eva)
        ana.sync()
        ana.act(ana.trades.value!!.single(), TradeAction.Agree)

        sendOnTheWay(eva, "OP01-016" to 2)

        // The Trade is for 3, and the Deck only counts on the one that is not coming.
        assertEquals(listOf("OP01-016: 1 · Ana 1 · Buy 0"), sources(eva))
        val nami = decks(eva).single().main.single()
        assertEquals(listOf(3, 2), listOf(nami.missing, nami.coming))
        assertEquals(AskingState.Agreed, nami.asked.single().askingState)
        sendOnTheWay(eva, "OP01-016" to 1)
        assertEquals(listOf("OP01-016: 1 · Buy 0"), sources(eva))
        assertEquals(emptyList(), decks(eva).single().tradesToPropose)
    }

    @Test
    fun aProposalLeavesOutWhatAPendingOneHas() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 3, "OP01-016_p1" to 1, "OP01-025" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 3)
        eva.sync()
        eva.startTrade(friend(eva, "Ana"), eva.search("OP01-016").first { it.printing.id == "OP01-016" }.printing, isProposed = true)
        assertEquals(ProposeResult.Done, eva.proposeTrade())
        put(eva, deck, "OP01-025" to 1)

        // One of the 3 is on its way. The same Printing cannot be asked for twice, so only the other one is left.
        assertEquals(listOf("Ana: OP01-016_p1 x1, OP01-025 x1"), tradesToPropose(eva))
        assertEquals("OP01-016: 0 · Ana 3 · Buy 0", sources(eva).first())

        proposeAll(eva)
        assertEquals(emptyList(), tradesToPropose(eva))
    }

    @Test
    fun whatAFriendProposedToGiveIsLeftOutToo() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 1)
        put(eva, create(eva, "Zoro"), "OP01-016" to 1)
        ana.startTrade(ana.friendList.value.single(), isProposed = true)
        ana.changeTrade(isGiven = true, ana.search("OP01-016").first { it.printing.id == "OP01-016" }.printing, 1)
        assertEquals(ProposeResult.Done, ana.proposeTrade())

        assertEquals(emptyList(), tradesToPropose(eva))
        assertEquals(listOf("Ana OP01-016 Proposed"), labels(eva))
    }

    @Test
    fun proposingToAllShowsEachProposalBeforeSendingIt() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        val deck = askBoth(eva, ana, bea)
        eva.proposeTrades(decks(eva).single().tradesToPropose)
        runCurrent()
        assertEquals("Ana: OP01-016 x1", draft(eva))
        assertEquals(OpenTrade(friend(eva, "Ana").player), eva.navigation.value.screen)

        // One that does not arrive stays.
        server.isReachable = false
        assertEquals(ProposeResult.Failed, eva.proposeTrade())
        runCurrent()
        assertEquals("Ana: OP01-016 x1", draft(eva))
        server.isReachable = true

        // Adjusting one keeps the next.
        eva.changeTrade(isGiven = false, eva.tradeDraft.value!!.received.single().printing, 1)
        assertEquals(ProposeResult.Done, eva.proposeTrade())
        runCurrent()
        assertEquals("Bea: OP01-025 x1", draft(eva))
        assertEquals(OpenTrade(friend(eva, "Bea").player), eva.navigation.value.screen)
        assertEquals(listOf("Ana"), eva.trades.value!!.map { it.friendName })

        assertEquals(ProposeResult.Done, eva.proposeTrade())
        runCurrent()
        assertEquals(OpenDeck(deck), eva.navigation.value.screen)
        assertEquals(setOf("Ana", "Bea"), eva.trades.value!!.map { it.friendName }.toSet())
        assertEquals(emptyList(), tradesToPropose(eva))
    }

    @Test
    fun closingAProposalLeavesOutTheRest() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        val deck = askBoth(eva, ana, bea)
        eva.proposeTrades(decks(eva).single().tradesToPropose)
        eva.goBack()
        assertEquals(OpenDeck(deck), eva.navigation.value.screen)

        // Also while the first one is on its way.
        eva.proposeTrades(decks(eva).single().tradesToPropose)
        server.whileAnsweringTrade = { eva.goBack() }
        assertEquals(ProposeResult.Done, eva.proposeTrade())
        runCurrent()
        assertEquals(OpenDeck(deck), eva.navigation.value.screen)
        assertEquals(listOf("Bea: OP01-025 x1"), tradesToPropose(eva))
    }

    @Test
    fun proposingToAllSkipsWhoIsNoLongerAFriend() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        val deck = askBoth(eva, ana, bea)
        eva.proposeTrades(decks(eva).single().tradesToPropose)
        eva.endFriendship(friend(eva, "Bea"))
        runCurrent()

        assertEquals(ProposeResult.Done, eva.proposeTrade())
        assertEquals(OpenDeck(deck), eva.navigation.value.screen)
    }

    @Test
    fun theCardsOfAProposalSayHowItStandsInEveryDeck() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        askBoth(eva, ana, bea)
        put(eva, create(eva, "Another"), "OP01-016" to 1)
        assertEquals(listOf("Ana OP01-016 null", "Ana OP01-016 null", "Bea OP01-025 null"), labels(eva))

        eva.proposeTrades(decks(eva).last().tradesToPropose.take(1))
        assertEquals(ProposeResult.Done, eva.proposeTrade())
        assertEquals(listOf("Ana OP01-016 Proposed", "Ana OP01-016 Proposed", "Bea OP01-025 null"), labels(eva))

        ana.sync()
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.Agree))
        assertEquals(listOf("Ana OP01-016 Agreed", "Ana OP01-016 Agreed", "Bea OP01-025 null"), labels(eva))

        val before = sources(eva, "Zoro")
        ana.sync()
        assertEquals(AnswerResult.Done, ana.declineTrade(ana.trades.value!!.single()))
        assertEquals(listOf("Ana OP01-016 Declined", "Ana OP01-016 Declined", "Bea OP01-025 null"), labels(eva))
        // The Deck changes nothing by itself, and the player can try again.
        assertEquals(before, sources(eva, "Zoro"))
        assertEquals("Ana: OP01-016 x1", tradesToPropose(eva, "Zoro").first())

        eva.proposeTrades(decks(eva).last().tradesToPropose.take(1))
        assertEquals(ProposeResult.Done, eva.proposeTrade())
        assertEquals("Ana OP01-016 Proposed", labels(eva).first())
    }

    @Test
    fun whatWasDeclinedSaysNothingOnceALaterTradeHadTheCard() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 2)
        put(eva, create(eva, "Zoro"), "OP01-016" to 2)
        eva.sync()
        proposeAll(eva)
        ana.sync()
        ana.declineTrade(ana.trades.value!!.single())
        eva.sync()

        today += 1.days
        eva.startTrade(friend(eva, "Ana"), eva.search("OP01-016").first { it.printing.id == "OP01-016" }.printing, isProposed = true)
        eva.proposeTrade()
        ana.sync()
        ana.acceptTrade(ana.trades.value!!.first())

        assertEquals(listOf("Ana OP01-016 null"), labels(eva))
    }

    @Test
    fun aRecordedTradeIsNoProposal() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 1)
        put(eva, create(eva, "Zoro"), "OP01-016" to 1)
        eva.sync()
        eva.startTrade(friend(eva, "Ana"), eva.search("OP01-016").first { it.printing.id == "OP01-016" }.printing)
        runCurrent()
        eva.recordTrade()
        runCurrent()

        assertEquals(listOf("Ana OP01-016 null"), labels(eva))
    }

    @Test
    fun keptPrintingsAreNeverProposed() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 1, "OP01-016_p1" to 1)
        ana.keep(setOf(PrintingId("en", "OP01-016")), isKept = true)
        runCurrent()
        ana.sync()
        put(eva, create(eva, "Zoro"), "OP01-016" to 2)

        assertEquals(listOf("Ana: OP01-016_p1 x1"), tradesToPropose(eva))
    }

    @Test
    fun aDeckHasAPartForEachFriendAndOneToBuy() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        val deck = askBoth(eva, ana, bea)
        put(eva, deck, "OP01-016" to 2)

        assertEquals(listOf(OpenAsked(deck, player(eva, "Ana")), OpenAsked(deck, player(eva, "Bea")), OpenBuy(deck)), decks(eva).single().parts)
        // Eva lacks 3 of Nami, and Ana has 2.
        assertEquals(listOf("Ana: 1 card, 2 Copies", "Bea: 1 card, 1 Copies"), summary(eva))

        own(eva, "OP01-016" to 3)
        // With only one, its cards show without a summary.
        assertEquals(listOf<Screen>(OpenAsked(deck, player(eva, "Bea"))), decks(eva).single().parts)
        own(eva, "OP01-025" to 1)
        assertEquals(emptyList(), decks(eva).single().parts)
    }

    @Test
    fun theLineOfAFriendSaysHowManyCardsAreAgreed() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 1, "OP01-025" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1)
        eva.sync()
        proposeAll(eva)
        put(eva, deck, "OP01-025" to 1)
        assertEquals(0, decks(eva).single().toAsk.single().agreed)

        ana.sync()
        ana.act(ana.trades.value!!.single(), TradeAction.Agree)
        eva.sync()

        assertEquals(1, decks(eva).single().toAsk.single().agreed)
    }

    @Test
    fun goingBackFromAPartReturnsToItsDeck() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        val deck = askBoth(eva, ana, bea)
        eva.open(decks(eva).single().parts.first())
        eva.goBack()
        assertEquals(OpenDeck(deck), eva.navigation.value.screen)
    }

    @Test
    fun aPartClosesOnceItHasNoCards() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        val deck = askBoth(eva, ana, bea)
        val nami = decks(eva).single().main.first().card
        eva.open(OpenAsked(deck, player(eva, "Ana")))
        eva.buyInstead(deck, nami, friend(eva, "Ana"))
        runCurrent()
        assertEquals(OpenDeck(deck), eva.navigation.value.screen)

        eva.open(OpenBuy(deck))
        eva.askAgain(deck, nami, friend(eva, "Ana"))
        runCurrent()
        assertEquals(OpenDeck(deck), eva.navigation.value.screen)
    }

    @Test
    fun aProposalFromAPartReturnsToIt() = deckTest("Ana", "Bea") { eva, (ana, bea) ->
        val deck = askBoth(eva, ana, bea)
        val page = OpenAsked(deck, player(eva, "Ana"))
        eva.open(page)
        eva.proposeTrades(listOfNotNull(decks(eva).single().toAsk.first().tradeToPropose))
        assertEquals(OpenTrade(player(eva, "Ana")), eva.navigation.value.screen)

        assertEquals(ProposeResult.Done, eva.proposeTrade())
        runCurrent()

        assertEquals(page, eva.navigation.value.screen)
    }

    private fun player(eva: Mazzo, name: String) = friend(eva, name).player

    private fun TestScope.summary(eva: Mazzo) =
        decks(eva).single().toAsk.map { "${it.giver.name}: ${it.cards.size} card, ${it.copies} Copies" }

    /** A Deck that counts on Ana for a Nami and on Bea for a Zoro. */
    private suspend fun TestScope.askBoth(eva: Mazzo, ana: Mazzo, bea: Mazzo): String {
        give(ana, "OP01-016" to 2)
        give(bea, "OP01-025" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1, "OP01-025" to 1)
        eva.sync()
        runCurrent()
        return deck
    }

    /** Sends every proposal of the only Deck as it is. */
    private suspend fun TestScope.proposeAll(eva: Mazzo) {
        val tradesToPropose = decks(eva).single().tradesToPropose
        eva.proposeTrades(tradesToPropose)
        repeat(tradesToPropose.size) { assertEquals(ProposeResult.Done, eva.proposeTrade()) }
        runCurrent()
    }

    private suspend fun TestScope.tradesToPropose(eva: Mazzo, deck: String = "Zoro"): List<String> {
        eva.sync()
        return decks(eva).single { it.name == deck }.tradesToPropose.map { (giver, copies) ->
            "${giver.name}: ${copies.joinToString { "${it.printing.id} x${it.quantity}" }}"
        }
    }

    /** How each Card that some Deck asks for stands, by person. */
    private suspend fun TestScope.labels(eva: Mazzo): List<String> {
        eva.sync()
        return decks(eva).flatMap { it.toAsk }
            .flatMap { asked -> asked.cards.map { "${asked.giver.name} ${it.row.card.number} ${it.copies.askingState}" } }.sorted()
    }

    private fun draft(eva: Mazzo) = with(eva.tradeDraft.value!!) { "${other.name}: ${received.joinToString { "${it.printing.id} x${it.quantity}" }}" }

    @Test
    fun withoutAConnectionTheFriendsCountAsLastDownloaded() = deckTest("Ana") { eva, (ana) ->
        give(ana, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 2)
        eva.sync()
        runCurrent()
        val updated = friend(eva, "Ana").updated

        server.isReachable = false

        assertEquals(listOf("OP01-016: 0 · Ana 1 · Buy 1"), sources(eva))
        assertEquals(updated, decks(eva).single().toAsk.single().giver.updated)
    }

    private fun friend(eva: Mazzo, name: String) = eva.friendList.value.single { it.name == name }

    /** Taps [to] on the first row of the Friend [from]. */
    private suspend fun TestScope.switch(eva: Mazzo, from: String, to: String) {
        // The one that the app does by itself may not have happened yet.
        eva.sync()
        val deck = decks(eva).single()
        eva.switchGiver(deck.id, deck.toAsk.single { it.giver.name == from }.cards.first(), friend(eva, to))
        runCurrent()
    }

    /** What to ask each Friend for, as its shared text and, for each row, the others who have the Card. */
    private suspend fun TestScope.toAsk(eva: Mazzo): List<String> {
        eva.sync()
        return decks(eva).single().toAsk.map { toAsk ->
            val rows = toAsk.text.lines().zip(toAsk.cards) { line, row -> "$line, or ${row.others.joinToString { it.name }}" }
            "${toAsk.giver.name}: ${rows.joinToString("; ")}"
        }
    }

    @Test
    fun friendsAskedForAsManyCopiesGoByName() = deckTest("Ana", "Luis") { eva, (ana, luis) ->
        give(ana, "OP01-016" to 1, "OP01-025" to 4)
        give(luis, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 2, "OP01-025" to 4)

        assertEquals("OP01-016: 0 · Ana 1 · Luis 1 · Buy 0", sources(eva).first())
    }

    /** Eva with a phone and a Friend with each of the [names]. */
    private fun deckTest(vararg names: String, test: suspend TestScope.(Mazzo, List<Mazzo>) -> Unit) = runTest {
        val databases = List(names.size + 1) { testDatabase() }
        val eva = signedIn(databases.first(), "Eva", server.device(), clock)
        val friends = databases.drop(1).zip(names) { database, name -> signedIn(database, name, server.device(), clock) }
        friends.forEach { befriend(eva, it) }
        test(eva, friends)
        databases.forEach { it.close() }
    }

    private suspend fun TestScope.befriend(eva: Mazzo, other: Mazzo) {
        other.requestFriend(eva.friends.value!!.code)
        eva.requestFriend(other.friends.value!!.code)
        runCurrent()
    }

    /** What a Friend adds to their Collection, which Eva gets with her next sync. */
    private suspend fun TestScope.give(friend: Mazzo, vararg quantities: Pair<String, Int>) {
        own(friend, *quantities)
        friend.sync()
    }

    /** Every Card of the only Deck, as `OP01-016: 1 · Ana 1 · Buy 1`. */
    private suspend fun TestScope.sources(eva: Mazzo, deck: String = "Zoro"): List<String> {
        eva.sync()
        return decks(eva).single { it.name == deck }.let { it.leaderRows + it.main }.map { it.asText() }
    }

    private fun DeckCard.asText() =
        (listOf("${card.number}: $owned") + asked.map { "${it.giver.name} ${it.quantity}" } + "Buy $toBuy").joinToString(" · ")
}
