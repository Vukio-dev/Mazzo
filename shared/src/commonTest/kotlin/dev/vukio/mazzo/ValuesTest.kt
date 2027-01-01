package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class ValuesTest {
    /** The alternate art `OP01-016_p2` counts at the cheapest of its Card, and `OP01-075` has no figure. */
    private var published: String? = """
        {
          "day": "2026-12-26",
          "printings": {"OP01-016": 100, "OP01-016_p1": 3000, "OP01-025": 50, "OP01-001": 1234},
          "cards": {"OP01-016": 100, "OP01-025": 50, "OP01-001": 1234, "P-001": 700, "OP01-040": 50}
        }
    """
    private var now = Instant.parse("2026-12-26T18:00:00Z")
    private val clock = object : Clock {
        override fun now() = this@ValuesTest.now
    }
    private var downloads = 0
    private val connection = MutableStateFlow(Connection.WiFi)

    /** A Collection without an account. */
    private fun valuesTest(vararg copies: Pair<String, Int>, test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        val mazzo = open(database)
        own(mazzo, *copies)
        test(mazzo)
        database.close()
    }

    private fun TestScope.open(database: MazzoDatabase) = mazzo(
        database,
        clock = clock,
        connection = connection,
        downloadValues = {
            downloads++
            published ?: error("No connection")
        },
    ).also {
        it.opened()
        runCurrent()
    }

    private fun TestScope.value(mazzo: Mazzo): CollectionValue? {
        runCurrent()
        return mazzo.collectionValue.value
    }

    private fun value(cents: Long, estimated: Int = 0, unknown: Int = 0, areSpares: Boolean = false) =
        CollectionValue(cents, estimated, unknown, areSpares, Instant.parse("2026-12-26T12:00:00Z").toEpochMilliseconds())

    @Test
    fun aCollectionIsWorthTheValueOfAllItsCopies() = valuesTest("OP01-016" to 3, "OP01-016_p1" to 1, "OP01-025" to 2) { mazzo ->
        assertEquals(value(3400), value(mazzo))
        assertEquals(false, value(mazzo)?.isAtLeast)

        mazzo.removeOne(mazzo.collection.value!!.first().copiesByPrinting.last())

        assertEquals(value(400), value(mazzo))
    }

    @Test
    fun aCopyWithoutItsOwnValueCountsAtTheCheapestOfItsCard() = valuesTest("OP01-016_p1" to 1, "P-001" to 2, "OP01-075" to 3) { mazzo ->
        assertEquals(value(4400, estimated = 2, unknown = 3), value(mazzo))
        assertEquals(true, value(mazzo)?.isAtLeast)

        // One reason is enough.
        mazzo.browse(Browsing(sets = setOf("P")))
        assertEquals(true, value(mazzo)?.isAtLeast)
        // Without any figure there is nothing to say.
        mazzo.browse(Browsing(text = "OP01-075"))
        assertNull(value(mazzo))
    }

    @Test
    fun theFigureFollowsTheSearchAndTheFilters() = valuesTest("OP01-016" to 1, "OP01-025" to 2, "OP01-001" to 1) { mazzo ->
        mazzo.browse(Browsing(text = "zoro"))
        assertEquals(value(1334), value(mazzo))

        mazzo.browse(Browsing(text = "zoro", types = setOf("Character")))
        assertEquals(value(100), value(mazzo))

        mazzo.browse(Browsing(text = "nobody"))
        assertNull(value(mazzo))
    }

    @Test
    fun withTheKeptFilterOnlyTheKeptOnesCount() = valuesTest("OP01-016" to 4, "OP01-016_p1" to 2, "OP01-025" to 1) { mazzo ->
        val alternateArt = PrintingId("en", "OP01-016_p1")
        mazzo.keep(setOf(alternateArt), isKept = true)
        assertEquals(value(6450), value(mazzo))

        mazzo.browse(Browsing(isKept = true))
        assertEquals(value(6000), value(mazzo))

        // It still shows, to correct a mistake, but it is not Kept.
        mazzo.keep(setOf(alternateArt), isKept = false)
        assertNull(value(mazzo))
    }

    @Test
    fun withMoreThanAPlaysetOnlyTheCheapestSparesCount() = valuesTest("OP01-016" to 4, "OP01-016_p1" to 2, "OP01-025" to 4) { mazzo ->
        mazzo.browse(Browsing(playset = PlaysetFilter.Exceeded))

        assertEquals(value(200, areSpares = true), value(mazzo))
    }

    @Test
    fun theKeptCopiesAreNotAmongTheSparesButCountTowardsThePlayset() = valuesTest("OP01-016" to 4, "OP01-016_p1" to 2) { mazzo ->
        mazzo.browse(Browsing(playset = PlaysetFilter.Exceeded))
        mazzo.keep(setOf(PrintingId("en", "OP01-016")), isKept = true)
        assertEquals(value(6000, areSpares = true), value(mazzo))

        // One Copy is not Kept, though there are two beyond the Playset.
        mazzo.removeOne(mazzo.collection.value!!.single().copiesByPrinting.last())
        mazzo.addPrinting(mazzo.collection.value!!.single().copiesByPrinting.first().printing)
        assertEquals(value(3000, areSpares = true), value(mazzo))

        mazzo.keep(setOf(PrintingId("en", "OP01-016_p1")), isKept = true)
        assertNull(value(mazzo))
        // Both filters show the Kept ones, which are no Spares to sell.
        mazzo.browse(Browsing(playset = PlaysetFilter.Exceeded, isKept = true))
        assertEquals(value(3500), value(mazzo))
    }

    @Test
    fun withoutAFileThereIsNoFigureUntilMazzoOpensAgain() = valuesTest("OP01-025" to 1) { mazzo ->
        val file = published
        published = null
        now += 1.days
        mazzo.opened()
        // The one downloaded before stays while the app is open.
        assertEquals(value(50), value(mazzo))

        for (bad in listOf(null, "<html>", """{"day": "yesterday", "printings": {}, "cards": {}}""")) {
            published = bad
            val database = testDatabase()
            val another = open(database)
            own(another, "OP01-025" to 1)
            assertNull(value(another))

            published = file
            another.opened()
            assertEquals(value(50), value(another))
            // Nothing stays on the phone.
            published = null
            assertNull(value(open(database)))
            database.close()
        }
    }

    @Test
    fun theFileIsDownloadedOnceADay() = valuesTest("OP01-025" to 1) { mazzo ->
        mazzo.opened()
        runCurrent()
        assertEquals(1, downloads)

        now += 1.days
        mazzo.opened()
        runCurrent()
        assertEquals(2, downloads)
    }

    private fun TestScope.ordered(mazzo: Mazzo, order: Order, browsing: Browsing = Browsing()): List<String> {
        mazzo.browse(browsing.copy(order = order))
        runCurrent()
        return mazzo.collection.value!!.map { it.card.number }
    }

    private suspend fun TestScope.lacksValues(mazzo: Mazzo): Boolean {
        runCurrent()
        return mazzo.lacksValues.first()
    }

    @Test
    fun aCardGoesByTheSumOfItsCopiesAndThoseWithoutAValueGoLast() = valuesTest(
        "OP01-016" to 1, "OP01-025" to 4, "OP01-040" to 2, "OP01-001" to 1, "OP01-075" to 1, "OP02-024" to 1, "P-001" to 1,
    ) { mazzo ->
        // Four Copies of 50 go before one of 100. Those that tie go by number.
        assertEquals(
            listOf("OP01-001", "P-001", "OP01-025", "OP01-016", "OP01-040", "OP01-075", "OP02-024"),
            ordered(mazzo, Order.MostValuable),
        )
        assertEquals(
            listOf("OP01-016", "OP01-040", "OP01-025", "P-001", "OP01-001", "OP01-075", "OP02-024"),
            ordered(mazzo, Order.LeastValuable),
        )
    }

    @Test
    fun onlyTheKeptCopiesAddUpWithThatFilter() = valuesTest("OP01-016" to 1, "OP01-016_p1" to 1, "OP01-025" to 6) { mazzo ->
        mazzo.keep(setOf(PrintingId("en", "OP01-016"), PrintingId("en", "OP01-025")), isKept = true)
        assertEquals(listOf("OP01-016", "OP01-025"), ordered(mazzo, Order.MostValuable))
        assertEquals(listOf("OP01-025", "OP01-016"), ordered(mazzo, Order.MostValuable, Browsing(isKept = true)))
        assertEquals(listOf("OP01-016", "OP01-025"), ordered(mazzo, Order.LeastValuable, Browsing(isKept = true)))

        // The one that the player stops keeping stays in its place.
        mazzo.keep(setOf(PrintingId("en", "OP01-016")), isKept = false)
        runCurrent()
        assertEquals(listOf("OP01-016", "OP01-025"), mazzo.collection.value!!.map { it.card.number })
    }

    @Test
    fun onlyTheSparesAddUpWithMoreThanAPlayset() = valuesTest("OP01-016" to 4, "OP01-016_p1" to 1, "OP01-025" to 8) { mazzo ->
        val spares = Browsing(playset = PlaysetFilter.Exceeded)
        assertEquals(listOf("OP01-016", "OP01-025"), ordered(mazzo, Order.MostValuable))
        assertEquals(listOf("OP01-025", "OP01-016"), ordered(mazzo, Order.MostValuable, spares))
        assertEquals(listOf("OP01-016", "OP01-025"), ordered(mazzo, Order.LeastValuable, spares))
    }

    @Test
    fun noRowMovesWhileItsCopiesAreCorrectedThoughItsSumChanges() = valuesTest("OP01-016" to 6, "OP01-025" to 5) { mazzo ->
        val browsing = Browsing(playset = PlaysetFilter.Exceeded, order = Order.MostValuable)
        assertEquals(listOf("OP01-016", "OP01-025"), ordered(mazzo, Order.MostValuable, browsing))
        fun row(number: String) = mazzo.collection.value!!.single { it.card.number == number }
        fun sum(number: String) = mazzo.recentValues.value!!.ofRow(row(number), browsing)

        repeat(2) {
            mazzo.removeOne(row("OP01-016").copiesByPrinting.single())
            runCurrent()
        }
        repeat(6) {
            mazzo.addOne(row("OP01-025").copiesByPrinting.single())
            runCurrent()
        }

        assertEquals(listOf("OP01-016", "OP01-025"), mazzo.collection.value!!.map { it.card.number })
        // Without Spares there is nothing to say.
        assertNull(sum("OP01-016"))
        assertEquals(RowValue(350, isAtLeast = false), sum("OP01-025"))
    }

    @Test
    fun aRowAddsUpTheCopiesThatCount() = valuesTest("OP01-016" to 3, "P-001" to 2, "OP01-075" to 1) { mazzo ->
        ordered(mazzo, Order.MostValuable)
        val values = mazzo.recentValues.value!!
        fun row(number: String) = mazzo.collection.value!!.single { it.card.number == number }
        fun sum(number: String) = values.ofRow(row(number), Browsing())
        fun one(number: String) = row(number).let { row -> values.of(row.card, row.copiesByPrinting.single()) }

        assertEquals(RowValue(300, isAtLeast = false), sum("OP01-016"))
        assertEquals(RowValue(1400, isAtLeast = true), sum("P-001"))
        assertEquals(RowValue(null, isAtLeast = false), sum("OP01-075"))
        assertEquals(100 to true, one("OP01-016").let { it.cents to it.isOwn })
        assertEquals(700 to false, one("P-001").let { it.cents to it.isOwn })
        assertNull(one("OP01-075").cents)

        mazzo.removeOne(row("OP01-075").copiesByPrinting.single())
        runCurrent()
        assertNull(sum("OP01-075"))
    }

    @Test
    fun aRowKeepsItsPlaceWhileTheLastCopyOfAPrintingIsTakenAway() = valuesTest("OP01-016_p1" to 1, "OP01-025" to 1) { mazzo ->
        assertEquals(listOf("OP01-016", "OP01-025"), ordered(mazzo, Order.MostValuable))

        mazzo.removeOne(mazzo.collection.value!!.first().copiesByPrinting.single())
        runCurrent()

        assertEquals(listOf("OP01-016", "OP01-025"), mazzo.collection.value!!.map { it.card.number })
    }

    @Test
    fun withoutValuesTheOrderIsByNumberUntilTheConnectionReturns() = runTest {
        val file = published
        published = null
        connection.value = Connection.None
        val database = testDatabase()
        val mazzo = open(database)
        own(mazzo, "OP01-016" to 1, "OP01-001" to 1)
        assertEquals(listOf("OP01-001", "OP01-016"), ordered(mazzo, Order.LeastValuable))
        assertEquals(true, lacksValues(mazzo))

        published = file
        connection.value = Connection.WiFi
        runCurrent()

        assertEquals(listOf("OP01-016", "OP01-001"), mazzo.collection.value!!.map { it.card.number })
        assertEquals(false, lacksValues(mazzo))
        // With today's on the phone, another connection asks for nothing.
        val asked = downloads
        connection.value = Connection.None
        runCurrent()
        connection.value = Connection.Mobile
        runCurrent()
        assertEquals(asked, downloads)
        database.close()
    }

    @Test
    fun aFileOlderThan30DaysIsIgnored() = valuesTest("OP01-025" to 1) { mazzo ->
        now = Instant.parse("2027-01-25T23:59:00Z")
        mazzo.opened()
        assertNotNull(value(mazzo))

        now = Instant.parse("2027-01-26T00:00:00Z")
        mazzo.opened()
        assertNull(value(mazzo))
    }
}
