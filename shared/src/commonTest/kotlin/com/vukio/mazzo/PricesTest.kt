package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class PricesTest {
    private val server = SimulatedServer().apply { prices = mapOf("OP01-016" to 40, "OP01-025" to 1250, "P-001" to 99) }

    private val connection = MutableStateFlow(Connection.WiFi)

    /** A Deck without an account, with its shopping list closed. */
    private fun shoppingTest(vararg cards: Pair<String, Int>, test: suspend TestScope.(Mazzo, Shopping) -> Unit) = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database, server = server.device(), connection = connection)
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, *cards)
        test(mazzo, Shopping(this, mazzo, deck))
        database.close()
    }

    /** The shopping list as the screen shows it. */
    private class Shopping(private val scope: TestScope, private val mazzo: Mazzo, val deck: String) {
        var prices = emptyMap<String, Int?>()
            private set
        var isUnreachable = false
            private set
        private var reading: Job? = null

        fun open() {
            prices = emptyMap()
            reading = scope.backgroundScope.launch {
                mazzo.buyPrices(deck).collect {
                    prices = it.byNumber
                    isUnreachable = it.isUnreachable
                }
            }
            scope.runCurrent()
        }

        fun close() = reading?.cancel()

        fun sorted(order: BuyOrder) = scope.decks(mazzo).single().toBuy(order, prices).map { it.card.number }

        val total get() = scope.decks(mazzo).single().buyTotal(prices)
    }

    @Test
    fun theTotalCountsEveryCopyToBuyAndSaysHowManyCardsHaveNoPrice() =
        shoppingTest("OP01-016" to 4, "OP01-025" to 1, "OP01-075" to 3, "OP03-022" to 1) { mazzo, shopping ->
            own(mazzo, "OP01-016" to 1)
            assertEquals(emptyList(), server.pricesAsked)

            shopping.open()

            // 3 x 0.40 + 12.50. Mr.1 and the Leader have no price, whatever their Copies.
            assertEquals(BuyTotal(cents = 1370, cardsWithoutPrice = 2), shopping.total)
            assertEquals(listOf(setOf("OP01-016", "OP01-025", "OP01-075", "OP03-022")), server.pricesAsked)
        }

    @Test
    fun theTotalFollowsTheListAndAsksOnlyForTheCardsThatJoinIt() =
        shoppingTest("OP01-016" to 2, "OP01-025" to 1) { mazzo, shopping ->
            shopping.open()

            mazzo.addBought(decks(mazzo).single().toBuy.last().printings.first(), 1)
            assertEquals(BuyTotal(cents = 80, cardsWithoutPrice = 0), shopping.total)
            put(mazzo, shopping.deck, "P-001" to 1)
            assertEquals(BuyTotal(cents = 179, cardsWithoutPrice = 0), shopping.total)

            assertEquals(listOf(setOf("OP01-016", "OP01-025"), setOf("P-001")), server.pricesAsked)
        }

    @Test
    fun aCardWhosePriceCouldNotBeAskedIsNotOneWithoutPrice() =
        shoppingTest("OP01-016" to 1, "OP01-075" to 1) { mazzo, shopping ->
            shopping.open()
            server.isReachable = false
            put(mazzo, shopping.deck, "P-001" to 1)

            assertEquals(mapOf("OP01-016" to 40, "OP01-075" to null), shopping.prices)
            // The total still says that it leaves both out.
            assertEquals(BuyTotal(cents = 40, cardsWithoutPrice = 2), shopping.total)
        }

    @Test
    fun pricesArriveWhenTheConnectionReturnsWithTheListOpen() = shoppingTest("OP01-016" to 1, "P-001" to 1) { _, shopping ->
        server.isReachable = false
        connection.value = Connection.None
        shopping.open()
        assertTrue(shopping.isUnreachable)
        assertEquals(listOf("OP01-016", "P-001"), shopping.sorted(BuyOrder.Price))

        server.isReachable = true
        connection.value = Connection.WiFi
        runCurrent()

        assertFalse(shopping.isUnreachable)
        assertEquals(listOf("P-001", "OP01-016"), shopping.sorted(BuyOrder.Price))
        // With all of them here, another connection asks for nothing.
        connection.value = Connection.None
        runCurrent()
        connection.value = Connection.Mobile
        runCurrent()
        assertEquals(1, server.pricesAsked.size)
    }

    @Test
    fun whatIsLeftToBuyCanBeSorted() =
        shoppingTest("P-001" to 1, "OP03-053" to 1, "OP01-075" to 1, "OP01-016" to 4, "OP01-025" to 1) { _, shopping ->
            // Before any price arrives, the first order is by Set and number.
            assertEquals(listOf("OP01-016", "OP01-025", "OP01-075", "OP03-053", "P-001"), shopping.sorted(BuyOrder.Price))
            assertEquals(listOf("OP01-016", "OP01-025", "OP01-075", "OP03-053", "P-001"), shopping.sorted(BuyOrder.Cheapest))

            shopping.open()

            // By one Copy: 4 of Nami cost more than the P-001. Those without a price go last.
            assertEquals(listOf("OP01-025", "P-001", "OP01-016", "OP01-075", "OP03-053"), shopping.sorted(BuyOrder.Price))
            // The cheapest first, and still those without a price last.
            assertEquals(listOf("OP01-016", "P-001", "OP01-025", "OP01-075", "OP03-053"), shopping.sorted(BuyOrder.Cheapest))
            assertEquals(listOf("OP01-016", "OP01-025", "OP01-075", "OP03-053", "P-001"), shopping.sorted(BuyOrder.Number))
            // Bell-mère, Mr.1, Nami and the two Zoros.
            assertEquals(listOf("OP03-053", "OP01-075", "OP01-016", "OP01-025", "P-001"), shopping.sorted(BuyOrder.Name))
        }

    @Test
    fun thePricesPassFromTheSummaryToItsPageWithoutAskingAgain() = shoppingTest("OP01-016" to 1) { mazzo, shopping ->
        shopping.open()
        server.isReachable = false

        // While one screen gives way to another, both are open.
        val page = Shopping(this, mazzo, shopping.deck)
        page.open()
        shopping.close()
        runCurrent()

        assertEquals(BuyTotal(cents = 40, cardsWithoutPrice = 0), page.total)
        assertEquals(1, server.pricesAsked.size)
    }

    @Test
    fun withoutAnyPriceThereIsNoTotal() = shoppingTest("OP01-075" to 1) { _, shopping ->
        shopping.open()

        assertNull(shopping.total)
    }

    @Test
    fun nothingIsKeptOnceTheListCloses() = shoppingTest("OP01-016" to 1) { _, shopping ->
        server.isReachable = false
        shopping.open()
        assertNull(shopping.total)

        shopping.close()
        server.isReachable = true
        shopping.open()
        assertEquals(BuyTotal(cents = 40, cardsWithoutPrice = 0), shopping.total)

        // Nothing is kept for later.
        shopping.close()
        server.isReachable = false
        shopping.open()
        assertNull(shopping.total)
    }
}
