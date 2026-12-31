package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What members of Communities can cover of a Deck, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class MembersInDeckTest {
    private val server = SimulatedServer()

    @Test
    fun aMemberCoversWhatTheyOfferOnlyOnceChosen() = deckTest("Marta", "Iker") { eva, (marta, iker) ->
        offer(marta, "OP01-016" to 2)
        offer(iker, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 3)

        assertEquals(listOf("OP01-016: 0 · Buy 3"), sources(eva))
        assertEquals("3x Nami (OP01-016)", decks(eva).single().shoppingText)
        assertEquals("3x Nami OP01-016", decks(eva).single().cardmarketText)
        assertEquals(1, decks(eva).single().offeredToBuy)

        choose(eva, "Marta", "OP01-016")

        assertEquals(listOf("OP01-016: 0 · Marta 2 · Buy 1"), sources(eva))
        assertEquals("1x Nami (OP01-016)", decks(eva).single().shoppingText)
        assertEquals("2x Nami (OP01-016)", decks(eva).single().toAsk.single().text)
        assertEquals(listOf(OpenAsked(deck, "marta"), OpenBuy(deck)), decks(eva).single().parts)
        assertEquals(sources(eva), eva.searchForDeck(deck, Browsing("nami")).first().map { it.asText() })
        // Only Iker offers it now.
        assertEquals(listOf("Iker 1 +0"), offers(eva, "OP01-016"))

        choose(eva, "Iker", "OP01-016")
        assertEquals(listOf("OP01-016: 0 · Marta 2 · Iker 1 · Buy 0"), sources(eva))
    }

    @Test
    fun whoeverCoversTheMostGoesFirstThenWhoeverOffersMoreOfTheCardThenByName() = deckTest("Ane", "Bea", "Cleo", "Dan") { eva, (ane, bea, cleo, dan) ->
        offer(ane, "OP01-016" to 1)
        offer(bea, "OP01-016" to 1, "OP02-024" to 1)
        offer(cleo, "OP01-016" to 2)
        // Eva lacks only one of OP01-025, so the rest say nothing.
        offer(dan, "OP01-016" to 1, "OP01-025" to 5, "OP02-024" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 2, "OP01-025" to 1, "OP02-024" to 1)
        eva.sync()

        assertEquals(listOf("Dan 1 +2", "Cleo 2 +0", "Bea 1 +1", "Ane 1 +0"), offers(eva, "OP01-016"))
    }

    @Test
    fun theirOtherCardsAreAddedTogetherAndBuyInsteadUndoesAChoice() = deckTest("Marta", "Iker") { eva, (marta, iker) ->
        offer(marta, "OP01-016" to 1, "OP01-025" to 1, "OP02-024" to 1)
        offer(iker, "OP02-024" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1, "OP01-025" to 1, "OP02-024" to 1)
        choose(eva, "Marta", "OP01-016")

        val others = decks(eva).single().othersOf("marta")
        assertEquals(listOf("OP01-025", "OP02-024"), others.map { it.number })
        eva.chooseMember(deck, member(eva, "Marta"), others)
        assertEquals(listOf("OP01-016: 0 · Marta 1 · Buy 0", "OP01-025: 0 · Marta 1 · Buy 0", "OP02-024: 0 · Marta 1 · Buy 0"), sources(eva))
        assertEquals(emptyList(), decks(eva).single().othersOf("marta"))

        eva.buyInstead(deck, card(eva, "OP02-024"), member(eva, "Marta"))
        assertEquals("OP02-024: 0 · Buy 1", sources(eva).last())
        assertEquals(listOf("Iker 1 +0", "Marta 1 +0"), offers(eva, "OP02-024"))
        choose(eva, "Marta", "OP02-024")
        assertEquals("OP02-024: 0 · Marta 1 · Buy 0", sources(eva).last())
    }

    @Test
    fun friendsGoBeforeTheChosenMembers() = deckTest("Marta", "Ana") { eva, (marta, ana) ->
        offer(marta, "OP01-016" to 3)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 3)
        choose(eva, "Marta", "OP01-016")

        befriend(eva, ana)
        own(ana, "OP01-016" to 1)
        ana.sync()
        assertEquals(listOf("OP01-016: 0 · Ana 1 · Marta 2 · Buy 0"), sources(eva))
        // First the Friends, whatever their names.
        assertEquals(listOf("Ana", "Marta"), decks(eva).single().toAsk.map { it.giver.name })
        own(ana, "OP01-016" to 2)
        ana.sync()
        assertEquals(listOf("OP01-016: 0 · Ana 3 · Buy 0"), sources(eva))
    }

    @Test
    fun cardsOnTheWayGoBeforeTheChosenMembers() = deckTest("Marta") { eva, (marta) ->
        offer(marta, "OP01-016" to 3)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 3)
        choose(eva, "Marta", "OP01-016")

        sendOnTheWay(eva, "OP01-016" to 2)

        assertEquals(listOf("OP01-016: 0 · Marta 1 · Buy 0"), sources(eva))
    }

    @Test
    fun aCardThatAFriendCoversCanBeAskedOfAMember() = deckTest("Marta", "Ana", "Bea") { eva, (marta, ana, bea) ->
        offer(marta, "OP01-016" to 1)
        for (friend in listOf(ana, bea)) {
            befriend(eva, friend)
            own(friend, "OP01-016" to 1)
            friend.sync()
        }
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1)
        assertEquals(listOf("OP01-016: 0 · Ana 1 · Buy 0"), sources(eva))
        val row = decks(eva).single().toAsk.single().cards.single()
        assertEquals(listOf("Bea"), row.others.map { it.name })
        assertEquals(listOf("Marta 1 +0"), offers(eva, "OP01-016"))
        assertEquals(0, decks(eva).single().offeredToBuy)

        eva.switchGiver(deck, row, member(eva, "Marta"))
        // Bea does not take Ana's place.
        assertEquals(listOf("OP01-016: 0 · Marta 1 · Buy 0"), sources(eva))

        val again = decks(eva).single().toAsk.single().cards.single()
        assertEquals(listOf("Ana", "Bea"), again.others.map { it.name })
        eva.switchGiver(deck, again, eva.friendList.value.single { it.name == "Bea" })
        assertEquals(listOf("OP01-016: 0 · Bea 1 · Buy 0"), sources(eva))
    }

    @Test
    fun aMemberAppearsOnceWithEveryCommunityAndAFriendIsNeverOne() = deckTest("Marta") { eva, (marta) ->
        offer(marta, "OP01-016" to 1)
        share(eva, marta, "Club")
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1)
        eva.sync()
        assertEquals(listOf("Marta 1 +0"), offers(eva, "OP01-016"))
        assertEquals(listOf("Club", "Shop"), member(eva, "Marta").communities)
        choose(eva, "Marta", "OP01-016")

        befriend(eva, marta)
        assertEquals(listOf("OP01-016: 0 · Marta 1 · Buy 0"), sources(eva))
        assertEquals("marta", (decks(eva).single().toAsk.single().giver as Friend).player)
        assertEquals(emptyList(), offers(eva, "OP01-016"))
    }

    @Test
    fun whatTheyStopOfferingGoesBackToBuy() = deckTest("Marta") { eva, (marta) ->
        offer(marta, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1)
        choose(eva, "Marta", "OP01-016")

        keep(marta, true)
        assertEquals(listOf("OP01-016: 0 · Buy 1"), sources(eva))
        assertEquals(emptyList(), offers(eva, "OP01-016"))
        // The Deck remembers the choice.
        keep(marta, false)
        assertEquals(listOf("OP01-016: 0 · Marta 1 · Buy 0"), sources(eva))

        val shop = marta.communities.value!!.communities.single()
        assertEquals(CommunityResult.Done, marta.leaveCommunity(shop))
        assertEquals(listOf("OP01-016: 0 · Buy 1"), sources(eva))
    }

    @Test
    fun whatIsInAPendingTradeStaysThoughTheyStopOfferingIt() = deckTest("Marta") { eva, (marta) ->
        offer(marta, "OP01-016" to 2)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1)
        choose(eva, "Marta", "OP01-016")
        proposeAll(eva)
        put(eva, deck, "OP01-016" to 1)
        assertEquals(listOf("OP01-016: 0 · Marta 2 · Buy 0"), sources(eva))

        keep(marta, true)
        assertEquals(listOf("OP01-016: 0 · Marta 1 · Buy 1"), sources(eva))
        val asked = decks(eva).single().toAsk.single()
        assertEquals(AskingState.Proposed, asked.cards.single().copies.askingState)
        assertEquals(null, asked.tradeToPropose)

        marta.sync()
        marta.declineTrade(marta.trades.value!!.single())
        assertEquals(listOf("OP01-016: 0 · Buy 2"), sources(eva))
    }

    @Test
    fun proposingToAllReachesTheChosenMembersAndNoOther() = deckTest("Marta", "Iker", "Ana") { eva, (marta, iker, ana) ->
        offer(marta, "OP01-025" to 1)
        offer(iker, "OP01-025" to 1, "OP02-024" to 1)
        befriend(eva, ana)
        own(ana, "OP01-016" to 1)
        ana.sync()
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1, "OP01-025" to 1, "OP02-024" to 1)
        choose(eva, "Marta", "OP01-025")
        eva.sync()

        assertEquals(listOf("Ana", "Marta"), decks(eva).single().tradesToPropose.map { it.giver.name })
        proposeAll(eva)

        assertEquals(setOf("Ana gives OP01-016", "Marta gives OP01-025"), eva.trades.value!!.map { "${it.friendName} gives ${it.received.single().card.number}" }.toSet())
    }

    @Test
    fun aMemberIsNeverSaidToUseACardInADeck() = deckTest("Marta") { eva, (marta) ->
        offer(marta, "OP01-016" to 1)
        put(marta, create(marta, "Hers"), "OP01-016" to 4)
        marta.sync()
        put(eva, create(eva, "Zoro"), "OP01-016" to 1)
        choose(eva, "Marta", "OP01-016")

        assertEquals(false, decks(eva).single().toAsk.single().cards.single().copies.leavesDeckShort)
    }

    @Test
    fun blockedAndSuspendedPlayersOfferNothing() = deckTest("Marta", "Iker") { eva, (marta, iker) ->
        for (mazzo in listOf(marta, iker)) offer(mazzo, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 2)
        listOf("Marta", "Iker").forEach { choose(eva, it, "OP01-016") }
        assertEquals(listOf("OP01-016: 0 · Marta 1 · Iker 1 · Buy 0"), sources(eva))

        eva.block(OtherPlayer("marta", "Marta"))
        assertEquals(listOf("OP01-016: 0 · Iker 1 · Buy 1"), sources(eva))
        server.suspend("iker", "Insults")
        assertEquals(listOf("OP01-016: 0 · Buy 2"), sources(eva))
        assertEquals(emptyList(), offers(eva, "OP01-016"))
    }

    @Test
    fun theChoiceSyncsAndAnOlderVersionKeepsItWhenItEditsTheDeck() = deckTest("Marta") { eva, (marta) ->
        offer(marta, "OP01-016" to 1)
        val deck = create(eva, "Zoro")
        put(eva, deck, "OP01-016" to 1)
        choose(eva, "Marta", "OP01-016")
        eva.sync()

        val databases = List(2) { testDatabase() }
        val tablet = signedIn(databases.first(), "Eva", server.device())
        assertEquals(listOf("OP01-016: 0 · Marta 1 · Buy 0"), sources(tablet))

        // It reads and writes a choice as one of a Friend who is not one any more.
        val old = mazzo(databases.last(), server = server.device(isOld = true))
        old.signIn { GoogleToken("eva", "") }
        runCurrent()
        old.renameDeck(deck, "Red")
        put(old, deck, "OP01-025" to 1)
        old.sync()

        for (phone in listOf(eva, tablet)) {
            assertEquals(listOf("OP01-016: 0 · Marta 1 · Buy 0", "OP01-025: 0 · Buy 1"), sources(phone))
            assertEquals("Red", decks(phone).single().name)
        }
        databases.forEach { it.close() }
    }

    /** Eva with a phone, in a Community called Shop with a player with each of the [names]. */
    private fun deckTest(vararg names: String, test: suspend TestScope.(Mazzo, List<Mazzo>) -> Unit) = runTest {
        val databases = List(names.size + 1) { testDatabase() }
        val eva = signedIn(databases.first(), "Eva", server.device())
        val others = databases.drop(1).zip(names) { database, name -> signedIn(database, name, server.device()) }
        eva.createCommunity("Shop")
        others.forEach { join(eva, it, "Shop") }
        test(eva, others)
        databases.forEach { it.close() }
    }

    private suspend fun TestScope.share(eva: Mazzo, other: Mazzo, name: String) {
        eva.createCommunity(name)
        join(eva, other, name)
    }

    private suspend fun TestScope.join(eva: Mazzo, other: Mazzo, name: String) {
        runCurrent()
        fun community() = eva.communities.value!!.communities.single { it.name == name }
        other.askToJoin(community().code)
        eva.sync()
        runCurrent()
        eva.answerJoinRequest(community(), community().requests.single(), isAccepting = true)
        other.sync()
        runCurrent()
    }

    private suspend fun TestScope.befriend(eva: Mazzo, other: Mazzo) {
        other.requestFriend(eva.friends.value!!.code)
        eva.requestFriend(other.friends.value!!.code)
        runCurrent()
    }

    /** What a member has beyond a Playset. */
    private suspend fun TestScope.offer(member: Mazzo, vararg spares: Pair<String, Int>) {
        own(member, *spares.map { (id, copies) -> id to copies + 4 }.toTypedArray())
        member.sync()
        runCurrent()
    }

    private suspend fun TestScope.keep(member: Mazzo, isKept: Boolean) {
        member.keep(setOf(PrintingId("en", "OP01-016")), isKept)
        runCurrent()
        member.sync()
        runCurrent()
    }

    /** Chooses the member called [name] for the Card with that [number] in the only Deck, from the list of those who offer it. */
    private suspend fun TestScope.choose(eva: Mazzo, name: String, number: String) {
        eva.sync()
        eva.chooseMember(decks(eva).single().id, member(eva, name), listOf(card(eva, number)))
        runCurrent()
    }

    private fun TestScope.row(eva: Mazzo, number: String) = decks(eva).single().main.single { it.card.number == number }

    private fun TestScope.card(eva: Mazzo, number: String) = row(eva, number).card

    /** Someone who offers some Card of the only Deck or is asked for one. */
    private fun TestScope.member(eva: Mazzo, name: String) =
        decks(eva).single().main.flatMap { row -> row.offers.map { it.member } + row.asked.map { it.giver }.filterIsInstance<Member>() }
            .first { it.name == name }

    /** Who offers a Card of the only Deck in the order of the list, as `Marta 2 +5` if they offer 5 more Cards of what is left to buy. */
    private fun TestScope.offers(eva: Mazzo, number: String) =
        decks(eva).single().offersOf(row(eva, number)).map { "${it.member.name} ${it.copies} +${it.otherCards}" }

    /** Sends every proposal of the only Deck as it is. */
    private suspend fun TestScope.proposeAll(eva: Mazzo) {
        val tradesToPropose = decks(eva).single().tradesToPropose
        eva.proposeTrades(tradesToPropose)
        runCurrent()
        repeat(tradesToPropose.size) {
            assertEquals(ProposeResult.Done, eva.proposeTrade())
            runCurrent()
        }
    }

    /** Every Card of the only Deck after a sync, as `OP01-016: 1 · Marta 1 · Buy 1`. */
    private suspend fun TestScope.sources(eva: Mazzo): List<String> {
        eva.sync()
        return decks(eva).single().main.map { it.asText() }
    }

    private fun DeckCard.asText() =
        (listOf("${card.number}: $owned") + asked.map { "${it.giver.name} ${it.quantity}" } + "Buy $toBuy").joinToString(" · ")
}
