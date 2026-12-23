package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class PricesTest {
    private val server = SimulatedServer().apply { prices = mapOf("OP01-016" to 40, "OP01-025" to 1250, "P-001" to 99) }

    /** A Deck without an account, with its shopping list closed. */
    private fun shoppingTest(vararg cards: Pair<String, Int>, test: suspend TestScope.(Mazzo, Shopping) -> Unit) = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database, server = server.device())
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, *cards)
        test(mazzo, Shopping(this, mazzo, deck))
        database.close()
    }

    /** The shopping list as the screen shows it. */
    private class Shopping(private val scope: TestScope, private val mazzo: Mazzo, val deck: String) {
        var prices = emptyMap<String, Int?>()
            private set
        private var reading: Job? = null

        fun open() {
            prices = emptyMap()
            reading = scope.backgroundScope.launch { mazzo.buyPrices(deck).collect { prices = it } }
            scope.runCurrent()
        }

        fun close() = reading?.cancel()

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
    fun withoutAnyPriceThereIsNoTotal() = shoppingTest("OP01-075" to 1) { _, shopping ->
        shopping.open()

        assertNull(shopping.total)
    }

    @Test
    fun withoutConnectionThereAreNoPricesUntilTheListOpensAgain() = shoppingTest("OP01-016" to 1) { _, shopping ->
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
