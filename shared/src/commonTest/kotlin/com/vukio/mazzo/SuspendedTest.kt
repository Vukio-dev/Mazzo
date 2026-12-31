package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What the maintainer does to a player, as they and their Friend see it, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class SuspendedTest {
    private val server = SimulatedServer()

    @Test
    fun aSuspendedPlayerKnowsWhyAlsoWithoutAConnectionUntilItIsLifted() = runTest {
        val database = testDatabase()
        val device = server.device()
        val luis = signedIn(database, "Luis", device)
        assertNull(luis.account.value!!.suspension)

        server.suspend("luis", "Insults")
        syncAll(luis)
        assertEquals("Insults", luis.account.value!!.suspension)
        assertFalse(luis.account.value!!.canHaveFriends)

        // Mazzo closes and opens.
        server.isReachable = false
        val again = mazzo(database, server = device)
        syncAll(again)
        assertEquals("Insults", again.account.value!!.suspension)

        server.isReachable = true
        server.suspend("luis", null)
        syncAll(again)
        assertNull(again.account.value!!.suspension)
        assertTrue(again.account.value!!.canHaveFriends)
        database.close()
    }

    @Test
    fun theirCollectionAndDecksGoOnSyncingAndTheyCanDeleteTheAccount() = friends { _, luis ->
        server.suspend("luis", "Insults")
        syncAll(luis)

        own(luis, "OP01-016" to 1)
        put(luis, create(luis, "Zoro"), "OP01-016" to 4)
        syncAll(luis)

        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), server.collection("luis"))
        assertEquals(listOf("Zoro: OP01-016 x4"), server.decks("luis"))
        assertTrue(luis.deleteAccount())
        assertNull(server.name("luis"))
    }

    @Test
    fun whatIsBetweenThemIsHiddenOnBothPhonesAndReturns() = friends { ana, luis ->
        record(ana, "OP01-025")
        syncAll(ana, luis)
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        syncAll(ana)
        ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
        record(ana, "OP01-025")
        syncAll(ana, luis)
        val before = listOf(ana, luis).map { history(it) }
        assertEquals(listOf("Accepted AskedByPlayer", "Pending null"), before[0])
        val codes = listOf(ana, luis).map { it.friends.value!!.code }
        ana.openFriend(ana.friendList.value.single())

        server.suspend("luis", "Insults")
        syncAll(ana, luis)

        for ((phone, code) in listOf(ana, luis).zip(codes.reversed())) {
            assertEquals(emptyList(), phone.friendList.value)
            assertEquals(emptyList(), phone.friends.value!!.friends)
            assertEquals(listOf("Accepted null"), history(phone))
            assertFalse(phone.trades.value!!.single().canBeUndone)
            assertEquals(FriendNews(), phone.friendNews.value)
            assertEquals(FoundPlayer.Nobody, phone.findPlayer(code))
            assertEquals(RequestResult.Nobody, phone.requestFriend(code))
        }
        assertFalse(ana.navigation.value.isOpen(OpenFriend("luis")))
        // Friends are told nothing.
        assertNull(ana.account.value!!.suspension)

        server.suspend("luis", null)
        syncAll(ana, luis)

        assertEquals(before, listOf(ana, luis).map { history(it) })
        assertEquals(listOf("Luis"), ana.friendList.value.map { it.name })
        assertEquals(listOf("OP01-025"), ana.friendCollection("luis").first().map { it.card.number })
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single { it.waitsForPlayer }))
    }

    @Test
    fun aCommunityHidesASuspendedMemberAndIsHiddenFromThem() = friends { ana, luis ->
        ana.createCommunity("Shop")
        runCurrent()
        luis.askToJoin(ana.communities.value!!.communities.single().code)
        syncAll(ana)
        val shop = ana.communities.value!!.communities.single()
        ana.answerJoinRequest(shop, shop.requests.single(), isAccepting = true)
        syncAll(ana, luis)
        luis.open(OpenCommunity(shop.id))
        fun members(mazzo: Mazzo) = mazzo.communities.value!!.communities.map { community -> community.members.map { it.name } }
        val both = listOf(listOf("Ana", "Luis"))
        assertEquals(both, members(luis))

        server.suspend("luis", "Insults")
        syncAll(ana, luis)
        assertEquals(listOf(listOf("Ana")), members(ana))
        assertEquals(emptyList(), members(luis))
        assertFalse(luis.navigation.value.isOpen(OpenCommunity(shop.id)))
        // They are still in it.
        assertEquals(emptyList(), luis.communityNews.value)

        server.suspend("luis", null)
        syncAll(ana, luis)
        for (phone in listOf(ana, luis)) assertEquals(both, members(phone))
        assertEquals(emptyList(), luis.communityNews.value)
    }

    @Test
    fun aTradeRecordedOfflineWithASuspendedPlayerIsRejected() = friends { ana, _ ->
        server.isReachable = false
        record(ana, "OP01-025")
        server.isReachable = true
        server.suspend("luis", "Insults")
        syncAll(ana)

        assertEquals("Luis", ana.rejection.value!!.friendName)
        assertEquals(emptyList(), history(ana))
    }

    @Test
    fun aFriendLinkWaitsUntilTheSuspensionIsLifted() = friends { ana, luis ->
        server.suspend("luis", "Insults")
        syncAll(luis)

        luis.handle(Opening.Link(FRIEND_LINK_START + ana.friends.value!!.code))
        runCurrent()
        assertTrue(luis.link.value!!.isWaiting)

        server.suspend("luis", null)
        syncAll(luis)
        assertFalse(luis.link.value!!.isWaiting)
    }

    @Test
    fun aPlayerWhoseNameWasRemovedHasToChooseAnotherBeforeFriendsAndTrades() = friends { ana, luis ->
        luis.openFriend(luis.friendList.value.single())
        record(ana, "OP01-025")
        server.removeName("luis")
        syncAll(ana, luis)

        assertNull(luis.account.value!!.name)
        assertTrue(luis.account.value!!.isNameRemoved)
        assertFalse(luis.navigation.value.isOpen(OpenFriend("ana")))
        // Their Friends are still in the Decks and the Collection, from where these lead to choosing a name.
        for (action in listOf<() -> Unit>({ luis.openFriend(luis.friendList.value.single()) }, { luis.startTrade(luis.friendList.value.single()) })) {
            luis.selectTab(Tab.Decks)
            action()
            runCurrent()
            assertEquals(Tab.Friends, luis.navigation.value.screen)
            assertNull(luis.tradeDraft.value)
        }
        // Without one, which the screens say.
        assertEquals(listOf(""), ana.friendList.value.map { it.name })
        assertEquals(listOf(""), ana.trades.value!!.map { it.friendName })

        assertEquals(NameResult.Done, luis.changeName("Luisa"))
        syncAll(ana, luis)

        assertFalse(luis.account.value!!.isNameRemoved)
        luis.openFriend(luis.friendList.value.single())
        assertTrue(luis.navigation.value.isOpen(OpenFriend("ana")))
        assertEquals(listOf("Luisa"), ana.friendList.value.map { it.name })
        assertEquals(listOf("Luisa"), ana.trades.value!!.map { it.friendName })
    }

    @Test
    fun aRemovedNameAlsoLeavesTheHistoryOfAFormerFriend() = friends { ana, luis ->
        record(ana, "OP01-025")
        syncAll(ana, luis)
        luis.acceptTrade(luis.trades.value!!.single())
        ana.endFriendship(ana.friendList.value.single())
        syncAll(ana)
        assertEquals(listOf("Luis"), ana.trades.value!!.map { it.friendName })

        server.removeName("luis")
        syncAll(ana)

        assertEquals(listOf(""), ana.trades.value!!.map { it.friendName })
    }

    /** Ana has 3 Copies of OP01-016 and Luis 2 of OP01-025. */
    private fun friends(test: suspend TestScope.(ana: Mazzo, luis: Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device()) }
        own(ana, "OP01-016" to 3)
        own(luis, "OP01-025" to 2)
        ana.requestFriend(luis.friends.value!!.code)
        luis.requestFriend(ana.friends.value!!.code)
        syncAll(ana, luis)
        test(ana, luis)
        databases.forEach { it.close() }
    }

    private suspend fun TestScope.syncAll(vararg phones: Mazzo) = repeat(2) {
        phones.forEach { it.sync() }
        runCurrent()
    }

    /** With the only Friend, who gives a Copy of that Card. */
    private suspend fun TestScope.record(mazzo: Mazzo, card: String) {
        mazzo.startTrade(mazzo.friendList.value.single(), mazzo.search(card).first().printing)
        runCurrent()
        mazzo.recordTrade()
        runCurrent()
    }

    private fun TestScope.history(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.trades.value!!.map { "${it.state} ${it.undo}" }.sorted()
    }
}
