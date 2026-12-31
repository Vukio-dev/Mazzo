package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Finding owned Cards and correcting their quantities, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class CollectionTest {
    @Test
    fun aRowOpensToEachPrintingOwnedWithItsQuantityAndProduct() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 1, "OP01-016_p1" to 2)

        assertEquals(
            listOf("OP01-016 x1, ROMANCE DAWN", "OP01-016_p1 x2, ROMANCE DAWN"),
            row(mazzo, "OP01-016").copiesByPrinting.map { "${it.printing.id} x${it.quantity}, ${it.printing.product}" },
        )
    }

    @Test
    fun theCollectionIsSearchedByNameOrNumber() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 1, "OP01-025" to 1, "P-001" to 1)

        val found = mapOf(
            "zoro" to listOf("OP01-025 1/4", "P-001 1/4"),
            "op1 16" to listOf("OP01-016 1/4"),
            // Not owned.
            "luffy" to emptyList(),
            "" to listOf("OP01-016 1/4", "OP01-025 1/4", "P-001 1/4"),
        )
        for ((text, rows) in found) {
            mazzo.browse(Browsing(text = text))
            assertEquals(rows, rows(mazzo), "Searching \"$text\"")
        }
    }

    @Test
    fun filtersCombine() = mazzoTest { mazzo ->
        own(
            mazzo,
            "OP01-001" to 1, "OP01-025" to 5, "OP01-040" to 4, "OP01-075" to 9,
            "OP02-024" to 1, "OP02-068" to 1, "OP03-022" to 2,
        )

        val found = mapOf(
            Browsing(colours = setOf("Blue")) to listOf("OP01-075", "OP02-068"),
            // Any of the colours chosen, and any of the Card's own.
            Browsing(colours = setOf("Blue", "Yellow")) to listOf("OP01-075", "OP02-068", "OP03-022"),
            Browsing(sets = setOf("OP02", "OP03")) to listOf("OP02-024", "OP02-068", "OP03-022"),
            Browsing(types = setOf("Leader")) to listOf("OP01-001", "OP03-022"),
            Browsing(types = setOf("Event", "Stage")) to listOf("OP02-024", "OP02-068"),
            // A Card without a Playset is never incomplete nor over it.
            Browsing(playset = PlaysetFilter.Incomplete) to listOf("OP02-024", "OP02-068"),
            Browsing(playset = PlaysetFilter.Exceeded) to listOf("OP01-025", "OP03-022"),
            Browsing(text = "zoro", colours = setOf("Red"), playset = PlaysetFilter.Exceeded) to listOf("OP01-025"),
        )
        for ((browsing, numbers) in found) {
            mazzo.browse(browsing)
            assertEquals(numbers, numbers(mazzo), "$browsing")
        }
    }

    @Test
    fun theSetsToFilterByAreThoseOwned() = mazzoTest { mazzo ->
        own(mazzo, "P-001" to 1, "OP02-024" to 1, "OP01-016" to 1, "OP01-025" to 1)

        assertEquals(listOf("OP02", "OP01", "P"), mazzo.ownedFilters.first().sets())
    }

    @Test
    fun theOpSetsGoBeforeTheOthers() {
        val ids = listOf("EB01-001", "OP02-024", "P-001", "ST01-001", "OP01-016")
        val catalogue = parseCatalogue(testCatalogue).withStandIns(setOf(PrintingId("en", "EB01-001"), PrintingId("en", "ST01-001")))

        assertEquals(
            listOf("OP01-016", "OP02-024", "EB01-001", "P-001", "ST01-001"),
            catalogue.ownedCards(ids.map { OwnedPrinting("en", it, 1) }).map { it.card.number },
        )
    }

    @Test
    fun theCollectionIsSortedByNumberNameCostOrMostCopies() = mazzoTest { mazzo ->
        own(mazzo, "OP01-001" to 1, "OP01-016" to 2, "OP01-025" to 1, "OP02-068" to 3, "OP02-024" to 1)

        val sorted = mapOf(
            Order.Number to listOf("OP01-001", "OP01-016", "OP01-025", "OP02-024", "OP02-068"),
            Order.Name to listOf("OP02-068", "OP02-024", "OP01-016", "OP01-001", "OP01-025"),
            // Last the Cards without a cost: a Leader, whose number is its life, and an Event.
            Order.Cost to listOf("OP01-016", "OP02-024", "OP01-025", "OP01-001", "OP02-068"),
            Order.Copies to listOf("OP02-068", "OP01-016", "OP01-001", "OP01-025", "OP02-024"),
        )
        for ((order, numbers) in sorted) {
            mazzo.browse(Browsing(order = order))
            assertEquals(numbers, numbers(mazzo), "$order")
        }
    }

    @Test
    fun minusAndPlusApplyImmediatelyAndStayAfterClosingTheApp() = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database)
        own(mazzo, "OP01-016" to 2, "OP01-016_p1" to 1)

        mazzo.addOne(copies(mazzo, "OP01-016_p1"))
        mazzo.removeOne(copies(mazzo, "OP01-016"))

        assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x2"), printings(mazzo, "OP01-016"))
        assertEquals(listOf("OP01-016 3/4"), rows(mazzo(database)))
        database.close()
    }

    @Test
    fun aPrintingAtZeroStaysAndUndoBringsItsLastCopyBackOnce() = mazzoTest { mazzo ->
        own(mazzo, "OP01-025" to 1)
        val copies = copies(mazzo, "OP01-025")

        // One tap more than there are Copies, as when tapping fast.
        repeat(2) { mazzo.removeOne(copies) }
        assertEquals(listOf("OP01-025 0/4"), rows(mazzo))
        assertEquals(listOf("OP01-025 x0"), printings(mazzo, "OP01-025"))
        assertEquals(emptyList(), mazzo.ownedFilters.first().sets())

        repeat(2) { mazzo.undoRemoving(copies(mazzo, "OP01-025")) }
        assertEquals(listOf("OP01-025 1/4"), rows(mazzo))
    }

    @Test
    fun aRowAtZeroGoesWhenThePlayerLeavesOrChangesTheSearchOrAFilter() {
        val leaving = mapOf<String, (Mazzo) -> Unit>(
            "another tab" to { it.selectTab(Tab.Decks) },
            "the add screen" to { it.startAdding() },
            "the search" to { it.browse(Browsing(text = "zoro")) },
            "a filter" to { it.browse(Browsing(colours = setOf("Red"))) },
        )
        for ((name, leave) in leaving) mazzoTest { mazzo ->
            own(mazzo, "OP01-025" to 1)
            mazzo.removeOne(copies(mazzo, "OP01-025"))
            mazzo.selectTab(Tab.Collection)
            assertEquals(listOf("OP01-025 0/4"), rows(mazzo))

            leave(mazzo)

            assertEquals(emptyList(), rows(mazzo), "After $name")
        }
    }

    @Test
    fun aCorrectedRowKeepsItsPlaceUntilTheListChanges() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 3, "OP01-025" to 2, "OP02-024" to 1)
        val incomplete = Browsing(playset = PlaysetFilter.Incomplete, order = Order.Copies)
        mazzo.browse(incomplete)

        // Completes its Playset, and passes the first row.
        repeat(2) { mazzo.addOne(copies(mazzo, "OP01-025")) }
        mazzo.removeOne(copies(mazzo, "OP02-024"))
        assertEquals(listOf("OP01-016 3/4", "OP01-025 4/4", "OP02-024 0/4"), rows(mazzo))

        // Only another search or filter takes away a row at 0.
        mazzo.browse(incomplete.copy(order = Order.Number))
        assertEquals(listOf("OP01-016 3/4", "OP02-024 0/4"), rows(mazzo))
    }

    @Test
    fun anotherOrderKeepsARowAtZeroWhoseCardHasOtherCorrections() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 1, "OP01-016_p1" to 2)
        val incomplete = Browsing(playset = PlaysetFilter.Incomplete)
        mazzo.browse(incomplete)
        mazzo.removeOne(copies(mazzo, "OP01-016"))
        repeat(3) { mazzo.addOne(copies(mazzo, "OP01-016_p1")) }
        runCurrent()

        mazzo.browse(incomplete.copy(order = Order.Name))

        assertEquals(listOf("OP01-016 x0", "OP01-016_p1 x5"), printings(mazzo, "OP01-016"))
    }

    @Test
    fun anotherPrintingOfTheCardCanBeAdded() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016" to 1, "OP01-025" to 1)
        assertEquals(emptyList(), row(mazzo, "OP01-025").otherPrintings)

        // The retired one is not offered.
        val alternate = row(mazzo, "OP01-016").otherPrintings.single()
        mazzo.addPrinting(alternate)

        assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x1"), printings(mazzo, "OP01-016"))
        assertEquals(emptyList(), row(mazzo, "OP01-016").otherPrintings)
    }

    private fun TestScope.cards(mazzo: Mazzo): List<OwnedCard> {
        runCurrent()
        return mazzo.collection.value!!
    }

    private fun TestScope.row(mazzo: Mazzo, number: String) = cards(mazzo).single { it.card.number == number }

    private fun TestScope.copies(mazzo: Mazzo, id: String) =
        cards(mazzo).flatMap { it.copiesByPrinting }.single { it.printing.id == id }

    /** The rows inside a Card's row. */
    private fun TestScope.printings(mazzo: Mazzo, number: String) =
        row(mazzo, number).copiesByPrinting.map { "${it.printing.id} x${it.quantity}" }

    private fun TestScope.numbers(mazzo: Mazzo) = cards(mazzo).map { it.card.number }

    private fun TestScope.rows(mazzo: Mazzo) = cards(mazzo).map { "${it.card.number} ${it.total}" }
}
