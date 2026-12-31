package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Unreleased cards, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class UnreleasedTest {
    private var now = Instant.parse("2026-12-23T10:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }

    /** What the server answers. */
    private var published = catalogue("2026-12-23", listOf(leader, zoro, blue))

    @Test
    fun theDeckSearchFindsThemAfterTheReleasedOnes() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        suspend fun found(query: String, withIllegal: Boolean = false) = mazzo.searchForDeck(deck, Browsing(query), withIllegal).first()
            .map { row -> "${row.card.number} ${row.problems.map { it.reason }}" }

        assertEquals(
            listOf("OP01-001 []", "OP01-025 []", "P-001 []", "EB06-001 [Unreleased]", "EB06-002 [Unreleased]"), found("zoro"),
        )
        assertEquals(listOf("EB06-002 [Unreleased]"), found("eb06-002"))

        put(mazzo, deck, "OP01-001" to 1)

        // Not being released does not hide them, as anything else that is not Legal would.
        assertEquals(listOf("OP01-001 []", "OP01-025 []", "P-001 []", "EB06-002 [Unreleased]"), found("zoro"))
        assertEquals(emptyList(), found("shiki"))
        assertEquals(listOf("EB06-003 [Colour, Unreleased]"), found("shiki", withIllegal = true))
    }

    @Test
    fun aFilterWithoutTextShowsCardsInTheDeckSearchTheReleasedOnesFirst() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        suspend fun found(search: Browsing) = mazzo.searchForDeck(deck, search).first().map { it.card.number }
        val blueCards = Browsing(colours = setOf("Blue"))

        assertEquals(listOf("OP01-075", "OP02-068", "OP03-053", "EB06-003"), found(blueCards))
        assertEquals(listOf("EB06-003"), found(blueCards.copy(sets = setOf("EB06"))))
        assertEquals(listOf("OP02-068"), found(blueCards.copy(types = setOf("Event"))))
        assertEquals(listOf("OP01-025"), found(Browsing(text = "zoro", traits = setOf("Supernovas"), types = setOf("Character"), sets = setOf("OP01"))))

        put(mazzo, deck, "OP01-001" to 1)

        // What is not Legal stays hidden.
        assertEquals(emptyList(), found(blueCards))
    }

    @Test
    fun theFiltersOfTheDeckSearchAreThoseOfTheWholeCatalogue() {
        published = catalogue("2026-12-23", listOf(leader, zoro.replaceFirst("{", """{"types": ["Navy"], """), blue))
        unreleasedTest { mazzo ->
            val options = mazzo.catalogueFilters.first()

            // Nothing is owned, and only Unreleased cards have these.
            assertContains(options.sets(), "EB06")
            assertContains(options.map { it.value }, "Navy")
        }
    }

    @Test
    fun aDeckWithOneIsNotLegalInEitherFormat() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-001" to 1)
        putUnreleased(mazzo, deck, "EB06-002", 4)

        for (format in Format.entries) {
            mazzo.changeFormat(deck, format)
            // In place of the one about blocks, which Standard would give to a Card without Printings.
            assertEquals(listOf("EB06-002 Unreleased"), decks(mazzo).single().problems.map { "${it.card?.number} ${it.reason}" }, "$format")
        }
    }

    @Test
    fun theyAreMissingButNotToBuyAndGoToTheSimulators() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-016" to 4)
        putUnreleased(mazzo, deck, "EB06-001", 1)
        putUnreleased(mazzo, deck, "EB06-002", 3)

        val shown = decks(mazzo).single()

        assertEquals(8, shown.missing)
        assertEquals(listOf("EB06-001 x1", "EB06-002 x3"), shown.unreleased.map { "${it.card.number} x${it.unreleased}" })
        assertEquals(4, shown.copiesUnreleased)
        assertEquals(listOf("OP01-016"), shown.toBuy.map { it.card.number })
        assertEquals("4x Nami (OP01-016)", shown.shoppingText)
        assertEquals("4x Nami OP01-016", shown.cardmarketText)
        assertEquals(BuyTotal(400, 0), shown.buyTotal(mapOf("OP01-016" to 100, "EB06-002" to 900)))
        assertEquals("1xEB06-001\n3xEB06-002\n4xOP01-016", shown.list)
        assertEquals(
            mapOf("EB06-001" to 1, "EB06-002" to 3, "OP01-016" to 4), readDeckCode(shown.link!!.substringAfter("?d=")),
        )
    }

    @Test
    fun theyHaveTheirOwnPartOfWhatADeckLacks() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-016" to 4)
        putUnreleased(mazzo, deck, "EB06-002", 1)
        assertEquals(listOf(OpenBuy(deck), OpenUnreleased(deck)), decks(mazzo).single().parts)

        mazzo.open(OpenUnreleased(deck))
        mazzo.takeFromDeck(deck, decks(mazzo).single().unreleased.single().card)

        assertEquals(listOf<Screen>(OpenBuy(deck)), decks(mazzo).single().parts)
        assertEquals(OpenDeck(deck), mazzo.navigation.value.screen)
    }

    @Test
    fun aPastedDeckCanHaveThem() = unreleasedTest { mazzo ->
        mazzo.importDeck("1xEB06-001\n4xEB06-002")
        runCurrent()

        val read = mazzo.importing.value as DeckImport.Ready
        assertEquals("EB06-001, 4/50, {}", "${read.leader?.number}, ${read.counter}, ${read.unknown}")
    }

    @Test
    fun oneOpensLargeWithItsData() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        suspend fun open(number: String): String {
            mazzo.enlarge(mazzo.searchForDeck(deck, Browsing(number)).first().single().picture!!.printing)
            runCurrent()
            val large = mazzo.large.value!!
            assertNull(large.previous ?: large.next)
            return large.card.run { "$name, $type, $colours, $cost, $life, $power, $counter, $effect, $trigger" }
        }

        assertEquals("Zoro of the East, Leader, [Red], null, 5, 5000, null, Draw 1 card., null", open("EB06-001"))
        assertEquals("Zoro the Hunter, Character, [Red], 3, null, 4000, 1000, null, Play this card.", open("EB06-002"))

        mazzo.closeLarge()
        runCurrent()

        assertNull(mazzo.large.value)
    }

    @Test
    fun theyAreAddedByNameAfterTheReleasedOnes() = unreleasedTest { mazzo ->
        val found = mazzo.search("zoro")
        assertEquals(listOf("OP01-001", "OP01-025", "P-001", "EB06-001", "EB06-002"), found.map { it.printing.id })

        mazzo.putInTray(found.last())
        mazzo.putInTray(found.last().card)
        runCurrent()
        mazzo.addTray()
        runCurrent()

        assertEquals("Zoro the Hunter 2/4", mazzo.collection.value!!.single().let { "${it.card.name} ${it.total}" })
        // Its Set and its Traits filter it like any other, also by the Playset.
        mazzo.browse(Browsing(sets = setOf("EB06"), playset = PlaysetFilter.Incomplete))
        runCurrent()
        assertEquals(listOf("EB06-002"), mazzo.collection.value!!.map { it.card.number })
    }

    @Test
    fun gotItAndOnTheWayTakeThemOutOfNotReleasedYetButTheDeckIsStillNotLegal() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        putUnreleased(mazzo, deck, "EB06-002", 4)
        val row = decks(mazzo).single().unreleased.single()

        mazzo.addBought(row.printings.single(), 3)
        mazzo.changeOnTheWay(row.printings.single(), 1)

        val shown = decks(mazzo).single()
        assertEquals("missing 1, coming 1", "missing ${shown.missing}, coming ${shown.copiesOnTheWay}")
        assertEquals(emptyList(), shown.unreleased)
        assertEquals(listOf(OpenDeckOnTheWay(deck)), shown.parts)
        assertEquals(listOf(Reason.Unreleased), shown.problems.map { it.reason })
    }

    @Test
    fun aDeckCountsOnThoseOnTheWayOfFriendsAndOfMembers() = playersTest { (eva, ana, marta) ->
        own(eva, "EB06-002" to 1)
        sendOnTheWay(eva, "EB06-002" to 1)
        own(ana, "EB06-002" to 1)
        own(marta, "EB06-002" to 5)
        befriend(eva, ana)
        join(eva, marta)
        for (phone in listOf(ana, marta, eva)) phone.sync()
        runCurrent()
        val deck = create(eva, "Zoro")
        putUnreleased(eva, deck, "EB06-002", 4)
        fun row() = decks(eva).single().main.single()
        eva.chooseMember(deck, row().offers.single().member, listOf(row().card))
        runCurrent()

        assertEquals(listOf("ana 1", "marta 1"), row().asked.map { "${it.giver.player} ${it.quantity}" })
        assertEquals("owned 1, coming 1, not released 0, to buy 0", row().run { "owned $owned, coming $coming, not released $unreleased, to buy $toBuy" })
        assertEquals(emptyList(), decks(eva).single().unreleased)
    }

    @Test
    fun theyAreTradedAndKeptLikeAnyOther() = playersTest { (eva, ana, _) ->
        own(eva, "EB06-002" to 2)
        befriend(eva, ana)
        for (phone in listOf(eva, ana)) phone.sync()
        runCurrent()
        val card = eva.collection.value!!.single().copiesByPrinting.single().printing

        eva.startTrade(eva.friendList.value.single())
        assertEquals(listOf("EB06-002"), eva.searchForTrade("eb06-002", isGiven = true).first().map { it.printing.id })
        eva.changeTrade(isGiven = true, card, 1)
        runCurrent()
        eva.recordTrade()
        runCurrent()
        eva.sync()
        ana.sync()
        runCurrent()
        assertEquals(AnswerResult.Done, ana.acceptTrade(ana.trades.value!!.single()))
        assertEquals(listOf("Zoro the Hunter 1/4"), ana.collection.value!!.map { "${it.card.name} ${it.total}" })
        eva.keep(setOf(card.identity), isKept = true)
        runCurrent()
        eva.sync()
        ana.sync()
        runCurrent()

        val ofEva = ana.friendCollection("eva").first().single()
        assertEquals("Zoro the Hunter, 1, Kept true", ofEva.copiesByPrinting.single().let { "${ofEva.card.name}, ${it.quantity}, Kept ${it.isKept}" })
    }

    @Test
    fun theSparesOfAMemberHaveThem() = playersTest { (eva, _, marta) ->
        own(marta, "EB06-002" to 5)
        join(eva, marta)
        for (phone in listOf(marta, eva)) phone.sync()
        runCurrent()

        assertEquals(1, eva.sparesOffered.first()["marta"])
    }

    @Test
    fun theyHaveNoValueEvenIfTheirNumberSellsAlready() = runTest {
        val database = testDatabase()
        val values = """{"day": "2026-12-23", "printings": {"OP01-016": 100}, "cards": {"EB06-002": 900}}"""
        val mazzo = mazzo(database, parseCatalogue(published), clock, downloadValues = { values })
        mazzo.opened()
        runCurrent()
        own(mazzo, "OP01-016" to 1, "EB06-002" to 2)

        val total = mazzo.collectionValue.value!!
        assertEquals("100, unknown 2, at least true", "${total.cents}, unknown ${total.unknown}, at least ${total.isAtLeast}")
        for (order in listOf(Order.MostValuable, Order.LeastValuable)) {
            mazzo.browse(Browsing(order = order))
            runCurrent()
            assertEquals(listOf("OP01-016", "EB06-002"), mazzo.collection.value!!.map { it.card.number }, "$order")
        }
        database.close()
    }

    @Test
    fun theCopiesAndThoseOnTheWayOfOneThatLeavesMazzoStayUnderItsNumber() = unreleasedTest { mazzo ->
        own(mazzo, "EB06-002" to 2)
        sendOnTheWay(mazzo, "EB06-002" to 1)

        published = catalogue("2026-12-24", emptyList())
        checkAgain(mazzo)

        assertEquals(listOf("EB06-002 x2"), mazzo.collection.value!!.map { "${it.card.name} x${it.copies}" })
        assertEquals(listOf("EB06-002 x1"), onTheWay(mazzo))
        assertEquals(listOf("EB06-002"), mazzo.goneNews.value.map { it.id })
    }

    @Test
    fun anOwnedOneBecomesTheOfficialCardWithoutAnyChangeToWhatIsStored() = runTest {
        val server = SimulatedServer()
        val database = testDatabase()
        val mazzo = signIn(mazzo(database, clock = clock, server = server.device()) { published }, "Ana")
        mazzo.opened()
        runCurrent()
        // The published Catalogue has no Printing of it, so the app makes one up.
        own(mazzo, "EB06-002" to 2)
        sendOnTheWay(mazzo, "EB06-002" to 1)
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "EB06-002" to 4)
        fun shown() = listOf(
            mazzo.collection.value!!.single().let { "${it.card.name} ${it.total}" },
            mazzo.onTheWay.value.single().let { "${it.card.name} x${it.copies}" },
            decks(mazzo).single().main.single().let { "${it.card.name}, owned ${it.owned}, ${it.picture?.printing?.id}" },
        )
        assertEquals(listOf("Zoro the Hunter 2/4", "Zoro the Hunter x1", "Zoro the Hunter, owned 2, EB06-002"), shown())
        fun stored() = server.collection("ana") to server.onTheWay("ana")
        assertEquals(listOf("EB06-002 x2") to listOf("EB06-002 x1"), stored())

        published = catalogue(
            "2026-12-24",
            listOf("""{"number": "EB06-002", "name": "Roronoa Zoro", "category": "Character", "colors": ["Red"], "cost": 4, "copyLimit": 4}"""),
            """{"language": "en", "id": "EB06-002", "card": "EB06-002", "product": "EAST BLUE", "rarity": "Rare", "picture": "", "retired": false}""",
        )
        checkAgain(mazzo)

        assertEquals(listOf("Roronoa Zoro 2/4", "Roronoa Zoro x1", "Roronoa Zoro, owned 2, EB06-002"), shown())
        assertEquals("EAST BLUE", mazzo.collection.value!!.single().copiesByPrinting.single().printing.product)
        assertEquals(listOf("EB06-002 x2") to listOf("EB06-002 x1"), stored())
        assertEquals(emptyList(), mazzo.goneNews.value)
        database.close()
    }

    @Test
    fun theCameraSeesThemEvenWithSmallErrorsInTheirText() = unreleasedTest { mazzo ->
        published = catalogue("2026-12-24", listOf(higuma, realNami))
        checkAgain(mazzo)

        // The printed card differs from the unofficial text by a typo, and the camera sees it for a while.
        for (time in listOf(0L, 200L, 400L)) {
            mazzo.read("1000\n[On Play] K.O. up to 1 of your opponent's\nCharacters with 2000 base power or iess.\nHiguma\nEast Blue/Mountain Bandits", time)
        }
        runCurrent()

        val row = mazzo.tray.value.single()
        assertEquals("EB06-004 Higuma x1 true", "${row.card.number} ${row.card.name} x${row.quantity} ${row.card.isUnreleased}")
        assertEquals("EB06-004", row.printing?.id)

        // A released Card of the same name is still told apart.
        for (time in listOf(2_000L, 2_200L)) mazzo.read("Nami\n$NAMI_EFFECT\nStraw Hat Crew\nR OP01-016", time)
        runCurrent()

        assertEquals(listOf("OP01-016", "EB06-004"), mazzo.tray.value.map { it.card.number })
    }

    @Test
    fun whenTheCameraIsNotSureOfOneItOnlyAsksToTypeIt() = unreleasedTest { mazzo ->
        published = catalogue("2026-12-24", listOf(higuma, realNami))
        checkAgain(mazzo)

        for (time in listOf(0L, 1_000L, 2_000L)) mazzo.read("Higuma\nEast Blue\nblurred by the sleeve", time)
        runCurrent()

        assertEquals(emptyList(), mazzo.tray.value)
        assertTrue(mazzo.isUnreadable.value)
    }

    @Test
    fun theOfficialCardTakesItsPlace() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-001" to 1)
        putUnreleased(mazzo, deck, "EB06-002", 4)
        mazzo.enlarge(decks(mazzo).single().main.single().picture!!.printing)

        published = catalogue(
            "2026-12-24",
            listOf("""{"number": "EB06-002", "name": "Roronoa Zoro", "category": "Character", "colors": ["Red"], "cost": 4, "copyLimit": 4}"""),
            """{"language": "en", "id": "EB06-002", "card": "EB06-002", "product": "EAST BLUE", "rarity": "Rare", "picture": "", "retired": false}""",
        )
        checkAgain(mazzo)

        val shown = decks(mazzo).single()
        assertEquals("Roronoa Zoro x4, EB06-002", shown.main.single().let { "${it.card.name} x${it.quantity}, ${it.picture?.printing?.id}" })
        assertEquals(emptyList(), shown.problems)
        assertEquals(listOf("OP01-001", "EB06-002"), shown.toBuy.map { it.card.number })
        assertEquals(emptyList(), shown.unreleased)
        // What was open shows the official Card.
        assertEquals("Roronoa Zoro", mazzo.large.value!!.card.name)
        assertEquals(listOf("EB06-002"), mazzo.search("eb06").map { it.printing.id })
        assertEquals(emptyList(), mazzo.goneNews.value)
    }

    @Test
    fun oneThatLeavesMazzoStaysInTheDeckAsItsNumber() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        putUnreleased(mazzo, deck, "EB06-002", 4)

        published = catalogue("2026-12-24", emptyList())
        checkAgain(mazzo)

        val shown = decks(mazzo).single()
        assertEquals("EB06-002 x4", shown.main.single().let { "${it.card.name} x${it.quantity}" })
        assertEquals(listOf(Reason.Gone), shown.problems.map { it.reason })
        assertEquals(emptyList(), shown.parts)
    }

    @Test
    fun aDeckWithOneThatLeftMazzoIsReadyOnlyIfThePlayerOwnsEnoughOfIt() = unreleasedTest { mazzo ->
        own(mazzo, "OP01-001" to 1, "OP01-075" to 46, "EB06-002" to 4)
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-001" to 1, "OP01-075" to 46)
        putUnreleased(mazzo, deck, "EB06-002", 4)

        published = catalogue("2026-12-24", emptyList())
        checkAgain(mazzo)
        assertEquals(true, decks(mazzo).single().isReady)

        mazzo.removeOne(mazzo.collection.value!!.single { it.card.number == "EB06-002" }.copiesByPrinting.single())
        runCurrent()

        assertEquals(false, decks(mazzo).single().isReady)
    }

    /** Eva, Ana and Marta, each with a phone and nothing to do with each other yet. */
    private fun playersTest(test: suspend TestScope.(List<Mazzo>) -> Unit) = runTest {
        val server = SimulatedServer()
        server.copyLimits = mapOf("EB06-002" to 4)
        val databases = List(3) { testDatabase() }
        test(databases.zip(listOf("Eva", "Ana", "Marta")) { database, name ->
            signIn(mazzo(database, parseCatalogue(published), clock, server.device()), name)
        })
        databases.forEach { it.close() }
    }

    private suspend fun TestScope.befriend(eva: Mazzo, other: Mazzo) {
        other.requestFriend(eva.friends.value!!.code)
        eva.requestFriend(other.friends.value!!.code)
        eva.refreshFriends()
        runCurrent()
    }

    private suspend fun TestScope.join(eva: Mazzo, other: Mazzo) {
        eva.createCommunity("Shop")
        runCurrent()
        fun community() = eva.communities.value!!.communities.single()
        other.askToJoin(community().code)
        eva.sync()
        runCurrent()
        eva.answerJoinRequest(community(), community().requests.single(), isAccepting = true)
        other.sync()
        runCurrent()
    }

    private fun unreleasedTest(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database, clock = clock) { published }
        mazzo.opened()
        runCurrent()
        test(mazzo)
        database.close()
    }

    private fun TestScope.checkAgain(mazzo: Mazzo) {
        now += 24.hours
        mazzo.opened()
        runCurrent()
    }

    private suspend fun TestScope.putUnreleased(mazzo: Mazzo, deck: String, number: String, copies: Int) {
        val card = mazzo.searchForDeck(deck, Browsing(number), withIllegal = true).first().single().card
        repeat(copies) { mazzo.putInDeck(deck, card) }
        runCurrent()
    }

    private companion object {
        const val NAMI_EFFECT = "[On Play] Look at 5 cards from the top of your deck; reveal up to 1 {Straw Hat Crew} type card other than " +
            "[Nami] and add it to your hand. Then, place the rest at the bottom of your deck in any order."

        // As the published Catalogue has them.
        val higuma = """{"number": "EB06-004", "name": "Higuma", "category": "Character", "colors": ["Red"], "cost": 1, "power": 1000,
            "counter": 2000, "types": ["East Blue", "Mountain Bandits"], "copyLimit": 4, "trigger": null, "unreleased": true,
            "effect": "[On Play] K.O. up to 1 of your opponent's Characters with 2000 base power or less."}"""
        val realNami = """{"number": "EB06-045", "name": "Nami", "category": "Character", "colors": ["Black"], "cost": 5, "power": 1000,
            "counter": 1000, "types": ["East Blue", "Straw Hat Crew"], "copyLimit": 4, "trigger": null, "unreleased": true,
            "effect": "[On Play] If your Leader has the {Straw Hat Crew} type, choose one:\\n• Play up to 2 Character cards with 1000 power other than [Nami] from your trash.\\n• Add up to 3 Character cards with a cost of 4 or less from your trash to your hand."}"""
        val leader = """{"number": "EB06-001", "name": "Zoro of the East", "category": "Leader", "colors": ["Red"], "cost": 5, "power": 5000,
            "counter": null, "copyLimit": 1, "effect": "Draw 1 card.", "trigger": null, "unreleased": true}"""
        val zoro = """{"number": "EB06-002", "name": "Zoro the Hunter", "category": "Character", "colors": ["Red"], "cost": 3, "power": 4000,
            "counter": 1000, "copyLimit": 4, "effect": null, "trigger": "Play this card.", "unreleased": true}"""
        val blue = """{"number": "EB06-003", "name": "Shiki", "category": "Character", "colors": ["Blue"], "cost": 9, "power": 9000,
            "counter": null, "copyLimit": 4, "effect": null, "trigger": null, "unreleased": true}"""

        /** The test Catalogue as published on [date], with more [cards] and perhaps a [printing]. */
        fun catalogue(date: String, cards: List<String>, printing: String? = null) = testCatalogue
            .replaceFirst("{", """{"published": "$date",""")
            .replace(""""cards": [""", """"cards": [${cards.joinToString("") { "$it," }}""")
            .replace(""""printings": [""", """"printings": [${printing?.let { "$it," }.orEmpty()}""")
    }
}
