package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What a player notices from their Friends when they open the app, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendNewsTest {
    private val server = SimulatedServer()

    @Test
    fun aRequestCountsUntilItIsAnsweredAndIsNewUntilItIsSeen() = newsTest { ana, luis ->
        ana.requestFriend(luis.friends.value!!.code)

        open(luis)
        assertEquals(FriendNews(requests = 1, newRequests = 1), news(luis))
        assertTrue(news(luis).hasUnseen)
        // The one who asks has nothing to see.
        open(ana)
        assertEquals(FriendNews(), news(ana))

        luis.seeRequests()
        open(luis)
        assertEquals(FriendNews(requests = 1), news(luis))
        assertFalse(news(luis).hasUnseen)

        luis.acceptRequest(luis.friends.value!!.received.single())
        open(luis)
        assertEquals(FriendNews(), news(luis))
    }

    @Test
    fun aDeclinedRequestStopsCountingAndIsNewIfSentAgain() = newsTest { ana, luis ->
        ana.requestFriend(luis.friends.value!!.code)
        open(luis)
        luis.seeRequests()
        luis.declineRequest(luis.friends.value!!.received.single())
        assertEquals(FriendNews(), news(luis))

        ana.requestFriend(luis.friends.value!!.code)
        open(luis)
        assertEquals(FriendNews(requests = 1, newRequests = 1), news(luis))
    }

    @Test
    fun anAcceptedRequestIsNewOnlyToWhoSentItUntilSeen() = newsTest { ana, luis ->
        becomeFriends(ana, luis)
        assertEquals(FriendNews(), news(luis))
        assertEquals(FriendNews(accepted = 1), news(ana))
        // Only the strip says it.
        assertEquals(0, news(ana).badge)
        assertTrue(news(ana).hasUnseen)

        ana.seeRequests()
        open(ana)
        assertEquals(FriendNews(), news(ana))
    }

    @Test
    fun aTradeOfAFriendCountsUntilItIsAnsweredAndIsNewUntilItIsSeen() = newsTest { ana, luis ->
        becomeFriends(ana, luis)
        ana.seeRequests()
        giveOne(ana)
        open(ana)
        open(luis)
        assertEquals(FriendNews(trades = 1, newTrades = 1), news(luis))
        assertEquals(1, news(luis).badge)
        assertEquals(FriendNews(), news(ana))

        // Requests are in the other part.
        luis.seeRequests()
        assertEquals(FriendNews(trades = 1, newTrades = 1), news(luis))

        luis.seeTrades()
        open(luis)
        assertEquals(FriendNews(trades = 1), news(luis))
        assertFalse(news(luis).hasUnseen)

        luis.acceptTrade(luis.trades.value!!.single())
        open(luis)
        assertEquals(FriendNews(), news(luis))
    }

    @Test
    fun anAnswerIsNewToTheRecorderUntilItIsSeen() = newsTest { ana, luis ->
        becomeFriends(ana, luis)
        ana.seeRequests()
        for (isAccepting in listOf(true, false)) {
            giveOne(ana)
            open(luis)
            // Without having opened the list.
            val trade = luis.trades.value!!.single { it.waitsForPlayer }
            if (isAccepting) luis.acceptTrade(trade) else luis.declineTrade(trade)
            open(luis)
            open(ana)
            assertEquals(FriendNews(), news(luis))
            assertEquals(FriendNews(trades = 1, newTrades = 1), news(ana))

            ana.seeTrades()
            open(ana)
            assertEquals(FriendNews(), news(ana))
        }
    }

    @Test
    fun aRequestToUndoCountsUntilItIsAnsweredAndItsAnswerUntilItIsSeen() = newsTest { ana, luis ->
        haveATrade(ana, luis)
        for (action in listOf(TradeAction.DeclineUndo, TradeAction.AcceptUndo)) {
            assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), TradeAction.AskUndo))
            open(ana)
            assertEquals(FriendNews(), news(luis))
            assertEquals(FriendNews(trades = 1, newTrades = 1), news(ana))
            ana.seeTrades()
            open(ana)
            assertEquals(FriendNews(trades = 1), news(ana))

            assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), action))
            open(luis)
            assertEquals(FriendNews(), news(ana))
            assertEquals(FriendNews(trades = 1, newTrades = 1), news(luis))
            luis.seeTrades()
            open(luis)
            assertEquals(FriendNews(), news(luis))
        }
    }

    @Test
    fun aRequestToUndoThatGoesAwayIsNoNews() = newsTest { ana, luis ->
        haveATrade(ana, luis)
        for (isWithdrawn in listOf(true, false)) {
            // Ana recorded it, so an accepted Trade is what would be new to her.
            for ((asking, asked) in listOf(luis to ana, ana to luis)) {
                asking.act(asking.trades.value!!.single(), TradeAction.AskUndo)
                open(asked)
                assertEquals(FriendNews(trades = 1, newTrades = 1), news(asked))

                if (isWithdrawn) asking.act(asking.trades.value!!.single(), TradeAction.WithdrawUndo)
                else asking.endFriendship(asking.friendList.value.single())
                open(asking)
                open(asked)
                assertEquals(FriendNews(), news(asked))
                assertEquals(FriendNews(), news(asking))
                if (!isWithdrawn) {
                    becomeFriends(ana, luis)
                    ana.seeRequests()
                }
            }
        }
    }

    @Test
    fun newsNotSeenBeforeARequestToUndoOutlivesIt() = newsTest { ana, luis ->
        becomeFriends(ana, luis)
        ana.seeRequests()
        for (isWithdrawn in listOf(true, false)) {
            // Ana syncs after each step, or only after the last one of them.
            for (syncsEach in listOf(true, false)) {
                giveOne(ana)
                open(luis)
                luis.acceptTrade(luis.trades.value!!.single { it.waitsForPlayer })
                if (syncsEach) open(ana)
                luis.act(luis.trades.value!!.first(), TradeAction.AskUndo)
                open(ana)
                assertEquals(FriendNews(trades = 1, newTrades = 1), news(ana))

                if (isWithdrawn) luis.act(luis.trades.value!!.first(), TradeAction.WithdrawUndo)
                else luis.endFriendship(luis.friendList.value.single())
                repeat(2) {
                    open(ana)
                    assertEquals(FriendNews(trades = 1, newTrades = 1), news(ana))
                }

                ana.seeTrades()
                open(ana)
                assertEquals(FriendNews(), news(ana))
                if (!isWithdrawn) {
                    becomeFriends(ana, luis)
                    ana.seeRequests()
                }
            }
        }
    }

    @Test
    fun aDeclinedUndoNotSeenOutlivesARequestOfTheFriend() = newsTest { ana, luis ->
        haveATrade(ana, luis)
        ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
        open(luis)
        luis.act(luis.trades.value!!.single(), TradeAction.DeclineUndo)
        open(ana)

        luis.act(luis.trades.value!!.single(), TradeAction.AskUndo)
        open(ana)
        luis.act(luis.trades.value!!.single(), TradeAction.WithdrawUndo)
        open(ana)

        assertEquals(FriendNews(trades = 1, newTrades = 1), news(ana))
    }

    @Test
    fun anUndoThatBothAskedForIsNewToWhoAskedFirst() = newsTest { ana, luis ->
        haveATrade(ana, luis)
        luis.act(luis.trades.value!!.single(), TradeAction.AskUndo)
        ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
        open(ana)
        open(luis)

        assertEquals(FriendNews(), news(ana))
        assertEquals(FriendNews(trades = 1, newTrades = 1), news(luis))
    }

    @Test
    fun whatIsUnseenStaysAfterClosingTheAppAndWithoutAConnection() = runTest {
        val databases = List(2) { testDatabase() }
        val ana = signedIn(databases[0], "Ana", server.device())
        val phone = server.device()
        val luis = signedIn(databases[1], "Luis", phone)
        becomeFriends(ana, luis)
        giveOne(ana)
        open(ana)
        val eva = testDatabase()
        signedIn(eva, "Eva", server.device()).requestFriend(luis.friends.value!!.code)
        open(luis)
        server.isReachable = false

        val again = mazzo(databases[1], server = phone)
        open(again)

        assertEquals(FriendNews(requests = 1, newRequests = 1, trades = 1, newTrades = 1), news(again))
        assertEquals(2, news(again).badge)
        (databases + eva).forEach { it.close() }
    }

    @Test
    fun theHistoryIsNotNewOnAnotherPhoneButWhatComesLaterIs() = newsTest { ana, luis ->
        becomeFriends(ana, luis)
        giveOne(ana)
        open(luis)
        luis.acceptTrade(luis.trades.value!!.single())
        var waiting = 0

        for (hasCopies in listOf(false, true)) {
            val database = testDatabase()
            val other = mazzo(database, server = server.device())
            if (hasCopies) own(other, "OP01-025" to 1)
            other.signIn { GoogleToken("luis", "") }
            runCurrent()
            // With Copies in both places the player chooses first.
            if (hasCopies) other.addToAccount()
            open(other)
            assertTrue(other.trades.value!!.isNotEmpty())
            // What waits for an answer counts anyway.
            assertEquals(FriendNews(trades = waiting), news(other))

            giveOne(ana)
            open(ana)
            open(other)
            waiting++
            assertEquals(FriendNews(trades = waiting, newTrades = 1), news(other))
            database.close()
        }
    }

    @Test
    fun signingOutForgetsTheNews() = newsTest { ana, luis ->
        ana.requestFriend(luis.friends.value!!.code)
        open(luis)

        luis.signOut()
        assertEquals(FriendNews(), news(luis))
    }

    @Test
    fun theStripLeadsToThePartOfFriendsWithTheNews() = newsTest { ana, luis ->
        becomeFriends(ana, luis)
        ana.showInFriends(FriendsPart.Trades)
        ana.selectTab(Tab.Friends)
        ana.openFriend(ana.friendList.value.single())
        ana.selectTab(Tab.Collection)

        ana.openFriends()

        assertEquals(Tab.Friends, ana.navigation.value.screen)
        assertEquals(FriendsPart.Friends, ana.navigation.value.friendsPart)

        giveOne(ana)
        open(luis)
        luis.openFriends()
        assertEquals(FriendsPart.Trades, luis.navigation.value.friendsPart)
    }

    /** Ana has 5 Copies of OP01-016 and Luis none. */
    private fun newsTest(test: suspend TestScope.(Mazzo, Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device()) }
        own(ana, "OP01-016" to 5)
        test(ana, luis)
        databases.forEach { it.close() }
    }

    /** Ana asks and Luis accepts. */
    private suspend fun TestScope.becomeFriends(ana: Mazzo, luis: Mazzo) {
        ana.requestFriend(luis.friends.value!!.code)
        open(luis)
        luis.acceptRequest(luis.friends.value!!.received.single())
        open(ana)
        open(luis)
    }

    /** Ana gives one Copy to Luis, and neither has any news left. */
    private suspend fun TestScope.haveATrade(ana: Mazzo, luis: Mazzo) {
        becomeFriends(ana, luis)
        ana.seeRequests()
        giveOne(ana)
        open(luis)
        luis.acceptTrade(luis.trades.value!!.single())
        open(ana)
        ana.seeTrades()
        runCurrent()
    }

    private suspend fun TestScope.giveOne(mazzo: Mazzo, isSent: Boolean = true) {
        mazzo.startTrade(mazzo.friendList.value.single())
        mazzo.changeTrade(isGiven = true, mazzo.search("OP01-016").first().printing, 1)
        runCurrent()
        mazzo.recordTrade()
        runCurrent()
        if (isSent) mazzo.sync()
    }

    private fun TestScope.open(mazzo: Mazzo) {
        mazzo.closed()
        runCurrent()
        mazzo.opened()
        runCurrent()
    }

    private fun TestScope.news(mazzo: Mazzo): FriendNews {
        runCurrent()
        return mazzo.friendNews.value
    }
}
