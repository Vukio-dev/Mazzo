package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The Tournament Decks that the player is closest to, at the app seam, with a small Catalogue and a controlled clock. */
@OptIn(ExperimentalCoroutinesApi::class)
class TournamentDecksTest {
    private var now = Instant.parse("2026-12-23T12:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }
    private val server = SimulatedServer()

    /** What is published, or null if nothing is yet. */
    private var file: String? = null
    private var isReachable = true
    private var downloads = 0

    private fun card(number: String, limit: Int? = 4, type: String = "Character", colour: String = "Red") =
        """{"number": "$number", "name": "Name of $number", "category": "$type", "colors": ["$colour"], "cost": 1, "copyLimit": $limit}"""

    private fun printing(number: String, block: Int = 3) =
        """{"language": "en", "id": "$number", "card": "$number", "product": "", "rarity": "", "block": $block, "picture": "", "retired": false}"""

    private val catalogue = """{
        "cards": [${
        listOf(
            card("L-01", 1, "Leader"), card("L-02", 1, "Leader"), card("L-03", 1, "Leader", colour = """Red", "Blue"""),
            card("A-01"), card("A-02"), card("A-03"), card("OLD-1"), card("BLUE-1", colour = "Blue"),
            card("FREE-1", null), card("SOON-1"),
        ).joinToString()
    }],
        "printings": [${
        (listOf("L-01", "L-02", "L-03", "A-01", "A-02", "A-03", "BLUE-1", "FREE-1").map { printing(it) } +
            printing("OLD-1", block = 1) + printing("SOON-1", block = 4)).joinToString()
    }],
        "rules": {"standardBlocks": [{"from": "2026-04-01", "blocks": [2, 3]}, {"from": "2027-04-01", "blocks": [3, 4]}]}
    }"""

    /** A list whose Main is completed up to 50 with FREE-1. */
    private fun list(leader: String, event: String, vararg cards: Pair<String, Int>, date: String = "2026-12-20", size: Int = 50): String {
        val main = cards.toMap() + ("FREE-1" to size - cards.sumOf { it.second })
        return """{"leader": "$leader", "cards": {${main.entries.joinToString { (number, copies) -> "\"$number\": $copies" }}},
            "event": "$event", "placing": "1st", "date": "$date"}"""
    }

    private fun publish(vararg lists: String) {
        file = """{"source": {"name": "A Site", "link": "https://example.com"}, "decks": [${lists.joinToString()}]}"""
    }

    private fun TestScope.phone(database: MazzoDatabase) =
        mazzo(database, parseCatalogue(catalogue), clock, server.device(), downloadTournamentDecks = {
            downloads++
            check(isReachable) { "No connection" }
            file
        })

    private fun tournamentTest(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        test(phone(database))
        database.close()
    }

    /** What the screen shows once it is open and has finished downloading. */
    private suspend fun TestScope.shown(mazzo: Mazzo): TournamentDecks {
        // The last value stays from when nobody looked.
        val watching = launch { mazzo.tournamentDecks.collect {} }
        runCurrent()
        return mazzo.tournamentDecks.value.also { watching.cancel() }
    }

    private suspend fun TestScope.opened(mazzo: Mazzo): TournamentDecks {
        mazzo.openTournamentDecks()
        return shown(mazzo)
    }

    private suspend fun TestScope.leaders(mazzo: Mazzo) = assertIs<TournamentDecks.Ready>(opened(mazzo)).leaders

    private fun TournamentResult.asText() = "${deck.event}: $lacking = $fromFriends + $toBuy"

    @Test
    fun eachLeaderHasItsClosestListAndTheOneLackingTheFewestGoesFirst() = tournamentTest { mazzo ->
        own(mazzo, "L-02" to 1, "A-01" to 4, "FREE-1" to 40)
        publish(
            list("L-01", "Far", "A-02" to 4, "A-03" to 4),
            list("L-02", "Closest", "A-01" to 4, "A-02" to 4),
            list("L-01", "Near", "A-01" to 4),
            list("L-01", "Nearer but older", "A-01" to 4, "A-02" to 1, date = "2026-11-02"),
        )

        assertEquals(
            listOf(
                listOf("Closest: 6 = 0 + 6"),
                // Near lacks its Leader and 6 FREE-1, and the older one a Card in place of one of them.
                listOf("Near: 7 = 0 + 7", "Nearer but older: 7 = 0 + 7", "Far: 11 = 0 + 11"),
            ),
            leaders(mazzo).map { all -> all.map { it.asText() } },
        )
        val best = leaders(mazzo).first().first()
        assertEquals("Name of L-02", best.leader.name)
        assertEquals("L-02", best.picture?.printing?.id)
        assertEquals("1st", best.deck.placing)
        assertEquals("2026-12-20", best.deck.date)
    }

    @Test
    fun friendsCoverWhatTheyHaveAndTiesGoToTheFewestToBuy() = runTest {
        val databases = List(3) { testDatabase() }
        val eva = signIn(phone(databases[0]), "Eva")
        val friends = listOf("Ana", "Luis").mapIndexed { i, name -> signIn(phone(databases[i + 1]), name) }
        for (friend in friends) {
            friend.requestFriend(eva.friends.value!!.code)
            eva.requestFriend(friend.friends.value!!.code)
            runCurrent()
            own(friend, "A-01" to 3)
            friend.sync()
        }
        own(eva, "L-01" to 1, "L-02" to 1, "FREE-1" to 50)
        eva.sync()
        publish(list("L-01", "To buy", "A-02" to 4), list("L-02", "From Friends", "A-01" to 4))

        assertEquals(listOf("From Friends: 4 = 4 + 0", "To buy: 4 = 0 + 4"), leaders(eva).map { it.single().asText() })
        // The whole list says the same, row by row.
        val row = eva.tournamentDeck(leaders(eva).first().single().deck).first().main.first()
        assertEquals("A-01: 0 owned, 4 from Friends, 0 to buy", row.asText())

        // What Ana keeps does not count, and nothing says why.
        friends.first().keep(setOf(PrintingId("en", "A-01")), isKept = true)
        friends.first().sync()
        eva.sync()
        val lists = leaders(eva)
        assertEquals(listOf("From Friends: 4 = 3 + 1", "To buy: 4 = 0 + 4"), lists.map { it.single().asText() })
        assertEquals("A-01: 0 owned, 3 from Friends, 1 to buy", eva.tournamentDeck(lists.first().single().deck).first().main.first().asText())
        databases.forEach { it.close() }
    }

    private fun DeckCard.asText() = "${card.number}: $owned owned, ${asked.sumOf { it.quantity }} from Friends, $toBuy to buy"

    private suspend fun TestScope.ready(mazzo: Mazzo) = assertIs<TournamentDecks.Ready>(shown(mazzo))

    private suspend fun TestScope.browse(mazzo: Mazzo, browsing: TournamentBrowsing): List<List<String>> {
        mazzo.browseTournamentDecks(browsing)
        return ready(mazzo).leaders.map { all -> all.map { it.deck.event } }
    }

    @Test
    fun theCostIsThatOfWhatIsLeftToBuyAfterFriends() = runTest {
        val databases = List(2) { testDatabase() }
        val (eva, ana) = listOf("Eva", "Ana").mapIndexed { i, name -> signIn(phone(databases[i]), name) }
        ana.requestFriend(eva.friends.value!!.code)
        eva.requestFriend(ana.friends.value!!.code)
        runCurrent()
        own(ana, "A-01" to 3)
        ana.sync()
        own(eva, "L-01" to 1, "FREE-1" to 42)
        eva.sync()
        server.prices = mapOf("A-01" to 100, "FREE-1" to 7, "L-01" to 5000)
        publish(list("L-01", "Cup", "A-01" to 4, "A-02" to 4), list("L-01", "Older", "A-02" to 4, "A-03" to 4, date = "2026-11-02"))

        val (cup, older) = leaders(eva).single()

        // An A-01 at 1 euro, and the four A-02 have no price.
        assertEquals("Cup: 8 = 3 + 5", cup.asText())
        assertEquals(BuyTotal(100, cardsWithoutPrice = 1), cup.cost)
        assertEquals(null, older.cost)
        // The whole list says the same.
        assertEquals(cup.cost, eva.tournamentDeck(cup.deck).first().buyTotal(ready(eva).prices))
        databases.forEach { it.close() }
    }

    @Test
    fun cardsOnTheWayAreLackedButNeitherAskedForNorBoughtNorInTheCost() = runTest {
        val databases = List(2) { testDatabase() }
        val (eva, ana) = listOf("Eva", "Ana").mapIndexed { i, name -> signIn(phone(databases[i]), name) }
        ana.requestFriend(eva.friends.value!!.code)
        eva.requestFriend(ana.friends.value!!.code)
        runCurrent()
        own(ana, "A-01" to 3)
        ana.sync()
        own(eva, "L-01" to 1, "FREE-1" to 42)
        sendOnTheWay(eva, "A-01" to 2, "A-02" to 4)
        eva.sync()
        server.prices = mapOf("A-01" to 100, "A-02" to 200, "FREE-1" to 7, "L-01" to 5000)
        publish(list("L-01", "Cup", "A-01" to 4, "A-02" to 4))

        val cup = leaders(eva).single().single()

        assertEquals(listOf(8, 6, 2, 0), listOf(cup.lacking, cup.onTheWay, cup.fromFriends, cup.toBuy))
        assertEquals(null, cup.cost)
        val list = eva.tournamentDeck(cup.deck).first()
        assertEquals(listOf(8, 6, 0), listOf(list.missing, list.copiesOnTheWay, list.copiesToBuy))
        databases.forEach { it.close() }
    }

    @Test
    fun pricesAreAskedForEveryCardWhateverThePlayerHas() = tournamentTest { mazzo ->
        own(mazzo, "L-01" to 1, "A-01" to 4)
        publish(list("L-01", "Cup", "A-01" to 4), list("L-02", "Not Legal", "OLD-1" to 1))

        opened(mazzo)

        assertEquals(listOf(setOf("L-01", "L-02", "A-01", "OLD-1", "FREE-1")), server.pricesAsked)
    }

    @Test
    fun tiesGoToTheCheapest() = tournamentTest { mazzo ->
        own(mazzo, "FREE-1" to 50)
        server.prices = mapOf("L-01" to 10, "L-02" to 10, "L-03" to 10, "A-01" to 300, "A-02" to 200)
        publish(
            list("L-01", "Dear", "A-01" to 4),
            list("L-02", "Unknown", "A-03" to 4, date = "2026-12-21"),
            list("L-03", "Cheap", "A-02" to 4, date = "2026-11-02"),
        )

        // Unknown only counts its Leader.
        assertEquals(listOf("Unknown", "Cheap", "Dear"), leaders(mazzo).map { it.single().deck.event })
    }

    @Test
    fun theChosenOrderDecidesTheBestListOfEachLeader() = tournamentTest { mazzo ->
        own(mazzo, "L-01" to 1, "L-02" to 1, "FREE-1" to 48)
        server.prices = mapOf("A-01" to 1000, "A-02" to 50)
        publish(
            // At 20 euros, 2 euros, 10 euros with a FREE-1 that has no price, and unknown.
            list("L-01", "Two dear", "A-01" to 2),
            list("L-01", "Four cheap", "A-02" to 4),
            list("L-02", "One dear", "A-01" to 1),
            list("L-02", "No price", "A-03" to 3),
        )

        assertEquals(
            listOf(listOf("One dear", "No price"), listOf("Two dear", "Four cheap")),
            leaders(mazzo).map { all -> all.map { it.deck.event } },
        )
        assertEquals(TournamentOrder.FewestLacking, ready(mazzo).order)
        assertEquals(
            listOf(listOf("Four cheap", "Two dear"), listOf("One dear", "No price")),
            browse(mazzo, TournamentBrowsing(order = TournamentOrder.Cheapest)),
        )
    }

    @Test
    fun theCheapestLeavesThoseWithACardWithoutAPriceForTheEnd() = tournamentTest { mazzo ->
        own(mazzo, "L-01" to 1, "L-02" to 1, "L-03" to 1, "FREE-1" to 50)
        server.prices = mapOf("A-01" to 500, "A-02" to 10)
        publish(
            // A-03 has no price, so these only count their A-02.
            list("L-01", "Two without a price", "A-02" to 2, "A-03" to 4),
            list("L-02", "One without a price", "A-02" to 1, "A-03" to 4),
            list("L-03", "Complete", "A-01" to 4),
        )
        opened(mazzo)

        assertEquals(
            listOf(listOf("Complete"), listOf("One without a price"), listOf("Two without a price")),
            browse(mazzo, TournamentBrowsing(order = TournamentOrder.Cheapest)),
        )
    }

    @Test
    fun aLeaderWithTwoColoursIsUnderEither() = tournamentTest { mazzo ->
        publish(list("L-01", "Red"), list("L-03", "Red and blue", date = "2026-11-02"))
        opened(mazzo)

        assertEquals(listOf(listOf("Red"), listOf("Red and blue")), browse(mazzo, TournamentBrowsing(setOf("Red"))))
        assertEquals(listOf(listOf("Red and blue")), browse(mazzo, TournamentBrowsing(setOf("Blue"))))
        assertEquals(listOf(listOf("Red"), listOf("Red and blue")), browse(mazzo, TournamentBrowsing(setOf("Blue", "Red"))))
        // The filter stays there to be taken off.
        assertEquals(emptyList(), browse(mazzo, TournamentBrowsing(setOf("Green"))))
        assertEquals(false, ready(mazzo).isFar)

        mazzo.goBack()
        assertEquals(2, leaders(mazzo).size)
    }

    @Test
    fun withoutPricesThereAreNoCostsNorOrderByCost() = tournamentTest { mazzo ->
        publish(list("L-01", "Cup", "A-01" to 4))
        opened(mazzo)
        browse(mazzo, TournamentBrowsing(order = TournamentOrder.Cheapest))

        val decks = ready(mazzo)
        assertEquals(emptyMap(), decks.prices)
        assertEquals(TournamentOrder.FewestLacking, decks.order)
        assertEquals(null, decks.leaders.single().single().cost)
    }

    @Test
    fun theListsAreThereWhenThePricesDoNotArrive() = tournamentTest { mazzo ->
        server.prices = mapOf("A-01" to 100)
        server.isReachable = false
        publish(list("L-01", "Cup", "A-01" to 4))

        assertEquals(emptyMap(), assertIs<TournamentDecks.Ready>(opened(mazzo)).prices)
    }

    @Test
    fun anEmptyCollectionStartsByTheCheapest() = tournamentTest { mazzo ->
        server.prices = mapOf("A-01" to 1000, "A-02" to 1, "FREE-1" to 1)
        publish(list("L-01", "Dear", "A-01" to 4), list("L-02", "Cheap", "A-02" to 4, date = "2026-11-02"))

        val decks = assertIs<TournamentDecks.Ready>(opened(mazzo))
        assertEquals(true, decks.isCollectionEmpty)
        assertEquals(TournamentOrder.Cheapest, decks.order)
        assertEquals(listOf("Cheap", "Dear"), decks.leaders.map { it.single().deck.event })
        browse(mazzo, TournamentBrowsing(order = TournamentOrder.FewestLacking))
        assertEquals(TournamentOrder.FewestLacking, ready(mazzo).order)

        own(mazzo, "A-01" to 1)
        assertEquals(false, assertIs<TournamentDecks.Ready>(opened(mazzo)).isCollectionEmpty)
        assertEquals(TournamentOrder.FewestLacking, ready(mazzo).order)
    }

    @Test
    fun onlyCompleteListsLegalInStandardTodayAreThere() = tournamentTest { mazzo ->
        publish(
            list("L-01", "Legal", "A-01" to 4),
            list("L-01", "Rotated out", "OLD-1" to 1),
            list("L-01", "Not in yet", "SOON-1" to 1),
            list("L-01", "Another colour", "BLUE-1" to 1),
            list("L-01", "Five of a Card", "A-01" to 5),
            list("L-01", "Unknown Card", "NEW-1" to 1),
            list("NEW-2", "Unknown Leader"),
            list("A-01", "No Leader"),
            list("L-01", "Another Leader in Main", "L-02" to 1),
            list("L-01", "49 cards", size = 49),
        )
        assertEquals(listOf("Legal"), leaders(mazzo).flatten().map { it.deck.event })

        now = Instant.parse("2027-04-01T12:00:00Z")
        mazzo.opened()
        assertEquals(setOf("Legal", "Not in yet"), leaders(mazzo).flatten().map { it.deck.event }.toSet())
    }

    @Test
    fun theWholeListMarksWhatThePlayerHasAndWhatIsToBuy() = tournamentTest { mazzo ->
        own(mazzo, "L-01" to 1, "A-01" to 3)
        publish(list("L-01", "Treasure Cup", "A-01" to 4))

        val whole = mazzo.tournamentDeck(leaders(mazzo).single().single().deck).first()

        assertEquals(
            listOf("L-01: 1 owned, 0 from Friends, 0 to buy", "A-01: 3 owned, 0 from Friends, 1 to buy", "FREE-1: 0 owned, 0 from Friends, 46 to buy"),
            (whole.leaderRows + whole.main).map { it.asText() },
        )
        assertEquals("Name of L-01", whole.name)
        assertEquals("50/50", whole.counter)
        assertEquals(emptyList(), decks(mazzo))
    }

    @Test
    fun savingOneOpensAnOrdinaryStandardDeckEachTime() = tournamentTest { mazzo ->
        mazzo.selectTab(Tab.Decks)
        publish(list("L-01", "Treasure Cup", "A-01" to 4))
        val list = leaders(mazzo).single().single().deck
        mazzo.saveTournamentDeck(list, " ")
        assertEquals(emptyList(), decks(mazzo))

        mazzo.saveTournamentDeck(list, " Zoro ")

        val deck = decks(mazzo).single()
        assertEquals(OpenDeck(deck.id), mazzo.navigation.value.screen)
        assertEquals("Zoro", deck.name)
        assertEquals(Format.Standard, deck.format)
        assertEquals("1xL-01\n4xA-01\n" + "9xFREE-1\n".repeat(5) + "1xFREE-1", deck.list)
        mazzo.saveTournamentDeck(list, "Again")
        assertEquals(listOf("Again", "Zoro"), decks(mazzo).map { it.name }.sorted())
    }

    @Test
    fun theCreditComesInTheFile() = tournamentTest { mazzo ->
        publish(list("L-01", "Treasure Cup"))

        assertEquals(TournamentSource("A Site", "https://example.com"), assertIs<TournamentDecks.Ready>(opened(mazzo)).source)
    }

    @Test
    fun moreThan25LackingIsNotClose() = tournamentTest { mazzo ->
        publish(list("L-01", "Treasure Cup"), list("L-02", "Farther", "A-01" to 4))
        own(mazzo, "FREE-1" to 25)
        // 25 in Main and the Leader.
        assertEquals(true, assertIs<TournamentDecks.Ready>(opened(mazzo)).isFar)

        own(mazzo, "FREE-1" to 1)
        assertEquals(false, assertIs<TournamentDecks.Ready>(shown(mazzo)).isFar)
    }

    @Test
    fun withoutAConnectionThePlayerCanRetryAndNothingStaysFromBefore() = tournamentTest { mazzo ->
        publish(list("L-01", "Treasure Cup"))
        assertEquals(0, downloads)
        assertIs<TournamentDecks.Ready>(opened(mazzo))
        mazzo.goBack()

        isReachable = false
        assertEquals(TournamentDecks.Unreachable, opened(mazzo))

        isReachable = true
        mazzo.downloadTournamentDecksAgain()
        assertIs<TournamentDecks.Ready>(shown(mazzo))
        assertEquals(3, downloads)
    }

    @Test
    fun aFileThatCannotBeReadIsLikeNoConnection() = tournamentTest { mazzo ->
        for (malformed in listOf("<html>", "{}", """{"source": {"name": "", "link": ""}, "decks": [${list("L-01", "", date = "yesterday")}]}""")) {
            file = malformed
            assertEquals(TournamentDecks.Unreachable, opened(mazzo), malformed)
        }
    }

    @Test
    fun withoutListsItSaysSo() = tournamentTest { mazzo ->
        // Before the first file is published.
        assertEquals(TournamentDecks.None, opened(mazzo))
        publish()
        assertEquals(TournamentDecks.None, opened(mazzo))
        publish(list("L-01", "Not Legal", "OLD-1" to 1))
        assertEquals(TournamentDecks.None, opened(mazzo))
    }

    @Test
    fun whileDownloadingItIsLoading() = runTest {
        val database = testDatabase()
        val answer = CompletableDeferred<String?>()
        val mazzo = mazzo(database, parseCatalogue(catalogue), clock, downloadTournamentDecks = { answer.await() })

        assertEquals(TournamentDecks.Loading, opened(mazzo))
        answer.complete(null)
        assertEquals(TournamentDecks.None, shown(mazzo))
        database.close()
    }
}
