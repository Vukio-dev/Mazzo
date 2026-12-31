package dev.vukio.mazzo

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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Recording and proposing Trades with a Friend, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class TradesTest {
    private var now = Instant.parse("2026-12-23T12:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }
    private val server = SimulatedServer().also { it.clock = clock }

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

            // What she declined is gone for her, as a cancelled one is.
            assertEquals(AnswerResult.Done to if (isAcceptedFirst) AnswerResult.Changed else AnswerResult.Cancelled, answers)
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
        assertEquals(AnswerResult.Cancelled, luis.acceptTrade(luis.trades.value!!.single()))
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
        assertEquals(AnswerResult.Cancelled, luis.acceptTrade(luis.trades.value!!.single { it.waitsForPlayer }))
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
        assertFalse(ana.tradeDraft.value!!.canBeSent)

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
    fun blockingRemovesWhatWaitsAndAcceptedTradesStayAndCannotBeUndone() = tradeTest { ana, luis ->
        giveOne(ana)
        accept(ana, luis)
        ana.act(ana.trades.value!!.single(), TradeAction.AskUndo)
        giveOne(ana)
        syncAll(ana, luis)
        val (waiting, asked) = luis.trades.value!!.partition { it.waitsForPlayer }.toList().map { it.single() }
        assertTrue(ana.block(OtherPlayer("luis", "Luis")))

        // Before he knows.
        assertEquals(AnswerResult.Cancelled, luis.acceptTrade(waiting))
        assertEquals(AnswerResult.Changed, luis.act(asked, TradeAction.AcceptUndo))
        syncAll(ana, luis)
        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf("Ana 2026-12-23 by them: gave , got OP01-016 x1"), history(luis))
        for (phone in listOf(ana, luis)) assertEquals(emptyList(), actions(phone))
        assertEquals(listOf("OP01-016 x2"), collection(ana))
    }

    @Test
    fun blockingEndsAProposalInEitherDirectionAndNoOtherOneArrives() = tradeTest { ana, luis ->
        suspend fun offer(from: Mazzo, id: String): ProposeResult {
            from.startTrade(from.friendList.value.single(), isProposed = true)
            give(from, id, 1)
            return from.proposeTrade()
        }
        assertEquals(ProposeResult.Done, offer(ana, "OP01-016"))
        assertEquals(ProposeResult.Done, offer(luis, "OP01-025"))
        syncAll(ana, luis)
        assertEquals(listOf(2, 2), listOf(ana, luis).map { it.trades.value!!.size })

        assertTrue(ana.block(OtherPlayer("luis", "Luis")))

        // Before he knows.
        assertEquals(AnswerResult.Cancelled, luis.acceptTrade(luis.trades.value!!.single { it.waitsForPlayer }))
        syncAll(ana)
        assertEquals(listOf(emptyList(), emptyList()), listOf(ana, luis).map { history(it) })
        assertEquals(listOf(listOf("OP01-016 x3"), listOf("OP01-025 x2")), listOf(ana, luis).map { collection(it) })
    }

    @Test
    fun aBlockedPlayerWhoDoesNotKnowCannotPropose() = tradeTest { ana, luis ->
        luis.startTrade(luis.friendList.value.single(), isProposed = true)
        give(luis, "OP01-025", 1)
        ana.block(OtherPlayer("luis", "Luis"))

        assertEquals(ProposeResult.NotRelated, luis.proposeTrade())
        syncAll(ana, luis)
        assertEquals(emptyList(), history(ana))
    }

    @Test
    fun aTradeRecordedWithoutKnowingOfTheBlockIsRejected() = tradeTest { ana, luis ->
        server.isReachable = false
        giveOne(ana)
        server.isReachable = true
        luis.block(OtherPlayer("ana", "Ana"))
        syncAll(ana, luis)

        assertEquals("Trade with Luis: gave OP01-016 x1, got ", rejection(ana))
        assertEquals(emptyList(), history(luis))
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

    @Test
    fun aTradeIsBeingSentUntilTheServerAnswersAlsoIfItFails() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single(), isProposed = true)
        give(ana, "OP01-016", 1)
        server.isReachable = false
        assertEquals(ProposeResult.Failed, ana.proposeTrade())
        assertFalse(ana.isSending.value)
        assertEquals(ProposeResult.Failed, ana.sendProblem.value)

        server.isReachable = true
        val answer = CompletableDeferred<Unit>()
        server.whileAnsweringTrade = { answer.await() }
        val first = async { ana.proposeTrade() }
        runCurrent()
        assertTrue(ana.isSending.value)
        assertNull(ana.sendProblem.value)
        // A second call sends nothing.
        val second = async { ana.proposeTrade() }
        runCurrent()
        assertTrue(second.isCompleted)
        assertTrue(ana.isSending.value)

        answer.complete(Unit)
        assertEquals(ProposeResult.Done, first.await())
        assertFalse(ana.isSending.value)
        assertNull(ana.sendProblem.value)
        syncAll(luis)
        assertEquals(1, history(luis).size)
    }

    @Test
    fun aProposedTradeWaitsForTheFriendAndChangesBothCollectionsOnceAccepted() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 2, gets = "OP01-025" to 1)
        syncAll(luis)

        assertEquals(listOf("Luis 2026-12-23 proposed by me, pending: gave OP01-016 x2, got OP01-025 x1"), history(ana))
        assertEquals(listOf("Ana 2026-12-23 proposed by them, pending: gave OP01-025 x1, got OP01-016 x2"), history(luis))
        assertEquals(listOf(TradeAction.Cancel), actions(ana))
        assertEquals(listOf(TradeAction.Accept, TradeAction.Agree, TradeAction.Decline), actions(luis))
        assertEquals(listOf(0, 1), listOf(ana, luis).map { it.friendNews.value.badge })
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))

        // They meet later.
        now += 9.days
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        syncAll(ana)
        assertEquals(listOf("Luis 2027-01-01 proposed by me: gave OP01-016 x2, got OP01-025 x1"), history(ana))
        assertEquals(listOf("Ana 2027-01-01 proposed by them: gave OP01-025 x1, got OP01-016 x2"), history(luis))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(luis))
        assertEquals(listOf(1, 0), listOf(ana, luis).map { it.friendNews.value.newTrades })
    }

    @Test
    fun aProposedTradeCanBeDeclinedOrCancelled() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        assertEquals(AnswerResult.Done, luis.declineTrade(luis.trades.value!!.single()))
        syncAll(ana)
        assertEquals(emptyList(), history(luis))
        assertEquals(listOf("Luis 2026-12-23 proposed by me, declined: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf(TradeAction.Delete), actions(ana))
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.Delete))
        assertEquals(emptyList(), history(ana))

        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.Cancel))
        assertEquals(emptyList(), history(ana))
        assertEquals(AnswerResult.Cancelled, luis.acceptTrade(luis.trades.value!!.single()))
        assertEquals(emptyList(), history(luis))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
    }

    @Test
    fun aTradeCancelledWhileTheQuestionToAcceptItIsOpenIsSaidSo() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        val asked = luis.trades.value!!.single()
        assertEquals(AnswerResult.Done, luis.checkTrade(asked).result)
        assertFalse(luis.isCancelled(asked.id))

        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.Cancel))
        syncAll(luis)

        assertTrue(luis.isCancelled(asked.id))
    }

    @Test
    fun aTradeCancelledBetweenTheQuestionAndTheAnswerIsSaidSo() = tradeTest { ana, luis ->
        for (answer in listOf<suspend (Trade) -> AnswerResult>(
            { luis.checkTrade(it).result },
            { luis.act(it, TradeAction.Accept) },
            { luis.act(it, TradeAction.Agree) },
        )) {
            propose(ana, gives = "OP01-016" to 1)
            syncAll(luis)
            val asked = luis.trades.value!!.single()
            assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.Cancel))

            assertEquals(AnswerResult.Cancelled, answer(asked))
        }
    }

    @Test
    fun leavingATradeBeingFilledInLosesSomethingOnlyOnceCardsWereChosen() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single(), isProposed = true)
        runCurrent()
        assertFalse(ana.tradeDraft.value!!.isWorthAsking)
        give(ana, "OP01-016", 1)
        assertTrue(ana.tradeDraft.value!!.isWorthAsking)
        assertEquals(ProposeResult.Done, ana.proposeTrade())

        // A change starts with cards, which leaving does not lose.
        syncAll(luis)
        luis.startChange(luis.trades.value!!.single())
        runCurrent()
        assertFalse(luis.tradeDraft.value!!.isWorthAsking)
        receive(luis, "OP01-016", 1)
        assertTrue(luis.tradeDraft.value!!.isWorthAsking)
    }

    @Test
    fun anAnswerToAnotherVersionOfTheTradeDoesNothing() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)

        assertEquals(AnswerResult.Changed, luis.acceptTrade(luis.trades.value!!.single().copy(version = 2)))
        assertEquals(AnswerResult.Changed, luis.declineTrade(luis.trades.value!!.single().copy(version = 2)))
        assertEquals(AnswerResult.Changed, ana.act(ana.trades.value!!.single().copy(version = 2), TradeAction.Cancel))

        assertTrue(luis.trades.value!!.single().waitsForPlayer)
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun aProposedTradeStartsFromAFriendsCollectionWithoutWhatTheyKeep() = tradeTest { ana, luis ->
        own(luis, "OP01-040" to 1)
        luis.keep(setOf(PrintingId("en", "OP01-040")), isKept = true)
        ana.keep(setOf(PrintingId("en", "OP01-016")), isKept = true)
        runCurrent()
        syncAll(luis, ana)
        val friend = ana.friendList.value.single()
        ana.openFriend(friend)
        ana.startTrade(friend, ana.search("OP01-025").single().printing, isProposed = true)
        runCurrent()
        assertEquals("Luis: gave , got OP01-025 x1", draft(ana))
        assertFalse(ana.navigation.value.hasBar)

        // Only what each one has, although Ana can offer what she keeps.
        suspend fun found(query: String, isGiven: Boolean) = ana.searchForTrade(query, isGiven).first().map { it.printing.id }
        assertEquals(listOf("OP01-025"), found("", isGiven = false))
        assertEquals(emptyList(), found("kin", isGiven = false))
        assertEquals(listOf("OP01-016"), found("nami", isGiven = true))
        receive(ana, "OP01-025", 1)
        with(ana.tradeDraft.value!!) {
            assertFalse(canAdd(received.single(), isGiven = false))
            assertTrue(canBeSent)
        }
        receive(ana, "OP01-025", 1)
        assertFalse(ana.tradeDraft.value!!.canBeSent)
        receive(ana, "OP01-025", -1)
        // It is not one to record.
        ana.recordTrade()
        assertEquals(emptyList(), history(ana))

        assertEquals(ProposeResult.Done, ana.proposeTrade())
        runCurrent()
        assertNull(ana.tradeDraft.value)
        assertEquals(OpenFriend(friend.player), ana.navigation.value.screen)
        assertEquals(1, history(ana).size)
    }

    @Test
    fun whatTheFriendCannotGiveAnyMoreIsNotProposedAndTheDraftSaysSo() = tradeTest { ana, luis ->
        start(ana, gets = "OP01-025" to 2)
        // The phone of Ana does not know yet.
        removeOne(luis, "OP01-025")
        syncAll(luis)

        assertEquals(ProposeResult.Unavailable, ana.proposeTrade())
        runCurrent()
        assertEquals("Luis: gave , got OP01-025 x2 of 1", draft(ana))
        assertFalse(ana.tradeDraft.value!!.canBeSent)

        receive(ana, "OP01-025", -1)
        luis.keep(setOf(PrintingId("en", "OP01-025")), isKept = true)
        runCurrent()
        syncAll(luis)
        assertEquals(ProposeResult.Unavailable, ana.proposeTrade())
        runCurrent()
        assertEquals("Luis: gave , got OP01-025 x1 of 0", draft(ana))
        assertEquals(emptyList(), history(ana))
    }

    @Test
    fun atMost5ProposedTradesWaitAndAPrintingIsAskedForInOne() = tradeTest { ana, luis ->
        propose(ana, gets = "OP01-025" to 1)
        start(ana, gives = "OP01-016" to 1, gets = "OP01-025" to 1)
        assertEquals(ProposeResult.AlreadyAsked, ana.proposeTrade())

        repeat(4) { propose(ana, gives = "OP01-016" to 1) }
        start(ana, gives = "OP01-016" to 1)
        assertEquals(ProposeResult.TooMany, ana.proposeTrade())
        // Those of the other one and the recorded ones are apart.
        syncAll(luis)
        propose(luis, gives = "OP01-025" to 1)
        giveOne(ana)
        syncAll(ana)
        assertEquals(7, history(ana).size)
    }

    @Test
    fun proposingNeedsAConnectionAndCanBeRepeated() = tradeTest { ana, luis ->
        start(ana, gives = "OP01-016" to 1, gets = "OP01-025" to 1)
        server.isReachable = false
        assertEquals(ProposeResult.Failed, ana.proposeTrade())
        assertEquals("Luis: gave OP01-016 x1, got OP01-025 x1", draft(ana))
        assertEquals(emptyList(), history(ana))
        server.isReachable = true

        // It arrives, but she does not know.
        server.whileAnsweringTrade = { error("The connection was lost") }
        assertEquals(ProposeResult.Failed, ana.proposeTrade())
        server.whileAnsweringTrade = {}
        assertEquals(ProposeResult.Done, ana.proposeTrade())
        // A second tap sends nothing more.
        assertEquals(ProposeResult.Failed, ana.proposeTrade())

        syncAll(luis)
        assertEquals(1, history(luis).size)
        server.isReachable = false
        val hers = ana.trades.value!!.single()
        val his = luis.trades.value!!.single()
        assertEquals(AnswerResult.Failed, ana.act(hers, TradeAction.Cancel))
        assertEquals(AnswerResult.Failed, luis.acceptTrade(his))
        assertEquals(AnswerResult.Failed, luis.declineTrade(his))
        server.isReachable = true

        server.whileAnsweringTrade = { error("The connection was lost") }
        assertEquals(AnswerResult.Failed, luis.acceptTrade(his))
        server.whileAnsweringTrade = {}
        assertEquals(AnswerResult.Done, luis.acceptTrade(his))
        syncAll(ana)
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(ana))
    }

    @Test
    fun proposingDoesNotCloseAnotherTradeStartedMeanwhile() = tradeTest { ana, _ ->
        start(ana, gives = "OP01-016" to 1)
        server.whileAnsweringTrade = {
            ana.startTrade(ana.friendList.value.single())
            give(ana, "OP01-016", 2)
        }

        assertEquals(ProposeResult.Done, ana.proposeTrade())
        runCurrent()

        assertEquals("Luis: gave OP01-016 x2, got ", draft(ana))
        assertFalse(ana.navigation.value.hasBar)
    }

    @Test
    fun acceptingWarnsOfProposedTradesHoweverOldTheyAre() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        now += 20.days
        giveOne(ana)
        syncAll(ana, luis)

        // The recorded one may be what they had proposed, and the other way round.
        val (recorded, proposed) = luis.trades.value!!.partition { !it.isProposed }.let { (one, other) -> one.single() to other.single() }
        assertEquals(listOf(proposed.id), luis.duplicatesOf(recorded).map { it.id })
        assertEquals(listOf(recorded.id), luis.duplicatesOf(proposed).map { it.id })

        assertEquals(AnswerResult.Done, luis.acceptTrade(recorded))
        runCurrent()
        now += 3.days
        assertEquals(emptyList(), luis.duplicatesOf(proposed))
    }

    @Test
    fun thePendingTradesGoInThreeGroups() = tradeTest { ana, luis ->
        // Ana agrees to the oldest one.
        propose(luis, gives = "OP01-025" to 1)
        syncAll(ana)
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.Agree))
        now += 1.days
        propose(luis, gives = "OP01-025" to 1)
        now += 1.days
        propose(ana, gives = "OP01-016" to 1)
        now += 1.days
        giveOne(ana)
        syncAll(ana, luis)

        fun groups(mazzo: Mazzo) = mazzo.trades.value!!.groupBy({ it.pendingGroup }) {
            (if (it.isMine) "by me" else "by them") + if (it.isProposed) ", proposed" else ""
        }
        assertEquals(
            mapOf<PendingGroup?, List<String>>(
                PendingGroup.PlayersTurn to listOf("by them, proposed"),
                PendingGroup.Agreed to listOf("by them, proposed"),
                PendingGroup.FriendsTurn to listOf("by me", "by me, proposed"),
            ),
            groups(ana),
        )
        assertEquals(
            mapOf<PendingGroup?, List<String>>(
                PendingGroup.PlayersTurn to listOf("by them", "by them, proposed"),
                PendingGroup.Agreed to listOf("by me, proposed"),
                PendingGroup.FriendsTurn to listOf("by me, proposed"),
            ),
            groups(luis),
        )
        // The one that is Agreed goes on waiting for Ana.
        ana.seeTrades()
        luis.seeTrades()
        runCurrent()
        assertEquals(listOf(2, 2), listOf(ana, luis).map { it.friendNews.value.trades })

        // A request to undo is of who has to answer it.
        assertEquals(AnswerResult.Done, ana.acceptTrade(ana.trades.value!!.single { it.isAgreed }))
        syncAll(luis)
        val accepted = ana.trades.value!!.single { it.state == TradeState.Accepted }
        assertNull(accepted.pendingGroup)
        ana.act(accepted, TradeAction.AskUndo)
        syncAll(ana, luis)
        fun group(mazzo: Mazzo) = mazzo.trades.value!!.single { it.id == accepted.id }.pendingGroup
        assertEquals(listOf(PendingGroup.FriendsTurn, PendingGroup.PlayersTurn), listOf(group(ana), group(luis)))
    }

    @Test
    fun aFriendWithAVersionThatCannotAnswerHasToUpdate() = tradeTest { ana, luis ->
        val accepted = server.acceptedTerms.remove("luis")!!
        propose(ana, gives = "OP01-016" to 1)
        assertTrue(ana.trades.value!!.single().friendHasToUpdate)
        // What an old version of Luis downloads has no trace of it.
        val database = testDatabase()
        val old = mazzo(database, clock = clock, server = server.device(isOld = true))
        old.signIn { GoogleToken("luis", "") }
        runCurrent()
        assertEquals(emptyList(), history(old))

        server.acceptedTerms["luis"] = accepted
        syncAll(ana, luis)
        assertFalse(ana.trades.value!!.single().friendHasToUpdate)
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        syncAll(old)
        assertEquals(1, history(old).size)
        database.close()
    }

    @Test
    fun aTradeIsChangedInTurnsAndMarksWhatIsDifferent() = tradeTest { ana, luis ->
        for (isProposed in listOf(true, false)) {
            if (isProposed) propose(ana, gives = "OP01-016" to 2) else {
                ana.startTrade(ana.friendList.value.single())
                give(ana, "OP01-016", 2)
                ana.recordTrade()
                syncAll(ana)
            }
            syncAll(luis)
            luis.seeTrades()
            assertEquals("gives OP01-016 x2, gets ", differences(ana))

            luis.startChange(luis.trades.value!!.first())
            runCurrent()
            assertEquals("Ana: gave , got OP01-016 x2", draft(luis))
            // Until there is something different.
            assertFalse(luis.tradeDraft.value!!.canBeSent)
            receive(luis, "OP01-016", -1)
            give(luis, "OP01-025", 1)
            // It is not one to record.
            luis.recordTrade()
            assertTrue(luis.tradeDraft.value!!.canBeSent)
            assertEquals(ProposeResult.Done, luis.proposeTrade())
            syncAll(ana)

            assertNull(luis.tradeDraft.value)
            assertEquals("gives OP01-025 x1 (0), gets OP01-016 x1 (2)", differences(luis))
            assertEquals("gives OP01-016 x1 (2), gets OP01-025 x1 (0)", differences(ana))
            // The cards of a recorded one have changed hands, so there is nothing to agree on.
            assertEquals(listOfNotNull(TradeAction.Accept, TradeAction.Agree.takeIf { isProposed }, TradeAction.Decline), actions(ana))
            assertEquals(listOf(TradeAction.Cancel), actions(luis))
            assertEquals(listOf(1, 0), listOf(ana, luis).map { it.friendNews.value.newTrades })
            assertEquals(listOf(1, 0), listOf(ana, luis).map { it.friendNews.value.badge })
            ana.seeTrades()
            // Without the turn there is nothing to change.
            luis.startChange(luis.trades.value!!.first())
            runCurrent()
            assertNull(luis.tradeDraft.value)

            // Only the differences from the version before stay.
            change(ana, "OP01-025" to -1)
            syncAll(luis)
            assertEquals("gives OP01-016 x1, gets OP01-025 x0 (1)", differences(ana))
            assertEquals("gives OP01-025 x0 (1), gets OP01-016 x1", differences(luis))
            assertEquals(1, luis.friendNews.value.newTrades)

            assertEquals(AnswerResult.Done, luis.declineTrade(luis.trades.value!!.first()))
            syncAll(ana)
            assertEquals("gives OP01-016 x1, gets ", differences(ana))
            assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.first(), TradeAction.Delete))
        }
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
    }

    @Test
    fun aChangedTradeIsAcceptedOrCancelledByTheOtherOne() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 2)
        syncAll(luis)
        change(luis, "OP01-016" to -1)
        syncAll(ana)
        assertEquals(AnswerResult.Done, ana.acceptTrade(ana.trades.value!!.single()))
        syncAll(luis)
        assertEquals(listOf("OP01-016 x2"), collection(ana))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))
        assertEquals("gives OP01-016 x1, gets ", differences(ana))

        now += 1.days
        propose(ana, gives = "OP01-016" to 2)
        syncAll(luis)
        change(luis, "OP01-016" to -1)
        assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.first(), TradeAction.Cancel))
        syncAll(ana)
        assertEquals(listOf(1, 1), listOf(ana, luis).map { history(it).size })
    }

    @Test
    fun anAnswerOrAChangeToAnOlderVersionDoesNothing() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        val first = luis.trades.value!!.single()
        // Luis fills in a change, and meanwhile he sends another one from his other phone, which Ana changes too.
        luis.startChange(first)
        receive(luis, "OP01-016", 1)
        val database = testDatabase()
        val other = signedIn(database, "Luis", server.device(), clock)
        syncAll(other)
        change(other, "OP01-016" to 2)
        // It is not news for him.
        assertEquals(0, other.friendNews.value.newTrades)
        syncAll(ana)
        ana.startChange(ana.trades.value!!.single())
        give(ana, "OP01-016", -1)
        assertEquals(ProposeResult.Done, ana.proposeTrade())

        assertEquals(ProposeResult.Changed, luis.proposeTrade())
        runCurrent()
        assertEquals("Ana: gave , got OP01-016 x2", draft(luis))
        assertEquals("gives , gets OP01-016 x2 (3)", differences(luis))
        // It waits for him again, but he did not see this one.
        assertEquals(AnswerResult.Changed, luis.acceptTrade(first))
        assertEquals(AnswerResult.Changed, luis.declineTrade(first))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        database.close()
    }

    @Test
    fun theFirstOfAChangeAndACancellationWins() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        change(luis, "OP01-016" to 1)
        assertEquals(AnswerResult.Changed, ana.act(ana.trades.value!!.single(), TradeAction.Cancel))
        assertEquals(listOf(TradeAction.Accept, TradeAction.Agree, TradeAction.Decline), actions(ana))

        ana.startChange(ana.trades.value!!.single())
        give(ana, "OP01-016", 1)
        assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), TradeAction.Cancel))
        assertEquals(ProposeResult.Changed, ana.proposeTrade())
        assertEquals(emptyList(), history(ana))
    }

    @Test
    fun changingNeedsAConnectionAndCanBeRepeated() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        luis.startChange(luis.trades.value!!.single())
        receive(luis, "OP01-016", 1)
        server.isReachable = false
        assertEquals(ProposeResult.Failed, luis.proposeTrade())
        assertEquals("Ana: gave , got OP01-016 x2", draft(luis))
        assertTrue(luis.trades.value!!.single().waitsForPlayer)
        server.isReachable = true

        // It arrives, but he does not know. A sync may even bring it before he tries again.
        server.whileAnsweringTrade = { error("The connection was lost") }
        assertEquals(ProposeResult.Failed, luis.proposeTrade())
        server.whileAnsweringTrade = {}
        syncAll(luis, ana)
        assertEquals(ProposeResult.Done, luis.proposeTrade())
        runCurrent()
        assertNull(luis.tradeDraft.value)
        assertEquals(2, ana.trades.value!!.single().version)
    }

    @Test
    fun aChangeAsksForNothingThatCannotBeProposedExceptWhatTheFriendHadLeft() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 2)
        // She offered them, and now she keeps the only one that she has.
        ana.keep(setOf(PrintingId("en", "OP01-016")), isKept = true)
        repeat(2) { removeOne(ana, "OP01-016") }
        syncAll(ana, luis)

        luis.startChange(luis.trades.value!!.single())
        runCurrent()
        assertEquals("Ana: gave , got OP01-016 x2 of 1", draft(luis))
        give(luis, "OP01-025", 1)
        with(luis.tradeDraft.value!!) {
            assertFalse(canAdd(received.single(), isGiven = false))
            assertTrue(canBeSent)
        }
        receive(luis, "OP01-016", 1)
        assertFalse(luis.tradeDraft.value!!.canBeSent)
        assertEquals(ProposeResult.Unavailable, luis.proposeTrade())
        receive(luis, "OP01-016", -1)
        assertEquals(ProposeResult.Done, luis.proposeTrade())
        assertEquals("gives OP01-025 x1 (0), gets OP01-016 x2", differences(luis))
    }

    @Test
    fun aRecordedTradeIsCorrectedWithAnyCopies() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana, luis)
        luis.startChange(luis.trades.value!!.single())
        receive(luis, "OP01-016", -1)
        // She does not have it on the phone, and he found it by its name.
        receive(luis, "OP01-040", 2)
        assertTrue(luis.tradeDraft.value!!.let { it.canBeSent && it.canAdd(it.received.single(), isGiven = false) })
        assertEquals(ProposeResult.Done, luis.proposeTrade())
        syncAll(ana)
        assertEquals("gives OP01-040 x2 (0), OP01-016 x0 (1), gets ", differences(ana))
        assertTrue(history(ana).single().contains("by me, pending"))
    }

    @Test
    fun sayingSoundsGoodMakesATradeAgreedAndTheTurnStays() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 2, gets = "OP01-025" to 1)
        syncAll(luis)
        luis.seeTrades()

        assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), TradeAction.Agree))
        syncAll(ana)

        assertEquals(listOf(true, true), listOf(ana, luis).map { it.trades.value!!.single().isAgreed })
        assertEquals(listOf(TradeAction.Accept, TradeAction.Decline), actions(luis))
        assertEquals(listOf(TradeAction.Cancel), actions(ana))
        // It still counts for Luis, and it is news for Ana.
        assertEquals(listOf(1, 0), listOf(ana, luis).map { it.friendNews.value.newTrades })
        assertEquals(listOf(1, 1), listOf(ana, luis).map { it.friendNews.value.trades })
        ana.seeTrades()
        runCurrent()
        assertEquals(listOf(0, 1), listOf(ana, luis).map { it.friendNews.value.trades })
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))

        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        syncAll(ana)
        assertEquals(listOf(false, false), listOf(ana, luis).map { it.trades.value!!.single().isAgreed })
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(luis))
    }

    @Test
    fun anAgreedTradeCanBeChangedDeclinedOrCancelled() = tradeTest { ana, luis ->
        suspend fun agree(mazzo: Mazzo) = assertEquals(AnswerResult.Done, mazzo.act(mazzo.trades.value!!.first(), TradeAction.Agree))
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        agree(luis)
        change(luis, "OP01-016" to 1)
        syncAll(ana)
        assertEquals(listOf(false, false), listOf(ana, luis).map { it.trades.value!!.single().isAgreed })
        // Now it is up to Ana.
        agree(ana)
        syncAll(luis)
        assertTrue(luis.trades.value!!.single().isAgreed)
        assertEquals(AnswerResult.Done, ana.declineTrade(ana.trades.value!!.single()))
        syncAll(luis)
        assertFalse(luis.trades.value!!.single().isAgreed)
        assertEquals(listOf(TradeAction.Delete), actions(luis))
        luis.act(luis.trades.value!!.single(), TradeAction.Delete)

        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        agree(luis)
        // Without having synced, she still cancels it.
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.Cancel))
        syncAll(luis)
        assertEquals(listOf(emptyList(), emptyList()), listOf(ana, luis).map { history(it) })
    }

    @Test
    fun sayingSoundsGoodNeedsAConnectionAndCanBeRepeated() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        val trade = luis.trades.value!!.single()
        server.isReachable = false
        assertEquals(AnswerResult.Failed, luis.act(trade, TradeAction.Agree))
        assertEquals(AnswerResult.Failed, luis.checkTrade(trade).result)
        assertFalse(luis.trades.value!!.single().isAgreed)
        server.isReachable = true

        // It arrives, but he does not know.
        server.whileAnsweringTrade = { error("The connection was lost") }
        assertEquals(AnswerResult.Failed, luis.act(trade, TradeAction.Agree))
        server.whileAnsweringTrade = {}
        assertEquals(AnswerResult.Done, luis.act(trade, TradeAction.Agree))
        runCurrent()
        assertTrue(luis.trades.value!!.single().isAgreed)
    }

    @Test
    fun neitherSoundsGoodNorTheCheckTakeAnotherVersion() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 1)
        syncAll(luis)
        val seen = luis.trades.value!!.single()
        ana.act(ana.trades.value!!.single(), TradeAction.Cancel)

        assertEquals(TradeCheck(AnswerResult.Cancelled), luis.checkTrade(seen))
        assertEquals(emptyList(), history(luis))
        assertEquals(AnswerResult.Cancelled, luis.act(seen, TradeAction.Agree))
    }

    @Test
    fun theCheckNamesTheMissingCopiesAndAcceptingAnywayStopsAt0() = tradeTest { ana, luis ->
        propose(ana, gives = "OP01-016" to 3, gets = "OP01-025" to 2)
        syncAll(luis)
        assertEquals(emptyList(), problems(luis))

        removeOne(ana, "OP01-016")
        syncAll(ana)
        // What Luis has just done counts too, before it syncs by itself.
        removeOne(luis, "OP01-025")
        assertEquals(listOf("gives OP01-025: missing", "gets OP01-016: missing"), problems(luis))

        assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), TradeAction.Agree))
        runCurrent()
        assertEquals(listOf("gives OP01-025: missing", "gets OP01-016: missing"), problems(luis))
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        syncAll(ana)
        assertEquals(listOf("OP01-025 x2"), collection(ana))
        assertEquals(listOf("OP01-016 x3"), collection(luis))
    }

    @Test
    fun theCheckNamesWhatIsKeptOnlySinceTheVersionWasWritten() = tradeTest { ana, luis ->
        suspend fun keep(mazzo: Mazzo, id: String) {
            mazzo.keep(setOf(PrintingId("en", id)), isKept = true)
            syncAll(mazzo)
        }
        own(ana, "OP01-040" to 1)
        keep(ana, "OP01-040")
        ana.startTrade(ana.friendList.value.single(), isProposed = true)
        give(ana, "OP01-016", 1)
        give(ana, "OP01-040", 1)
        receive(ana, "OP01-025", 1)
        assertEquals(ProposeResult.Done, ana.proposeTrade())
        syncAll(luis)
        // She offered it knowing that she keeps it.
        assertEquals(emptyList(), problems(luis))

        keep(ana, "OP01-016")
        keep(luis, "OP01-025")
        assertEquals(listOf("gives OP01-025: kept", "gets OP01-016: kept"), problems(luis))

        // Another version is written knowing it.
        change(luis, "OP01-040" to -1)
        syncAll(ana)
        assertEquals(emptyList(), problems(ana))
    }

    @Test
    fun aRecordedTradeIsCheckedToo() = tradeTest { ana, luis ->
        giveOne(ana)
        repeat(3) { removeOne(ana, "OP01-016") }
        syncAll(ana, luis)
        assertEquals(listOf("gets OP01-016: missing"), problems(luis))
    }

    /** What is wrong with the last Trade before accepting it, first with what the player gives. */
    private suspend fun TestScope.problems(mazzo: Mazzo): List<String> {
        runCurrent()
        val (result, problems) = mazzo.checkTrade(mazzo.trades.value!!.first())
        assertEquals(AnswerResult.Done, result)
        return problems.sortedByDescending { it.isGiven }.map {
            val what = listOfNotNull("missing".takeIf { _ -> it.lacksCopies }, "kept".takeIf { _ -> it.isKept })
            "${if (it.isGiven) "gives" else "gets"} ${it.copies.printing.id}: ${what.joinToString()}"
        }
    }

    /** Sends the last Trade with that change in what the player receives. */
    private suspend fun TestScope.change(mazzo: Mazzo, received: Pair<String, Int>) {
        mazzo.startChange(mazzo.trades.value!!.first())
        receive(mazzo, received.first, received.second)
        assertEquals(ProposeResult.Done, mazzo.proposeTrade())
        runCurrent()
    }

    /** The Copies in the last Trade, each with how many there were before if that is different. */
    private fun TestScope.differences(mazzo: Mazzo): String {
        runCurrent()
        fun text(copies: List<TradedCopies>) =
            copies.joinToString { "${it.printing.id} x${it.quantity}" + if (it.before == null || it.before == it.quantity) "" else " (${it.before})" }
        return with(mazzo.trades.value!!.first()) { "gives ${text(given + noLongerGiven)}, gets ${text(received + noLongerReceived)}" }
    }

    @Test
    fun aWaitingTradeSaysHowManyThePlayerWillHave() = tradeTest { ana, luis ->
        sendOnTheWay(ana, "OP01-025" to 2, "OP01-016" to 4)
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 5)
        give(ana, "OP01-001", 1)
        receive(ana, "OP01-016", 1)
        receive(ana, "OP01-025", 1)
        // While it is filled in, and then in the history.
        val draft = ana.tradeDraft.value!!
        val filledIn = after(draft.given) to after(draft.received)
        ana.recordTrade()
        runCurrent()
        val trade = ana.trades.value!!.single()

        // By Printing, with both sides of OP01-016: 3 - 5 + 1, which is not below 0.
        val expected = listOf("OP01-001 0 (has 0)", "OP01-016 0 (has 3)") to listOf("OP01-016 0 +4", "OP01-025 1 +2")
        assertEquals(expected, filledIn)
        assertEquals(expected, after(trade.given) to after(trade.received))
        // Luis has not noted anything on the way, and sees his own numbers: he had no OP01-016 to give, and 5 come.
        syncAll(ana, luis)
        assertEquals(listOf("OP01-016 4 (has 0)", "OP01-025 1"), after(luis.trades.value!!.single().given))

        // An accepted one has none, also while it waits to be undone.
        assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
        syncAll(ana)
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.AskUndo))
        runCurrent()
        val accepted = ana.trades.value!!.single()
        assertTrue((accepted.given + accepted.received).all { it.willHave == null && it.onlyHas == null && it.onTheWay == 0 })
    }

    @Test
    fun thePicturesStartWithWhatIsLackingAndWhatChanged() = tradeTest { ana, luis ->
        own(ana, "OP01-001" to 1, "OP01-040" to 1, "OP01-075" to 3)
        syncAll(ana, luis)
        luis.startTrade(luis.friendList.value.single(), isProposed = true)
        receive(luis, "OP01-001", 1)
        receive(luis, "OP01-016", 1)
        receive(luis, "OP01-040", 1)
        receive(luis, "OP01-075", 3)
        assertEquals(ProposeResult.Done, luis.proposeTrade())
        syncAll(ana)
        ana.startChange(ana.trades.value!!.single())
        runCurrent()
        give(ana, "OP01-016", 1)
        give(ana, "OP01-040", -1)
        give(ana, "OP01-075", -1)
        assertEquals(ProposeResult.Done, ana.proposeTrade())
        runCurrent()
        // She has 1 Copy left of the 2 that she gives.
        removeOne(ana, "OP01-016")
        removeOne(ana, "OP01-016")
        own(ana, "OP01-025" to 1)
        val trade = ana.trades.value!!.single()

        assertEquals(TradeChanges(new = 0, otherQuantity = 2, takenOut = 1), trade.changes)
        assertEquals("OP01-016 x2, OP01-075 x2, OP01-001 x1 +0", pictures(trade.given, places = 3))
        assertEquals("OP01-016 x2 +3", pictures(trade.given, places = 2))
    }

    @Test
    fun theLastPlaceSaysHowManyCopiesDoNotFit() = tradeTest { ana, _ ->
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-001", 2)
        give(ana, "OP01-016", 1)
        give(ana, "OP01-025", 3)
        give(ana, "OP01-040", 4)
        ana.recordTrade()
        runCurrent()
        val given = ana.trades.value!!.single().given

        // She lacks all but OP01-016, so it goes last.
        assertEquals("OP01-001 x2, OP01-025 x3, OP01-040 x4, OP01-016 x1 +0", pictures(given, places = 4))
        assertEquals("OP01-001 x2, OP01-025 x3 +5", pictures(given, places = 3))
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

    /** Fills in a Trade to propose it to the only Friend. */
    private suspend fun TestScope.start(mazzo: Mazzo, gives: Pair<String, Int>? = null, gets: Pair<String, Int>? = null) {
        mazzo.startTrade(mazzo.friendList.value.single(), isProposed = true)
        gives?.let { (id, copies) -> give(mazzo, id, copies) }
        gets?.let { (id, copies) -> receive(mazzo, id, copies) }
        runCurrent()
    }

    private suspend fun TestScope.propose(mazzo: Mazzo, gives: Pair<String, Int>? = null, gets: Pair<String, Int>? = null) {
        start(mazzo, gives, gets)
        assertEquals(ProposeResult.Done, mazzo.proposeTrade())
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
        return luis.duplicatesOf(luis.trades.value!!.single { it.waitsForPlayer })
    }

    private suspend fun Mazzo.retired(id: String): Printing =
        search("OP01-016").first().printing.copy(id = id, isRetired = true)

    private fun TestScope.collection(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.collection.value!!.flatMap { it.copiesByPrinting }.filter { it.quantity > 0 }.map { "${it.printing.id} x${it.quantity}" }
    }

    private fun after(side: List<TradedCopies>) = side.map {
        "${it.printing.id} ${it.willHave}" + (if (it.onTheWay > 0) " +${it.onTheWay}" else "") + (it.onlyHas?.let { has -> " (has $has)" } ?: "")
    }

    private fun pictures(side: List<TradedCopies>, places: Int) =
        side.pictures(places).let { (shown, left) -> "${text(shown.map { it.copy(inCollection = it.quantity) })} +$left" }

    private fun text(copies: List<TradedCopies>) =
        copies.joinToString { "${it.printing.id} x${it.quantity}" + if (it.isShort) " of ${it.inCollection}" else "" }

    private fun draft(mazzo: Mazzo) =
        mazzo.tradeDraft.value!!.let { "${it.other.name}: gave ${text(it.given)}, got ${text(it.received)}" }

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
                Undo.Ended -> ""
                Undo.ByPlayer -> ", undone by me"
                Undo.ByFriend -> ", undone by them"
            }
            val state = when {
                !it.isSent -> ", not sent"
                it.state == TradeState.Accepted -> ""
                else -> ", ${it.state.name.lowercase()}"
            }
            val by = (if (it.isProposed) "proposed " else "") + (if (it.isMine) "by me" else "by them") + state + undo
            "${it.friendName} ${Instant.fromEpochMilliseconds(it.date).toString().take(10)} $by: gave ${text(it.given)}, got ${text(it.received)}"
        }
    }
}
