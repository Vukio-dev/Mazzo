package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Looking at the Collection of a Friend, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendCollectionTest {
    private val server = SimulatedServer()
    private var now = Instant.parse("2026-12-23T12:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }

    @Test
    fun aNewFriendsWholeCollectionArrivesWithHowManyThePlayerHas() = friendTest { ana, luis ->
        own(luis, "OP01-016" to 1, "OP01-016_p1" to 2, "OP01-025" to 1)
        own(ana, "OP01-016" to 1)
        luis.sync()

        makeFriends(ana, luis)

        assertEquals(listOf("OP01-016 3/4, you 1", "OP01-025 1/4, you 0"), rows(ana))
        assertEquals(listOf("OP01-016 x1", "OP01-016_p1 x2"), printings(ana, "OP01-016"))
        // Which changes nothing of her own.
        assertEquals(listOf("OP01-016 1/4"), ana.collection.value!!.map { "${it.card.number} ${it.total}" })
    }

    @Test
    fun eachSyncBringsWhatChangedAndTheName() = friendTest { ana, luis ->
        own(luis, "OP01-016" to 1, "OP01-025" to 1)
        luis.sync()
        makeFriends(ana, luis)

        luis.removeOne(luis.collection.value!!.first().copiesByPrinting.single())
        own(luis, "OP02-024" to 2)
        luis.changeName("Lucho")
        luis.sync()
        assertEquals(listOf("OP01-016 1/4, you 0", "OP01-025 1/4, you 0"), rows(ana))

        now += 1.days
        ana.sync()

        assertEquals(listOf("OP01-025 1/4, you 0", "OP02-024 2/4, you 0"), rows(ana))
        assertEquals("Lucho on 2026-12-24", friend(ana))
    }

    @Test
    fun withoutAConnectionItIsThereAsLastDownloaded() = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device(), clock) }
        own(luis, "OP01-016" to 3)
        luis.sync()
        makeFriends(ana, luis)

        server.isReachable = false
        now += 5.days
        val reopened = mazzo(databases.first(), clock = clock, server = server.device())
        reopened.sync()

        assertEquals("Luis on 2026-12-23", friend(reopened))
        assertEquals(listOf("OP01-016 3/4, you 0"), rows(reopened))
        databases.forEach { it.close() }
    }

    @Test
    fun itGoesByTheValueOfWhatTheFriendHas() = runTest {
        val databases = List(2) { testDatabase() }
        val values = """{"day": "2026-12-23", "printings": {"OP01-016": 100, "OP01-016_p1": 3000, "OP01-025": 500}, "cards": {}}"""
        val ana = signedIn(databases[0], "Ana", server.device(), clock) { values }
        val luis = signedIn(databases[1], "Luis", server.device(), clock)
        // Her own alternate art says nothing about his Nami.
        own(ana, "OP01-016_p1" to 1)
        own(luis, "OP01-016" to 1, "OP01-025" to 1, "OP01-075" to 1)
        luis.sync()
        makeFriends(ana, luis)
        ana.opened()

        suspend fun ordered(order: Order): List<String> {
            ana.browseFriend(Browsing(order = order))
            return cards(ana).map { it.card.number }
        }

        assertEquals(listOf("OP01-025", "OP01-016", "OP01-075"), ordered(Order.MostValuable))
        assertEquals(listOf("OP01-016", "OP01-025", "OP01-075"), ordered(Order.LeastValuable))
        databases.forEach { it.close() }
    }

    @Test
    fun youStillNeedShowsTheCardsThatThePlayerIsShortOfAPlaysetOf() = friendTest { ana, luis ->
        // Without a Playset nothing is ever needed.
        own(luis, "OP01-001" to 1, "OP01-016" to 4, "OP01-025" to 1, "OP01-075" to 9, "OP02-024" to 5)
        own(ana, "OP01-001" to 1, "OP01-016" to 3, "OP01-025" to 4)
        luis.sync()
        makeFriends(ana, luis)
        ana.openFriend(ana.friendList.value.single())

        ana.browseFriend(Browsing(playset = PlaysetFilter.Incomplete))
        assertEquals(listOf("OP01-016 4/4, you 3", "OP02-024 5/4, you 0"), rows(ana))
        assertEquals(listOf(2), ana.neededFromFriends.first().values.toList())

        ana.browseFriend(Browsing(playset = PlaysetFilter.Incomplete, text = "nami"))
        assertEquals(listOf("OP01-016 4/4, you 3"), rows(ana))
        assertEquals(listOf("OP02", "OP01"), ana.friendFilters(ana.friendList.value.single().player).first().sets())
        // Her own Collection is looked at apart.
        assertEquals(Browsing(), ana.browsing.value)

        // As with anything opened again.
        ana.openFriend(ana.friendList.value.single())
        assertEquals(5, rows(ana).size)
    }

    @Test
    fun aPrintingThatThisPhoneDoesNotKnowYetShowsItsNumber() = friendTest { ana, luis ->
        val newer = parseCatalogue(testCatalogue).withStandIns(setOf(PrintingId("en", "OP99-001_p1")))
        luis.addPrinting(newer.ownedCards(listOf(OwnedPrinting("en", "OP99-001_p1", 1))).single().copiesByPrinting.single().printing)
        runCurrent()
        luis.sync()

        makeFriends(ana, luis)

        assertEquals(listOf("OP99-001 1, you 0"), rows(ana))
    }

    @Test
    fun aMalformedPrintingOfAFriendIsLeftOut() = friendTest { ana, luis ->
        own(luis, "OP01-016" to 1)
        luis.sync()
        // As a changed app could send it.
        val malformed = listOf("XYZ", "", "_-1", "YOU ARE-an idiot", "OP01-001\u202E", "OP99-001_p1\n").map { PendingChange("change $it", "en", it, 1) }
        server.device().also { it.signIn(GoogleToken("luis", "")) }.sync("luis", malformed, emptyList(), emptyList(), emptyList(), since = 0, isJoining = false)

        makeFriends(ana, luis)

        assertEquals(listOf("OP01-016 1/4, you 0"), rows(ana))
    }

    @Test
    fun signingOutRemovesItAndClosesIt() = friendTest { ana, luis ->
        makeFriends(ana, luis)
        ana.selectTab(Tab.Friends)
        ana.openFriend(ana.friendList.value.single())

        ana.signOut()
        runCurrent()

        assertEquals(emptyList(), ana.friendList.value)
        assertEquals(Tab.Friends, ana.navigation.value.screen)
    }

    @Test
    fun endingAFriendshipRemovesTheCollectionFromEachPhoneAtItsNextSync() = friendTest { ana, luis ->
        own(luis, "OP01-016" to 1)
        own(ana, "OP01-025" to 1)
        listOf(ana, luis).forEach { it.sync() }
        makeFriends(ana, luis)
        luis.sync()
        runCurrent()
        listOf(ana, luis).forEach {
            it.selectTab(Tab.Friends)
            it.openFriend(it.friendList.value.single())
        }
        val (anaId, luisId) = listOf(luis, ana).map { it.friendList.value.single().player }

        assertTrue(ana.endFriendship(ana.friendList.value.single()))
        ana.changeName("Anita")
        runCurrent()

        assertEquals(emptyList(), ana.friendList.value)
        assertEquals(emptyList(), ana.friendCollection(luisId).first())
        assertEquals(Tab.Friends, ana.navigation.value.screen)
        // Luis has not synced yet, and keeps the name he last saw.
        assertEquals("Ana on 2026-12-23", friend(luis))
        assertEquals(listOf("OP01-025 1/4, you 0"), rows(luis))

        luis.sync()
        runCurrent()

        assertEquals(emptyList(), luis.friendList.value)
        assertEquals(emptyList(), luis.friendCollection(anaId).first())
        assertEquals(Tab.Friends, luis.navigation.value.screen)
        // Each one still has their own.
        assertEquals(listOf("OP01-016"), luis.collection.value!!.map { it.card.number })
    }

    @Test
    fun becomingFriendsAgainTakesANewRequestAndBringsTheWholeCollection() = friendTest { ana, luis ->
        own(luis, "OP01-016" to 1)
        luis.sync()
        makeFriends(ana, luis)
        ana.endFriendship(ana.friendList.value.single())
        runCurrent()

        luis.requestFriend(ana.friends.value!!.code)
        ana.refreshFriends()
        runCurrent()
        assertEquals(emptyList(), ana.friendList.value)

        ana.acceptRequest(ana.friends.value!!.received.single())
        assertEquals(listOf("OP01-016 1/4, you 0"), rows(ana))
    }

    @Test
    fun aFriendshipDoesNotEndWithoutAConnection() = friendTest { ana, luis ->
        own(luis, "OP01-016" to 1)
        luis.sync()
        makeFriends(ana, luis)

        server.isReachable = false
        assertFalse(ana.endFriendship(ana.friendList.value.single()))
        assertEquals(listOf("OP01-016 1/4, you 0"), rows(ana))

        // Nor later by itself.
        server.isReachable = true
        listOf(ana, luis).forEach { it.sync() }
        assertEquals("Luis on 2026-12-23", friend(ana))
        assertEquals("Ana on 2026-12-23", friend(luis))
    }

    private fun friendTest(test: suspend TestScope.(Mazzo, Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device(), clock) }
        test(ana, luis)
        databases.forEach { it.close() }
    }

    private suspend fun TestScope.makeFriends(ana: Mazzo, luis: Mazzo) {
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        runCurrent()
    }

    /** The only Friend, as `Luis on 2026-12-23`. */
    private fun TestScope.friend(mazzo: Mazzo): String {
        runCurrent()
        return mazzo.friendList.value.single().let { "${it.name} on ${Instant.fromEpochMilliseconds(it.updated).toString().take(10)}" }
    }

    /** What the only Friend has. */
    private suspend fun TestScope.cards(mazzo: Mazzo): List<OwnedCard> {
        runCurrent()
        return mazzo.friendCollection(mazzo.friendList.value.single().player).first()
    }

    private suspend fun TestScope.rows(mazzo: Mazzo) = cards(mazzo).map { "${it.card.number} ${it.total}, you ${it.playerCopies}" }

    private suspend fun TestScope.printings(mazzo: Mazzo, number: String) =
        cards(mazzo).single { it.card.number == number }.copiesByPrinting.map { "${it.printing.id} x${it.quantity}" }
}
