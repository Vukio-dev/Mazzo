package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The order of the player's Decks in the Decks tab, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeckOrderTest {
    private var now = Instant.parse("2026-12-23T12:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }
    private val server = SimulatedServer()

    private val databases = mutableListOf<MazzoDatabase>()

    private fun orderTest(test: suspend TestScope.() -> Unit) = runTest {
        test()
        databases.forEach { it.close() }
    }

    private fun TestScope.database() = testDatabase().also { databases += it }

    private fun TestScope.phone(database: MazzoDatabase = database()) = mazzo(database, clock = clock, server = server.device())

    private suspend fun TestScope.signIn(mazzo: Mazzo) {
        mazzo.signIn { GoogleToken("ana", "") }
        runCurrent()
        mazzo.acceptTerms()
        runCurrent()
    }

    /** The list as the screen shows it. */
    private fun TestScope.list(mazzo: Mazzo): DeckList {
        val watching = launch { mazzo.deckList.collect {} }
        runCurrent()
        return mazzo.deckList.value!!.also { watching.cancel() }
    }

    private fun TestScope.names(mazzo: Mazzo) = list(mazzo).decks.map { it.name }

    @Test
    fun theDecksStartByNameAndTheChosenOrderStaysOnThePhone() = orderTest {
        val database = database()
        val mazzo = phone(database)
        create(mazzo, "Zoro")
        create(mazzo, "ace")
        assertEquals(DeckOrder.Name, list(mazzo).order)
        assertEquals(listOf("ace", "Zoro"), names(mazzo))

        signIn(mazzo)
        mazzo.orderDecks(DeckOrder.Newest)
        runCurrent()

        assertEquals(DeckOrder.Newest, list(phone(database)).order)
        mazzo.signOut()
        runCurrent()
        assertEquals(DeckOrder.Newest, list(mazzo).order)
    }

    @Test
    fun newestPutsTheLatestCreatedFirstAndThoseWithoutADateLast() = orderTest {
        val database = database()
        val mazzo = phone(database)
        database.decks().create(SavedDeck("older-b", "Old B"))
        database.decks().create(SavedDeck("older-a", "Old A"))
        val first = create(mazzo, "Nami")
        now += 1.days
        create(mazzo, "Zoro")
        create(mazzo, "Ace")
        mazzo.orderDecks(DeckOrder.Newest)
        assertEquals(listOf("Ace", "Zoro", "Nami", "Old A", "Old B"), names(mazzo))

        now += 1.days
        mazzo.renameDeck(first, "Robin")
        put(mazzo, first, "OP01-016" to 1)

        assertEquals(listOf("Ace", "Zoro", "Robin", "Old A", "Old B"), names(mazzo))
    }

    @Test
    fun pastedAndTournamentDecksHaveTheirDateToo() = orderTest {
        val first = phone()
        signIn(first)
        create(first, "New")
        first.importDeck("1xOP01-001\n4xOP01-016")
        runCurrent()
        first.createImported("Pasted")
        first.saveTournamentDeck(TournamentDeck("OP01-001", mapOf("OP01-016" to 4), "Event", "1st", "2026-12-20"), "Tournament")
        first.sync()
        val second = phone()
        signIn(second)

        val dates = listOf("New" to 1798027200000, "Pasted" to 1798027200000, "Tournament" to 1798027200000)
        assertEquals(dates, decks(first).map { it.name to it.created })
        assertEquals(dates, decks(second).map { it.name to it.created })
    }

    @Test
    fun aDeckThat110SendsBackWithoutItsDateKeepsIt() = orderTest {
        val mazzo = phone()
        signIn(mazzo)
        val deck = create(mazzo, "Zoro")
        mazzo.sync()

        val old = server.device(isOld = true).apply { signIn(GoogleToken("ana", "")) }
        val renamed = DeckVersion("change", deck, DeckContent("Nami", Format.Standard, emptyList()))
        old.sync("ana", emptyList(), emptyList(), listOf(renamed), emptyList(), since = 0, isJoining = false, onTheWay = emptyList())
        mazzo.sync()

        assertEquals(listOf("Nami" to 1798027200000), decks(mazzo).map { it.name to it.created })
    }

    /** A Deck with these Cards. */
    private suspend fun TestScope.deck(mazzo: Mazzo, name: String, vararg cards: Pair<String, Int>) =
        create(mazzo, name).also { put(mazzo, it, *cards) }

    @Test
    fun fewestCardsLeftCountsTheCopiesThatAreLackedAndTheEmptyPlaces() = orderTest {
        val mazzo = phone()
        own(mazzo, "OP01-001" to 1, "OP01-075" to 50)
        deck(mazzo, "Empty")
        deck(mazzo, "Half", "OP01-001" to 1, "OP01-075" to 20)
        deck(mazzo, "Lacks three", "OP01-001" to 1, "OP01-075" to 47, "OP01-016" to 3)
        deck(mazzo, "No leader", "OP01-075" to 50)

        mazzo.orderDecks(DeckOrder.FewestCardsLeft)

        assertEquals(listOf("No leader", "Lacks three", "Half", "Empty"), names(mazzo))
    }

    /** Decks to order by their cost, with the Leader OP01-001 and OP01-075 owned. */
    private suspend fun TestScope.decksToFinish(mazzo: Mazzo) {
        server.prices = mapOf("OP01-016" to 40, "OP01-025" to 1250, "P-001" to 99)
        own(mazzo, "OP01-001" to 1, "OP01-075" to 50)
        deck(mazzo, "A unpriced", "OP03-022" to 1, "OP01-075" to 50)
        deck(mazzo, "B one P", "OP01-001" to 1, "OP01-075" to 49, "P-001" to 1)
        deck(mazzo, "C two Nami", "OP01-001" to 1, "OP01-075" to 48, "OP01-016" to 2)
        // The one with a price costs the least of all, but the other has none.
        deck(mazzo, "A partly priced", "OP01-001" to 1, "OP01-075" to 48, "OP01-016" to 1, "OP03-053" to 1)
        deck(mazzo, "D owned", "OP01-001" to 1, "OP01-075" to 50)
        // It would be the cheapest to buy for, if its cost were known.
        deck(mazzo, "E started", "OP01-016" to 1, "OP01-025" to 1)
        deck(mazzo, "F empty")
    }

    private val byCost = listOf("D owned", "C two Nami", "B one P", "A partly priced", "A unpriced", "E started", "F empty")

    private val byName = byCost.sorted()

    @Test
    fun cheapestPutsTheCompleteDecksByWhatIsLeftToBuyAndThenTheOthers() = orderTest {
        val mazzo = phone()
        decksToFinish(mazzo)

        mazzo.orderDecks(DeckOrder.Cheapest)

        assertEquals(byCost, names(mazzo))
        assertEquals(listOf(setOf("OP01-016", "OP03-022", "OP03-053", "P-001")), server.pricesAsked)
    }

    @Test
    fun pricesAreOnlyAskedForWhileTheListByCostIsShown() = orderTest {
        val mazzo = phone()
        decksToFinish(mazzo)
        val watching = backgroundScope.launch { mazzo.deckList.collect {} }
        for (order in listOf(DeckOrder.Name, DeckOrder.Newest, DeckOrder.FewestCardsLeft)) {
            mazzo.orderDecks(order)
            runCurrent()
        }
        watching.cancel()
        runCurrent()

        mazzo.orderDecks(DeckOrder.Cheapest)
        runCurrent()

        assertEquals(emptyList(), server.pricesAsked)
    }

    @Test
    fun withoutAConnectionTheyGoByNameUntilItReturns() = orderTest {
        val connection = MutableStateFlow(Connection.None)
        val mazzo = mazzo(database(), server = server.device(), connection = connection)
        decksToFinish(mazzo)
        server.isReachable = false
        mazzo.orderDecks(DeckOrder.Cheapest)
        backgroundScope.launch { mazzo.deckList.collect {} }
        runCurrent()

        fun shown() = mazzo.deckList.value!!.let { list -> Triple(list.decks.map { it.name }, list.order, list.lacksPrices) }
        assertEquals(Triple(byName, DeckOrder.Cheapest, true), shown())

        server.isReachable = true
        connection.value = Connection.WiFi
        runCurrent()

        assertEquals(Triple(byCost, DeckOrder.Cheapest, false), shown())
    }
}
