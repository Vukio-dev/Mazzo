package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Unreleased cards in Decks, and nowhere else, at the app seam. */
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
            mazzo.enlarge(mazzo.searchForDeck(deck, Browsing(number)).first().single().card)
            runCurrent()
            return mazzo.largeUnreleased.value!!.run { "$name, $type, $colours, $cost, $life, $power, $counter, $effect, $trigger" }
        }

        assertEquals("Zoro of the East, Leader, [Red], null, 5, 5000, null, Draw 1 card., null", open("EB06-001"))
        assertEquals("Zoro the Hunter, Character, [Red], 3, null, 4000, 1000, null, Play this card.", open("EB06-002"))
        assertNull(mazzo.large.value)

        mazzo.closeLarge()
        runCurrent()

        assertNull(mazzo.largeUnreleased.value)
    }

    @Test
    fun theyAreNotInTheAddScreenNorInTrades() = runTest {
        val server = SimulatedServer()
        val (anasData, evasData) = testDatabase() to testDatabase()
        suspend fun phone(database: MazzoDatabase, name: String) =
            signIn(mazzo(database, parseCatalogue(published), clock, server.device()), name)
        val ana = phone(anasData, "Ana")
        val eva = phone(evasData, "Eva")
        eva.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(eva.friends.value!!.code)
        ana.refreshFriends()
        runCurrent()

        assertEquals(listOf("OP01-001", "OP01-025", "P-001"), ana.search("zoro").map { it.printing.id })
        val friend = ana.friendList.value.single()
        ana.startTrade(friend)
        for (isGiven in listOf(true, false)) {
            assertEquals(emptyList(), ana.searchForTrade("eb06", isGiven).first())
        }
        anasData.close()
        evasData.close()
    }

    @Test
    fun theCameraDoesNotSeeThem() = unreleasedTest { mazzo ->
        // With the text of Nami, which would leave the camera in doubt between the two.
        published = catalogue(
            "2026-12-24", listOf(zoro.replace("Zoro the Hunter", "Nami").replace(""""effect": null""", """"effect": "$NAMI_EFFECT", "types": ["Straw Hat Crew"]""")),
        )
        checkAgain(mazzo)

        for (time in listOf(0L, 200L)) mazzo.read("Nami\n$NAMI_EFFECT\nStraw Hat Crew\nEB06-002", time)
        runCurrent()

        assertEquals(listOf("OP01-016"), mazzo.tray.value.map { it.card.number })
    }

    @Test
    fun theOfficialCardTakesItsPlace() = unreleasedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "OP01-001" to 1)
        putUnreleased(mazzo, deck, "EB06-002", 4)
        mazzo.enlarge(decks(mazzo).single().main.single().card)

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
        // What was open is not true any more.
        assertNull(mazzo.largeUnreleased.value)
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
