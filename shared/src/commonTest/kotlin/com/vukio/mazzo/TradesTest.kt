package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Recording Trades with a Friend, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class TradesTest {
    private val server = SimulatedServer()
    private var now = Instant.parse("2026-12-23T12:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }

    @Test
    fun aRecordedTradeWaitsAndChangesNeitherCollection() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 2)
        receive(ana, "OP01-025", 1)
        ana.recordTrade()
        syncAll(ana, luis)
        now += 400.days
        syncAll(ana, luis)

        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(listOf("Luis 2026-12-23 by me, pending: gave OP01-016 x2, got OP01-025 x1"), history(ana))
        assertEquals(listOf("Ana 2026-12-23 by them, pending: gave OP01-025 x1, got OP01-016 x2"), history(luis))
        assertFalse(ana.trades.value!!.single().waitsForPlayer)
        assertTrue(luis.trades.value!!.single().waitsForPlayer)
        // Too late to delete it, and too early to undo it.
        for (phone in listOf(ana, luis)) {
            assertFalse(phone.trades.value!!.single().canBeUndone)
            phone.deleteTrade(phone.trades.value!!.single())
            assertEquals(1, history(phone).size)
        }
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun acceptingATradeChangesBothCollections() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 2)
        receive(ana, "OP01-025", 1)
        ana.recordTrade()
        syncAll(ana, luis)

        // Nothing more to do by hand.
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(luis))
        assertEquals(listOf("Ana 2026-12-23 by them: gave OP01-025 x1, got OP01-016 x2"), history(luis))
        syncAll(ana)

        assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), collection(ana))
        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x2, got OP01-025 x1"), history(ana))
        // And what Ana sees of Luis is up to date.
        assertEquals(listOf("OP01-016", "OP01-025"), ana.friendCollection("luis").first().map { it.card.number })
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), server.collection("ana"))
    }

    @Test
    fun onlyTheRecorderStillSeesADeclinedTrade() = tradeTest { ana, luis ->
        val database = testDatabase()
        val other = signedIn(database, "Luis", server.device(), clock)
        giveOne(ana)
        syncAll(ana, luis, other)
        assertEquals(1, history(other).size)

        assertEquals(AnswerResult.Done, luis.declineTrade(luis.trades.value!!.single()))
        syncAll(ana, other)

        assertEquals(listOf("Luis 2026-12-23 by me, declined: gave OP01-016 x1, got "), history(ana))
        assertFalse(ana.trades.value!!.single().canBeUndone)
        assertEquals(emptyList(), history(luis))
        assertEquals(emptyList(), history(other))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        database.close()
    }

    @Test
    fun aFriendWhoDeletesTheirAccountTakesTheTradesAway() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        giveOne(ana)
        syncAll(ana, luis)
        assertEquals(2, history(luis).size)

        assertTrue(ana.deleteAccount())
        syncAll(luis)

        assertEquals(emptyList(), history(luis))
        assertEquals(emptyList(), luis.friendList.value)
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))
    }

    @Test
    fun answeringNeedsAConnection() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana, luis)
        server.isReachable = false

        assertEquals(AnswerResult.Failed, luis.acceptTrade(luis.trades.value!!.single()))
        assertEquals(AnswerResult.Failed, luis.declineTrade(luis.trades.value!!.single()))

        server.isReachable = true
        syncAll(luis, ana)
        assertTrue(luis.trades.value!!.single().waitsForPlayer)
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
    }

    @Test
    fun whatIsPendingIsSentBeforeAccepting() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single())
        receive(ana, "OP01-025", 3)
        ana.recordTrade()
        syncAll(ana, luis)
        server.isReachable = false
        own(luis, "OP01-025" to 1)
        server.isReachable = true

        // Without sending it, nothing is accepted.
        server.whileAnswering = { error("The connection was lost") }
        assertEquals(AnswerResult.Failed, luis.acceptTrade(luis.trades.value!!.single()))
        server.whileAnswering = {}
        syncAll(ana)
        assertEquals(listOf("OP01-016 x3"), collection(ana))

        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        assertEquals(emptyList(), collection(luis))
        assertEquals(emptyList(), server.collection("luis"))
        assertEquals(listOf("Ana 2026-12-23 by them: gave OP01-025 x3, got "), history(luis))
    }

    @Test
    fun aCopyAddedWhileThePendingIsOnItsWayIsSentBeforeAcceptingToo() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single())
        receive(ana, "OP01-025", 4)
        ana.recordTrade()
        syncAll(ana, luis)
        val trade = luis.trades.value!!.single()

        // Without sending it too, nothing is accepted.
        server.whileAnswering = {
            server.whileAnswering = { error("The connection was lost") }
            own(luis, "OP01-025" to 1)
        }
        assertEquals(AnswerResult.Failed, luis.acceptTrade(trade))
        server.whileAnswering = {}
        syncAll(ana)
        assertEquals(listOf("OP01-016 x3"), collection(ana))

        server.whileAnswering = {
            server.whileAnswering = {}
            own(luis, "OP01-025" to 1)
        }
        assertEquals(AnswerResult.Done, luis.acceptTrade(trade))
        syncAll(luis)
        assertEquals(emptyList(), collection(luis))
        assertEquals(emptyList(), server.collection("luis"))
    }

    @Test
    fun theFirstOfTwoAnswersWins() = tradeTest { ana, luis ->
        val database = testDatabase()
        val other = signedIn(database, "Luis", server.device(), clock)
        for (isAcceptedFirst in listOf(true, false)) {
            giveOne(ana)
            syncAll(ana, luis, other)
            val (here, there) = listOf(luis, other).map { phone -> phone.trades.value!!.single { it.waitsForPlayer } }

            val answers = if (isAcceptedFirst) luis.acceptTrade(here) to other.declineTrade(there) else luis.declineTrade(here) to other.acceptTrade(there)

            assertEquals(AnswerResult.Done to AnswerResult.Changed, answers)
            syncAll(luis, ana)
            // And both phones know how it ended.
            assertEquals(history(luis), history(other))
            assertEquals(listOf("OP01-016 x2"), collection(ana))
        }
        assertEquals(listOf(TradeState.Accepted, TradeState.Declined), ana.trades.value!!.map { it.state }.sorted())
        database.close()
    }

    @Test
    fun repeatingAnAnswerThatWasNotConfirmedIsNotAnError() = tradeTest { ana, luis ->
        for (isAccepting in listOf(true, false)) {
            giveOne(ana)
            syncAll(ana, luis)
            val trade = luis.trades.value!!.single { it.waitsForPlayer }
            suspend fun answer() = if (isAccepting) luis.acceptTrade(trade) else luis.declineTrade(trade)
            server.whileAnsweringTrade = { error("The connection was lost") }
            assertEquals(AnswerResult.Failed, answer())
            server.whileAnsweringTrade = {}

            assertEquals(AnswerResult.Done, answer())

            syncAll(ana)
            assertEquals(listOf("OP01-016 x2"), collection(ana))
            assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))
        }
    }

    @Test
    fun aCancelledTradeDisappearsForBothOnAllTheirPhones() = tradeTest { ana, luis ->
        val databases = List(2) { testDatabase() }
        val others = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device(), clock) }
        giveOne(ana)
        val unsent = ana.trades.value!!.single()
        assertFalse(unsent.allows(TradeAction.Cancel))
        syncAll(ana, luis, *others.toTypedArray())
        assertFalse(luis.trades.value!!.single().allows(TradeAction.Cancel))
        val trade = ana.trades.value!!.single()
        assertTrue(trade.allows(TradeAction.Cancel))

        assertEquals(AnswerResult.Done, ana.act(trade, TradeAction.Cancel))
        assertEquals(emptyList(), history(ana))
        // Who still sees it is told that it is gone.
        assertEquals(AnswerResult.Changed, luis.acceptTrade(luis.trades.value!!.single()))
        syncAll(*others.toTypedArray())

        for (phone in others + luis) assertEquals(emptyList(), history(phone))
        assertEquals(0, luis.friendNews.value.badge)
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        databases.forEach { it.close() }
    }

    @Test
    fun anAnswerThatArrivesBeforeTheCancellationWins() = tradeTest { ana, luis ->
        for (isAccepting in listOf(true, false)) {
            giveOne(ana)
            syncAll(ana, luis)
            val trade = ana.trades.value!!.single { it.state == TradeState.Pending }
            val waiting = luis.trades.value!!.single { it.waitsForPlayer }
            if (isAccepting) luis.acceptTrade(waiting) else luis.declineTrade(waiting)

            assertEquals(AnswerResult.Changed, ana.act(trade, TradeAction.Cancel))

            // And she sees at once how it ended.
            val state = if (isAccepting) TradeState.Accepted else TradeState.Declined
            runCurrent()
            assertEquals(state, ana.trades.value!!.single { it.id == trade.id }.state)
            assertEquals(listOf("OP01-016 x2"), collection(ana))
        }
    }

    @Test
    fun aDeclinedTradeCanBeDeletedFromAllThePhonesOfItsRecorder() = tradeTest { ana, luis ->
        val database = testDatabase()
        val other = signedIn(database, "Ana", server.device(), clock)
        giveOne(ana)
        syncAll(ana, luis)
        luis.declineTrade(luis.trades.value!!.single())
        syncAll(ana, other)
        assertEquals(1, history(other).size)
        val trade = ana.trades.value!!.single()
        assertFalse(trade.allows(TradeAction.Cancel))
        assertTrue(trade.allows(TradeAction.Delete))

        assertEquals(AnswerResult.Done, ana.act(trade, TradeAction.Delete))
        assertEquals(emptyList(), history(ana))
        syncAll(other)

        assertEquals(emptyList(), history(other))
        database.close()
    }

    @Test
    fun cancellingAndDeletingNeedAConnectionAndCanBeRepeated() = tradeTest { ana, luis ->
        for (action in listOf(TradeAction.Cancel, TradeAction.Delete)) {
            giveOne(ana)
            syncAll(ana, luis)
            if (action == TradeAction.Delete) luis.declineTrade(luis.trades.value!!.single())
            syncAll(ana)
            val trade = ana.trades.value!!.single()

            server.isReachable = false
            assertEquals(AnswerResult.Failed, ana.act(trade, action))
            server.isReachable = true
            syncAll(ana)
            assertEquals(1, history(ana).size)

            // It works, but she does not know.
            server.whileAnsweringTrade = { error("The connection was lost") }
            assertEquals(AnswerResult.Failed, ana.act(trade, action))
            server.whileAnsweringTrade = {}
            assertEquals(AnswerResult.Done, ana.act(trade, action))
            assertEquals(emptyList(), history(ana))
            syncAll(luis)
        }
    }

    @Test
    fun endingAFriendshipRemovesOnlyItsPendingTrades() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        giveOne(ana)
        syncAll(ana, luis)
        luis.startTrade(luis.friendList.value.single())
        give(luis, "OP01-025", 1)
        luis.recordTrade()
        syncAll(luis, ana)
        assertEquals(3, history(ana).size)
        ana.endFriendship(ana.friendList.value.single())

        // Before he knows.
        assertEquals(AnswerResult.Changed, luis.acceptTrade(luis.trades.value!!.single { it.waitsForPlayer }))
        syncAll(ana, luis)

        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf("Ana 2026-12-23 by them: gave , got OP01-016 x1"), history(luis))
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
        assertNull(rejection(ana))
    }

    @Test
    fun acceptingWarnsOfATradeThatMovesTheSamePrintingTheSameWay() = tradeTest { ana, luis ->
        val database = testDatabase()
        val zoe = signedIn(database, "Zoe", server.device(), clock)
        zoe.requestFriend(luis.friends.value!!.code)
        luis.requestFriend(zoe.friends.value!!.code)
        syncAll(zoe, luis)
        server.isReachable = false
        suspend fun record(friend: String, isGiven: Boolean, id: String) {
            luis.startTrade(luis.friendList.value.single { it.name == friend })
            change(luis, isGiven, id, 1)
            luis.recordTrade()
            runCurrent()
        }
        record("Ana", isGiven = true, "OP01-016")
        record("Ana", isGiven = false, "OP01-016_p1")
        record("Zoe", isGiven = false, "OP01-016")
        server.isReachable = true
        giveOne(ana)
        syncAll(ana, luis)
        assertEquals(emptyList(), duplicates(luis))

        // One Printing in common is enough, whatever the quantity, even before it is sent.
        server.isReachable = false
        luis.startTrade(luis.friendList.value.single { it.name == "Ana" })
        receive(luis, "OP01-016", 2)
        give(luis, "OP01-025", 1)
        luis.recordTrade()
        runCurrent()
        assertEquals(1, duplicates(luis).size)
        assertFalse(duplicates(luis).single().isSent)
        server.isReachable = true
        syncAll(luis)
        assertTrue(duplicates(luis).single().isSent)
        assertEquals("OP01-025 x1", text(duplicates(luis).single().given))

        // And it can be accepted anyway.
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single { it.waitsForPlayer }))
        database.close()
    }

    @Test
    fun acceptingWarnsOnlyOfTradesLessThan3DaysApart() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        now += 3.days - 1.seconds
        giveOne(ana)
        syncAll(ana, luis)
        assertEquals(listOf(TradeState.Accepted), duplicates(luis).map { it.state })

        luis.declineTrade(luis.trades.value!!.single { it.waitsForPlayer })
        now += 1.seconds
        giveOne(ana)
        syncAll(ana, luis)
        assertEquals(emptyList(), duplicates(luis))
    }

    @Test
    fun acceptingDoesNotWarnOfDeclinedOrUndoneTrades() = tradeTest { ana, luis ->
        luis.startTrade(luis.friendList.value.single())
        receive(luis, "OP01-016", 1)
        luis.recordTrade()
        syncAll(luis, ana)
        ana.declineTrade(ana.trades.value!!.single())
        giveOne(ana)
        accept(ana, luis)
        giveOne(ana)
        syncAll(ana, luis)
        assertEquals(listOf(TradeState.Accepted), duplicates(luis).map { it.state })

        // It counts until the undo is accepted.
        val accepted = duplicates(luis).single()
        luis.act(accepted, TradeAction.AskUndo)
        assertEquals(1, duplicates(luis).size)
        syncAll(ana)
        ana.act(ana.trades.value!!.single { it.id == accepted.id }, TradeAction.AcceptUndo)
        syncAll(luis)
        assertEquals(emptyList(), duplicates(luis))
    }

    @Test
    fun aTradeFromAFriendsCollectionStartsWithTheCardAndHidesTheBar() = tradeTest { ana, _ ->
        val luis = ana.friendList.value.single()
        ana.selectTab(Tab.Friends)
        ana.openFriend(luis)
        assertTrue(ana.navigation.value.hasBar)

        ana.startTrade(luis, ana.friendCollection(luis.player).first().single().copiesByPrinting.single().printing)
        runCurrent()

        assertFalse(ana.navigation.value.hasBar)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals("Luis: gave , got OP01-025 x1", draft(ana))

        ana.recordTrade()
        // A second tap records nothing more.
        ana.recordTrade()
        runCurrent()
        assertEquals(OpenFriend(luis.player), ana.navigation.value.screen)
        assertEquals(1, history(ana).size)
        assertNull(ana.tradeDraft.value)
    }

    @Test
    fun aTradeNeedsAtLeastOneCopy() = tradeTest { ana, _ ->
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 1)
        give(ana, "OP01-016", -1)
        assertFalse(ana.tradeDraft.value!!.canBeRecorded)

        ana.recordTrade()
        runCurrent()

        assertEquals(emptyList(), history(ana))
        assertFalse(ana.navigation.value.hasBar)

        // Not even when the last Copy goes just before.
        give(ana, "OP01-016", 1)
        ana.changeTrade(isGiven = true, ana.tradeDraft.value!!.given.single().printing, -1)
        ana.recordTrade()
        assertEquals(emptyList(), history(ana))
    }

    @Test
    fun aGiverWithTooFewCopiesIsAWarningAndStopsAt0() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 3)
        receive(ana, "OP01-025", 2)
        assertEquals("Luis: gave OP01-016 x3, got OP01-025 x2", draft(ana))

        give(ana, "OP01-016", 1)
        receive(ana, "OP01-025", 3)
        assertEquals("Luis: gave OP01-016 x4 of 3, got OP01-025 x5 of 2", draft(ana))
        ana.recordTrade()
        accept(ana, luis)

        assertEquals(listOf("OP01-025 x5"), collection(ana))
        assertEquals(listOf("OP01-016 x4"), collection(luis))
        assertEquals(listOf("Ana 2026-12-23 by them: gave OP01-025 x5 of 2, got OP01-016 x4 of 3"), history(luis))
    }

    @Test
    fun whatWasRemovedIsWorkedOutWhenAccepting() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single())
        receive(ana, "OP01-025", 2)
        ana.recordTrade()
        syncAll(ana, luis)
        assertEquals(listOf("Luis 2026-12-23 by me, pending: gave , got OP01-025 x2"), history(ana))

        luis.removeOne(luis.collection.value!!.single().copiesByPrinting.single())
        runCurrent()
        accept(ana, luis)

        assertEquals(listOf("Luis 2026-12-23 by me: gave , got OP01-025 x2 of 1"), history(ana))
        assertEquals(listOf("OP01-016 x3", "OP01-025 x2"), collection(ana))
        assertEquals(emptyList(), collection(luis))
    }

    @Test
    fun anOfflineTradeWaitsAndIsSentOnce() = tradeTest { ana, luis ->
        server.isReachable = false
        giveOne(ana)
        ana.sync()

        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("Luis 2026-12-23 by me, not sent: gave OP01-016 x1, got "), history(ana))
        assertTrue(ana.hasUnsyncedChanges.value)

        server.isReachable = true
        server.losesAnswers = true
        ana.sync()
        assertEquals(listOf("Luis 2026-12-23 by me, not sent: gave OP01-016 x1, got "), history(ana))
        server.losesAnswers = false
        syncAll(ana, luis)

        assertEquals(listOf("Luis 2026-12-23 by me, pending: gave OP01-016 x1, got "), history(ana))
        assertEquals(1, history(luis).size)
        assertFalse(ana.hasUnsyncedChanges.value)
    }

    @Test
    fun aTradeIsSentWithoutSyncingByHand() = tradeTest { ana, luis ->
        giveOne(ana)
        advanceTimeBy(2.seconds)
        syncAll(luis)

        assertTrue(ana.trades.value!!.single().isSent)
        assertEquals(1, history(luis).size)
    }

    @Test
    fun anUnsentTradeCanBeDeleted() = tradeTest { ana, luis ->
        server.isReachable = false
        giveOne(ana)
        own(ana, "OP01-040" to 1)
        ana.deleteTrade(ana.trades.value!!.single())
        assertEquals(emptyList(), history(ana))

        server.isReachable = true
        syncAll(ana, luis)
        assertEquals(emptyList(), history(ana))
        assertEquals(emptyList(), history(luis))
        assertEquals(listOf("OP01-016 x3", "OP01-040 x1"), collection(ana))
    }

    @Test
    fun aTradeDeletedAfterItReachedTheServerComesBack() = tradeTest { ana, luis ->
        server.losesAnswers = true
        giveOne(ana)
        ana.sync()
        ana.deleteTrade(ana.trades.value!!.single())
        assertEquals(emptyList(), history(ana))

        server.losesAnswers = false
        syncAll(ana, luis)

        // Because Luis has it.
        assertEquals(1, history(ana).size)
        assertEquals(1, history(luis).size)
    }

    @Test
    fun aRejectedTradeStopsNothingElseAndIsListedUntilThePlayerHasSeenIt() = tradeTest { ana, luis ->
        server.isReachable = false
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 2)
        receive(ana, "OP01-025", 1)
        ana.recordTrade()
        runCurrent()
        now += 1.minutes
        giveOne(ana)
        own(ana, "OP01-040" to 1)
        server.isReachable = true
        luis.endFriendship(luis.friendList.value.single())
        syncAll(ana, luis)
        ana.sync()

        assertEquals(listOf("OP01-016 x3", "OP01-040 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x3", "OP01-040 x1"), server.collection("ana"))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertFalse(ana.hasUnsyncedChanges.value)
        assertEquals(emptyList(), history(ana))
        assertEquals("Trade with Luis: gave OP01-016 x1, got ", rejection(ana))
        ana.closeRejection(ana.rejection.value!!)
        assertEquals("Trade with Luis: gave OP01-016 x2, got OP01-025 x1", rejection(ana))
        ana.closeRejection(ana.rejection.value!!)
        assertNull(rejection(ana))
        assertEquals(emptyList(), history(ana))
    }

    @Test
    fun aRequestedUndoWaitsAndTheTradeKeepsCounting() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        now += 400.days
        assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), TradeAction.AskUndo))
        syncAll(ana)

        assertEquals(listOf("OP01-016 x2"), collection(ana))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))
        assertEquals(listOf("Luis 2026-12-23 by me, undo asked by them: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf("Ana 2026-12-23 by them, undo asked by me: gave , got OP01-016 x1"), history(luis))
        assertEquals(listOf(TradeAction.WithdrawUndo), actions(luis))
        assertEquals(listOf(TradeAction.AcceptUndo, TradeAction.DeclineUndo), actions(ana))
    }

    @Test
    fun aTradeIsPendingOnlyWhileItOrItsUndoWaitsForAnAnswer() = tradeTest { ana, luis ->
        fun arePending() = listOf(ana, luis).map { it.trades.value!!.single().isPending }
        giveOne(ana)
        // Not sent yet.
        assertTrue(ana.trades.value!!.single().isPending)
        syncAll(ana, luis)
        assertEquals(listOf(true, true), arePending())
        accept(ana, luis)
        assertEquals(listOf(false, false), arePending())

        for (answer in listOf(TradeAction.DeclineUndo, TradeAction.AcceptUndo)) {
            ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
            syncAll(luis)
            assertEquals(listOf(true, true), arePending())
            luis.act(luis.trades.value!!.single(), answer)
            syncAll(ana)
            assertEquals(listOf(false, false), arePending())
        }
    }

    @Test
    fun acceptingAnUndoReversesItInBothCollections() = tradeTest { ana, luis ->
        for ((asking, answering) in listOf(ana to luis, luis to ana)) {
            ana.startTrade(ana.friendList.value.single())
            give(ana, "OP01-016", 4)
            receive(ana, "OP01-025", 1)
            ana.recordTrade()
            accept(ana, luis)
            assertEquals(listOf("OP01-025 x1"), collection(ana))
            now += 400.days

            undo(asking, answering)

            // Only the 3 that she had come back.
            assertEquals(listOf("OP01-016 x3"), collection(ana))
            assertEquals(listOf("OP01-025 x2"), collection(luis))
            // An undo is final.
            for (phone in listOf(ana, luis)) assertEquals(listOf(TradeAction.DeleteUndone), actions(phone))
        }
        val copies = "gave OP01-016 x4 of 3, got OP01-025 x1"
        assertEquals(
            listOf("Luis 2028-01-27 by me, undone by them: $copies", "Luis 2026-12-23 by me, undone by me: $copies"), history(ana),
        )
        assertEquals(listOf(Undo.ByPlayer, Undo.ByFriend), luis.trades.value!!.map { it.undo })
    }

    @Test
    fun anUndoneTradeIsDeletedFromEveryPhoneOfThatPlayerOnly() = tradeTest { ana, luis ->
        val database = testDatabase()
        giveOne(ana)
        accept(ana, luis)
        undo(ana, luis)
        val other = signedIn(database, "Luis", server.device(), clock)
        syncAll(other)
        val (hers, his) = history(ana) to history(luis)
        assertEquals(his, history(other))
        val trade = luis.trades.value!!.single()

        server.isReachable = false
        assertEquals(AnswerResult.Failed, luis.act(trade, TradeAction.DeleteUndone))
        assertEquals(his, history(luis))
        server.isReachable = true

        // It works, but he does not know.
        server.whileAnsweringTrade = { error("The connection was lost") }
        assertEquals(AnswerResult.Failed, luis.act(trade, TradeAction.DeleteUndone))
        server.whileAnsweringTrade = {}
        assertEquals(AnswerResult.Done, luis.act(trade, TradeAction.DeleteUndone))
        syncAll(ana, other)

        for (phone in listOf(luis, other)) assertEquals(emptyList(), history(phone))
        assertEquals(hers, history(ana))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))

        // Also once they are no longer Friends.
        ana.endFriendship(ana.friendList.value.single())
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.DeleteUndone))
        assertEquals(emptyList(), history(ana))
        database.close()
    }

    @Test
    fun aDeclinedUndoChangesNothingAndCanBeAskedForAgain() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
        syncAll(luis)

        assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), TradeAction.DeclineUndo))
        syncAll(ana)

        assertEquals(listOf("Luis 2026-12-23 by me, undo declined: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf("Ana 2026-12-23 by them: gave , got OP01-016 x1"), history(luis))
        assertEquals(listOf("OP01-016 x2"), collection(ana))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))
        for (phone in listOf(ana, luis)) assertEquals(listOf(TradeAction.AskUndo), actions(phone))

        undo(ana, luis)
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
    }

    @Test
    fun aWithdrawnUndoChangesNothingAndCanBeAskedForAgain() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
        syncAll(luis)
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.WithdrawUndo))

        // Before he knows.
        assertEquals(AnswerResult.Changed, luis.act(luis.trades.value!!.single(), TradeAction.AcceptUndo))

        for (phone in listOf(ana, luis)) {
            assertNull(phone.trades.value!!.single().undo)
            assertEquals(listOf(TradeAction.AskUndo), actions(phone))
        }
        assertEquals(listOf("OP01-016 x2"), collection(ana))
        undo(luis, ana)
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun aTradeThatBothAskToUndoIsUndoneAtOnce() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        luis.act(luis.trades.value!!.single(), TradeAction.AskUndo)

        // Ana does not know that he did.
        assertEquals(listOf(TradeAction.AskUndo), actions(ana))
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.AskUndo))
        assertEquals(listOf("Luis 2026-12-23 by me, undone by them: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        syncAll(luis)

        assertEquals(Undo.ByPlayer, luis.trades.value!!.single().undo)
        assertEquals(listOf("OP01-025 x2"), collection(luis))
    }

    @Test
    fun anAnswerThatArrivesBeforeTheWithdrawalWins() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        for (action in listOf(TradeAction.DeclineUndo, TradeAction.AcceptUndo)) {
            ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
            syncAll(luis)
            luis.act(luis.trades.value!!.single(), action)

            assertEquals(AnswerResult.Changed, ana.act(ana.trades.value!!.single(), TradeAction.WithdrawUndo))

            runCurrent()
            assertEquals(if (action == TradeAction.AcceptUndo) Undo.ByPlayer else Undo.Declined, ana.trades.value!!.single().undo)
        }
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun theFirstOfTwoAnswersToAnUndoWins() = tradeTest { ana, luis ->
        val database = testDatabase()
        val other = signedIn(database, "Luis", server.device(), clock)
        giveOne(ana)
        accept(ana, luis)
        for (first in listOf(TradeAction.DeclineUndo, TradeAction.AcceptUndo)) {
            ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
            syncAll(luis, other)
            val second = if (first == TradeAction.AcceptUndo) TradeAction.DeclineUndo else TradeAction.AcceptUndo

            assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), first))
            assertEquals(AnswerResult.Changed, other.act(other.trades.value!!.single(), second))

            assertEquals(history(luis), history(other))
            syncAll(ana)
        }
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(other))
        database.close()
    }

    @Test
    fun everythingAboutAnUndoNeedsAConnectionAndCanBeRepeated() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        val steps = listOf(
            ana to TradeAction.AskUndo, luis to TradeAction.DeclineUndo, ana to TradeAction.AskUndo, ana to TradeAction.WithdrawUndo,
            luis to TradeAction.AskUndo, ana to TradeAction.AcceptUndo,
        )
        for ((who, action) in steps) {
            syncAll(who)
            val before = history(who)
            val trade = who.trades.value!!.single()
            server.isReachable = false
            assertEquals(AnswerResult.Failed, who.act(trade, action))
            server.isReachable = true
            syncAll(who)
            assertEquals(before, history(who))

            // It works, but they do not know.
            server.whileAnsweringTrade = { error("The connection was lost") }
            assertEquals(AnswerResult.Failed, who.act(trade, action))
            server.whileAnsweringTrade = {}
            assertEquals(AnswerResult.Done, who.act(trade, action))
        }
        syncAll(luis)

        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(Undo.ByPlayer, luis.trades.value!!.single().undo)
    }

    @Test
    fun whatIsPendingIsSentBeforeAcceptingAnUndo() = tradeTest { ana, luis ->
        for (action in listOf(TradeAction.AcceptUndo, TradeAction.AskUndo)) {
            giveOne(ana)
            accept(ana, luis)
            // He passes it on, and gets another one offline.
            removeOne(luis, "OP01-016")
            ana.act(ana.trades.value!!.first(), TradeAction.AskUndo)
            if (action == TradeAction.AcceptUndo) syncAll(luis)
            server.isReachable = false
            own(luis, "OP01-016" to 1)
            server.isReachable = true
            val trade = luis.trades.value!!.first()

            // Without sending it, nothing is accepted.
            server.whileAnswering = { error("The connection was lost") }
            assertEquals(AnswerResult.Failed, luis.act(trade, action))
            server.whileAnswering = {}
            syncAll(ana)
            assertEquals(listOf("OP01-016 x2"), collection(ana))

            assertEquals(AnswerResult.Done, luis.act(trade, action))
            syncAll(ana, luis)
            assertEquals(listOf("OP01-016 x3"), collection(ana))
            assertEquals(listOf("OP01-025 x2"), collection(luis))
            assertEquals(listOf("OP01-025 x2"), server.collection("luis"))
            now += 1.minutes
        }
    }

    @Test
    fun theGiverGetsItBackEvenIfTheReceiverPassedItOn() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        removeOne(luis, "OP01-016")

        undo(luis, ana)

        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun undoingAPrintingThatMovedInBothDirectionsLeavesNoneExtra() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 2)
        receive(ana, "OP01-016", 1)
        ana.recordTrade()
        accept(ana, luis)

        undo(luis, ana)

        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun endingAFriendshipRemovesTheRequestToUndoAndTheTradeStays() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
        syncAll(luis)
        val asked = luis.trades.value!!.single()
        ana.endFriendship(ana.friendList.value.single())

        // Before he knows.
        assertEquals(AnswerResult.Changed, luis.act(asked, TradeAction.AcceptUndo))
        assertEquals(AnswerResult.Changed, luis.act(asked, TradeAction.AskUndo))
        syncAll(ana, luis)

        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf("Ana 2026-12-23 by them: gave , got OP01-016 x1"), history(luis))
        for (phone in listOf(ana, luis)) assertEquals(emptyList(), actions(phone))
        assertEquals(listOf("OP01-016 x2"), collection(ana))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))

        // Once they are Friends again they have to ask again.
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        syncAll(ana, luis)
        assertEquals(listOf(TradeAction.AskUndo), actions(luis))
        undo(ana, luis)
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun aRejectionWaitsUntilTheAppOpensAgain() = runTest {
        val databases = List(2) { testDatabase() }
        val device = server.device()
        val ana = signedIn(databases[0], "Ana", device, clock)
        val luis = signedIn(databases[1], "Luis", server.device(), clock)
        own(ana, "OP01-016" to 3)
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        syncAll(ana, luis, ana)
        server.isReachable = false
        giveOne(ana)
        server.isReachable = true
        luis.endFriendship(luis.friendList.value.single())
        syncAll(ana)

        val reopened = mazzo(databases[0], server = device, clock = clock)
        assertEquals("Trade with Luis: gave OP01-016 x1, got ", rejection(reopened))
        databases.forEach { it.close() }
    }

    @Test
    fun theSearchStartsWithTheCollectionOfTheGiverAndFindsAnyOther() = tradeTest { ana, _ ->
        ana.addPrinting(ana.retired("OP01-016_p2"))
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 1)

        suspend fun found(query: String, isGiven: Boolean) =
            ana.searchForTrade(query, isGiven).first().map { "${it.printing.id} ${it.quantity} of ${it.inCollection}" }

        assertEquals(listOf("OP01-016 1 of 3", "OP01-016_p2 0 of 1"), found("", isGiven = true))
        assertEquals(listOf("OP01-025 0 of 2"), found("", isGiven = false))
        // A retired one only if its giver has it.
        assertEquals(listOf("OP01-016 1 of 3", "OP01-016_p2 0 of 1", "OP01-016_p1 0 of 0"), found("nami", isGiven = true))
        assertEquals(listOf("OP01-016 0 of 0", "OP01-016_p1 0 of 0"), found("nami", isGiven = false))
    }

    @Test
    fun theHistoryReachesAnotherPhoneAndLeavesOnSignOut() = tradeTest { ana, _ ->
        giveOne(ana)
        ana.sync()
        val database = testDatabase()
        val other = signedIn(database, "Ana", server.device(), clock)

        assertEquals(listOf("Luis 2026-12-23 by me, pending: gave OP01-016 x1, got "), history(other))

        other.signOut()
        assertEquals(emptyList(), history(other))
        database.close()
    }

    @Test
    fun aTradeStaysAfterTheFriendshipEnds() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)

        // It also closes a Trade being recorded.
        ana.startTrade(ana.friendList.value.single())
        ana.endFriendship(ana.friendList.value.single())
        luis.changeName("Lucho")
        syncAll(ana, luis)

        assertEquals(Tab.Collection, ana.navigation.value.screen)
        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x1, got "), history(ana))
    }

    /** Ana has 3 Copies of OP01-016 and Luis 2 of OP01-025. */
    /** With the app of today, which reads the same answers, over what the server gives to 1.0.x. */
    @Test
    fun aPhoneWith10RecordsTradesAndSeesOnlyTheAcceptedOnes() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), TradeAction.AskUndo))
        val database = testDatabase()
        val old = mazzo(database, clock = clock, server = server.device(isOld = true))
        old.signIn { GoogleToken("ana", "") }
        runCurrent()

        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x1, got "), history(old))
        assertEquals(AnswerResult.Failed, old.act(old.trades.value!!.single(), TradeAction.AskUndo))
        old.changeName("Eve")
        old.endFriendship(old.friendList.value.single())
        syncAll(old)
        assertEquals("Ana", server.name("ana"))
        assertEquals(listOf("Luis"), old.friendList.value.map { it.name })

        // What it records leaves its screen until the Friend accepts it.
        giveOne(old)
        syncAll(old, luis)
        assertEquals(SyncState.Synced, old.syncState.value)
        assertEquals(1, history(old).size)
        val recorded = luis.trades.value!!.single { it.waitsForPlayer }
        assertEquals(AnswerResult.Done, luis.acceptTrade(recorded))
        syncAll(old)
        assertEquals(2, history(old).size)
        assertEquals(listOf("OP01-016 x1"), collection(old))
        database.close()
    }

    private fun tradeTest(test: suspend TestScope.(Mazzo, Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device(), clock) }
        own(ana, "OP01-016" to 3)
        own(luis, "OP01-025" to 2)
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        syncAll(ana, luis)
        syncAll(ana, luis)
        test(ana, luis)
        databases.forEach { it.close() }
    }

    private suspend fun TestScope.syncAll(vararg phones: Mazzo) {
        phones.forEach { it.sync() }
        runCurrent()
    }

    private suspend fun TestScope.give(mazzo: Mazzo, id: String, copies: Int) = change(mazzo, isGiven = true, id, copies)

    private suspend fun TestScope.receive(mazzo: Mazzo, id: String, copies: Int) = change(mazzo, isGiven = false, id, copies)

    private suspend fun TestScope.change(mazzo: Mazzo, isGiven: Boolean, id: String, copies: Int) {
        mazzo.changeTrade(isGiven, mazzo.search(id.substringBefore('_')).first { it.printing.id == id }.printing, copies)
        runCurrent()
    }

    private suspend fun TestScope.giveOne(ana: Mazzo) {
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 1)
        ana.recordTrade()
        runCurrent()
    }

    /** Luis accepts what Ana has just recorded, and both know it. */
    private suspend fun TestScope.accept(ana: Mazzo, luis: Mazzo) {
        syncAll(ana, luis)
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single { it.waitsForPlayer }))
        syncAll(ana)
    }

    /** One asks to undo the last Trade and the other one accepts, and both know it. */
    private suspend fun TestScope.undo(asking: Mazzo, answering: Mazzo) {
        assertEquals(AnswerResult.Done, asking.act(asking.trades.value!!.first(), TradeAction.AskUndo))
        syncAll(answering)
        assertEquals(AnswerResult.Done, answering.act(answering.trades.value!!.first(), TradeAction.AcceptUndo))
        syncAll(asking)
    }

    /** What the player can do with the last Trade. */
    private fun TestScope.actions(mazzo: Mazzo): List<TradeAction> {
        runCurrent()
        return TradeAction.entries.filter { mazzo.trades.value!!.first().allows(it) }
    }

    private fun TestScope.removeOne(mazzo: Mazzo, id: String) {
        mazzo.removeOne(mazzo.collection.value!!.flatMap { it.copiesByPrinting }.single { it.printing.id == id })
        runCurrent()
    }

    /** What Luis is warned of when he is about to accept the Trade that waits for him. */
    private fun TestScope.duplicates(luis: Mazzo): List<Trade> {
        runCurrent()
        val trades = luis.trades.value!!
        val waiting = trades.single { it.waitsForPlayer }
        return trades.filter { it.mayBeTheSameAs(waiting) }
    }

    private suspend fun Mazzo.retired(id: String): Printing =
        search("OP01-016").first().printing.copy(id = id, isRetired = true)

    private fun TestScope.collection(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.collection.value!!.flatMap { it.copiesByPrinting }.filter { it.quantity > 0 }.map { "${it.printing.id} x${it.quantity}" }
    }

    private fun text(copies: List<TradedCopies>) =
        copies.joinToString { "${it.printing.id} x${it.quantity}" + if (it.isShort) " of ${it.inCollection}" else "" }

    private fun draft(mazzo: Mazzo) =
        mazzo.tradeDraft.value!!.let { "${it.friend.name}: gave ${text(it.given)}, got ${text(it.received)}" }

    private fun TestScope.rejection(mazzo: Mazzo): String? {
        runCurrent()
        return mazzo.rejection.value?.let {
            "Trade with ${it.friendName}: gave ${text(it.given)}, got ${text(it.received)}"
        }
    }

    private fun TestScope.history(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.trades.value!!.map {
            val undo = when (it.undo) {
                null -> ""
                Undo.AskedByPlayer -> ", undo asked by me"
                Undo.AskedByFriend -> ", undo asked by them"
                Undo.Declined -> ", undo declined"
                Undo.ByPlayer -> ", undone by me"
                Undo.ByFriend -> ", undone by them"
            }
            val state = when {
                !it.isSent -> ", not sent"
                it.state == TradeState.Accepted -> ""
                else -> ", ${it.state.name.lowercase()}"
            }
            val by = (if (it.isMine) "by me" else "by them") + state + undo
            "${it.friendName} ${Instant.fromEpochMilliseconds(it.date).toString().take(10)} $by: gave ${text(it.given)}, got ${text(it.received)}"
        }
    }
}
