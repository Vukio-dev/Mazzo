package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The Friends' cards beside the player's own, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendsInCollectionTest {
    private val server = SimulatedServer()
    private val withFriends = Browsing(withFriends = true)

    @Test
    fun itIsAFilterThatIsOffWhenMazzoOpens() = groupTest { ana, (dani) ->
        own(ana, "OP01-016" to 1)
        share(ana, dani, "OP01-016" to 2, "OP01-025" to 1)
        assertEquals(listOf("OP01-016 1/4"), rows(ana))
        assertEquals(0, ana.browsing.value.filters)

        ana.browse(withFriends)
        assertEquals(1, ana.browsing.value.filters)
        assertEquals(listOf("OP01-016 1/4, Dani 2", "OP01-025 0/4, Dani 1"), rows(ana))

        ana.browse(Browsing())
        assertEquals(listOf("OP01-016 1/4"), rows(ana))
    }

    @Test
    fun eachPrintingSaysWhoHasItAndWhoKeepsItThoseWithTheMostFirst() = groupTest { ana, (dani, leo, marta) ->
        own(ana, "OP01-016" to 2)
        dani.keep(setOf(PrintingId("en", "OP01-016_p1")), isKept = true)
        share(ana, dani, "OP01-016" to 1, "OP01-016_p1" to 1)
        share(ana, leo, "OP01-016" to 4)
        share(ana, marta, "OP01-016" to 1, "OP01-016_p1" to 2)
        ana.browse(withFriends)

        assertEquals(listOf("OP01-016 2/4, Leo 4, Marta 3, Dani 2"), rows(ana))
        assertEquals(
            listOf("OP01-016 x2: Leo 4, Dani 1, Marta 1", "OP01-016_p1 x0, not hers: Marta 2, Dani 1 Kept"),
            printings(ana),
        )
        assertEquals(listOf(6, 3), ana.collection.value!!.single().copiesByPrinting.map { it.friendCopies })
    }

    @Test
    fun theCounterAndTheValueStayThoseOfThePlayer() = groupTest(
        values = """{"day": "2026-12-26", "printings": {"OP01-016": 100, "OP01-025": 5000}, "cards": {}}""",
    ) { ana, (dani) ->
        own(ana, "OP01-016" to 2)
        dani.keep(setOf(PrintingId("en", "OP01-025")), isKept = true)
        share(ana, dani, "OP01-016" to 3, "OP01-025" to 4)
        runCurrent()
        val value = assertNotNull(ana.collectionValue.value)
        assertEquals(200, value.cents)

        ana.browse(withFriends)
        runCurrent()

        val cards = ana.collection.value!!
        assertEquals(2, cards.sumOf { it.copies })
        assertEquals(7, cards.sumOf { it.friendCopies })
        assertEquals(value, ana.collectionValue.value)
    }

    @Test
    fun theSearchAndMostFiltersApplyToEveryone() = groupTest { ana, (dani) ->
        own(ana, "OP01-016" to 1)
        share(ana, dani, "OP01-040" to 1, "OP02-024" to 1, "OP02-068" to 1)

        val found = mapOf(
            withFriends.copy(text = "moby") to listOf("OP02-024"),
            withFriends.copy(sets = setOf("OP01")) to listOf("OP01-016", "OP01-040"),
            withFriends.copy(colours = setOf("Red")) to listOf("OP01-016", "OP02-024"),
            withFriends.copy(types = setOf("Event")) to listOf("OP02-068"),
        )
        assertEquals(listOf("OP01"), ana.ownedFilters.first().sets())
        for ((browsing, numbers) in found) {
            ana.browse(browsing)
            assertEquals(numbers, numbers(ana), "$browsing")
        }
        assertEquals(listOf("OP02", "OP01"), ana.ownedFilters.first().sets())
    }

    @Test
    fun thePlaysetFiltersAndKeptLookOnlyAtThePlayers() = groupTest { ana, (dani) ->
        own(ana, "OP01-016" to 5, "OP01-025" to 4, "OP02-024" to 1)
        // The mark stays after her last Copy, and only the Kept filter still shows it.
        own(ana, "OP02-068" to 1)
        ana.keep(listOf("OP01-025", "OP02-068").map { PrintingId("en", it) }.toSet(), isKept = true)
        runCurrent()
        ana.removeOne(ana.collection.value!!.single { it.card.number == "OP02-068" }.copiesByPrinting.single())
        share(ana, dani, "OP01-025" to 1, "OP01-040" to 5, "OP02-068" to 1)

        ana.browse(withFriends.copy(playset = PlaysetFilter.Exceeded))
        assertEquals(listOf("OP01-016"), numbers(ana))
        ana.browse(withFriends.copy(playset = PlaysetFilter.Incomplete))
        assertEquals(listOf("OP01-040", "OP02-024", "OP02-068"), numbers(ana))
        ana.browse(withFriends.copy(isKept = true))
        assertEquals(listOf("OP01-025", "OP02-068"), numbers(ana))
    }

    @Test
    fun byCopiesThePlayersGoFirstAndTiesGoByWhatFriendsHave() = groupTest { ana, (dani, leo) ->
        own(ana, "OP01-016" to 2, "OP01-025" to 1, "OP02-024" to 1)
        share(ana, dani, "OP01-040" to 3, "OP02-024" to 1, "OP02-068" to 2)
        share(ana, leo, "OP02-068" to 2)

        ana.browse(withFriends.copy(order = Order.Copies))

        assertEquals(listOf("OP01-016", "OP02-024", "OP01-025", "OP02-068", "OP01-040"), numbers(ana))
    }

    @Test
    fun aCardThatAFriendHasMovesWithItsNewCopiesInAnotherOrder() = groupTest { ana, (dani) ->
        own(ana, "OP01-016" to 1, "OP01-025" to 2)
        share(ana, dani, "OP01-016_p1" to 1)
        ana.browse(withFriends)
        repeat(2) { ana.addOne(cards(ana).first().copiesByPrinting.first()) }
        runCurrent()

        ana.browse(withFriends.copy(order = Order.Copies))

        assertEquals(listOf("OP01-016", "OP01-025"), numbers(ana))
    }

    @Test
    fun plusAndMinusWorkOnAPrintingThatOnlyAFriendHasAndNeverChangeTheFriends() = groupTest { ana, (dani) ->
        own(ana, "OP01-016" to 1)
        share(ana, dani, "OP01-025" to 2)
        ana.browse(withFriends)
        assertEquals("OP01-025 x0, not hers: Dani 2", printings(ana).last())

        ana.addOne(ana.collection.value!!.last().copiesByPrinting.single())
        assertEquals("OP01-025 x1: Dani 2", printings(ana).last())
        ana.removeOne(ana.collection.value!!.last().copiesByPrinting.single())
        assertEquals("OP01-025 x0: Dani 2", printings(ana).last())

        // Another search forgets the correction, not the Card.
        ana.browse(withFriends.copy(text = "zoro"))
        assertEquals("OP01-025 x0, not hers: Dani 2", printings(ana).last())
        ana.sync()
        dani.sync()
        runCurrent()
        assertEquals(listOf("OP01-025 2/4"), rows(dani))
    }

    @Test
    fun aFriendsNameOpensTheirCollectionSearchedForThatCard() = groupTest { ana, (dani) ->
        share(ana, dani, "OP01-016" to 1, "OP01-025" to 1, "P-001" to 1)
        ana.browse(withFriends)
        runCurrent()

        for (row in ana.collection.value!!) {
            val friend = row.copiesByPrinting.single().friends.single().friend
            ana.openFriend(friend, row.card)

            assertEquals(OpenFriend(friend.player), ana.navigation.value.screen)
            assertEquals(listOf(row.card.number), ana.friendCollection(friend.player).first().map { it.card.number })
            ana.goBack()
            assertEquals(Tab.Collection, ana.navigation.value.screen)
        }
    }

    @Test
    fun itWorksWithoutAConnection() = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, dani) = databases.zip(listOf("Ana", "Dani")) { database, name -> signedIn(database, name, server.device()) }
        makeFriends(ana, dani)
        share(ana, dani, "OP01-025" to 2)

        server.isReachable = false
        val reopened = mazzo(databases.first(), server = server.device())
        runCurrent()
        assertEquals(Browsing(), reopened.browsing.value)
        reopened.browse(withFriends)

        assertEquals(listOf("OP01-025 0/4, Dani 2"), rows(reopened))
        databases.forEach { it.close() }
    }

    @Test
    fun withoutFriendsItTurnsItselfOff() = groupTest { ana, (dani, leo, marta) ->
        own(ana, "OP01-016" to 1)
        share(ana, dani, "OP01-025" to 2)
        ana.browse(withFriends.copy(text = "op01"))
        listOf(leo, marta).forEach { friend -> ana.endFriendship(ana.friendList.value.first { it.name == friend.account.value!!.name }) }
        assertEquals(2, rows(ana).size)

        ana.endFriendship(ana.friendList.value.single())

        assertEquals(listOf("OP01-016 1/4"), rows(ana))
        assertEquals(Browsing(text = "op01"), ana.browsing.value)
    }

    /** Ana and her Friends Dani, Leo and Marta. */
    private fun groupTest(
        values: String? = null, test: suspend TestScope.(Mazzo, List<Mazzo>) -> Unit,
    ) = runTest {
        val clock = object : kotlin.time.Clock {
            override fun now() = kotlin.time.Instant.parse("2026-12-26T18:00:00Z")
        }
        val databases = List(4) { testDatabase() }
        val (ana, others) = databases.zip(listOf("Ana", "Dani", "Leo", "Marta")) { database, name ->
            signIn(mazzo(database, clock = clock, server = server.device(), downloadValues = { values ?: error("No connection") }), name)
        }.let { it.first() to it.drop(1) }
        others.forEach { makeFriends(ana, it) }
        ana.opened()
        runCurrent()
        test(ana, others)
        databases.forEach { it.close() }
    }

    private suspend fun TestScope.makeFriends(ana: Mazzo, other: Mazzo) {
        other.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(other.friends.value!!.code)
        runCurrent()
    }

    /** The [friend] adds Copies, which reach [ana]. */
    private suspend fun TestScope.share(ana: Mazzo, friend: Mazzo, vararg quantities: Pair<String, Int>) {
        own(friend, *quantities)
        friend.sync()
        ana.sync()
        runCurrent()
    }

    private fun TestScope.cards(mazzo: Mazzo): List<OwnedCard> {
        runCurrent()
        return mazzo.collection.value!!
    }

    private fun TestScope.numbers(mazzo: Mazzo) = cards(mazzo).map { it.card.number }

    private fun TestScope.rows(mazzo: Mazzo) = cards(mazzo).map { row ->
        (listOf("${row.card.number} ${row.total}") + row.friends.map { (friend, copies) -> "${friend.name} $copies" }).joinToString()
    }

    private fun TestScope.printings(mazzo: Mazzo) = cards(mazzo).flatMap { it.copiesByPrinting }.map { copies ->
        "${copies.printing.id} x${copies.quantity}" + (if (copies.isOnlyOfFriends) ", not hers" else "") + ": " +
            copies.friends.joinToString { "${it.friend.name} ${it.quantity}" + if (it.isKept) " Kept" else "" }
    }
}
