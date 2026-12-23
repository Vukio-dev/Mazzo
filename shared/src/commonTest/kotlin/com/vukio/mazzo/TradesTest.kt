package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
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
    fun aTradeInBothDirectionsChangesBothCollectionsAndIsInBothHistories() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 2)
        receive(ana, "OP01-025", 1)
        ana.recordTrade()
        syncAll(ana, luis)

        assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(luis))
        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x2, got OP01-025 x1"), history(ana))
        assertEquals(listOf("Ana 2026-12-23 by them: gave OP01-025 x1, got OP01-016 x2"), history(luis))
        // And what Ana sees of Luis is up to date.
        assertEquals(listOf("OP01-016", "OP01-025"), ana.friendCollection("luis").first().map { it.card.number })
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), server.collection("ana"))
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
        assertEquals(listOf("OP01-025 x5"), collection(ana))
        syncAll(ana, luis)

        assertEquals(listOf("OP01-025 x5"), collection(ana))
        assertEquals(listOf("OP01-016 x4"), collection(luis))
        assertEquals(listOf("Ana 2026-12-23 by them: gave OP01-025 x5 of 2, got OP01-016 x4 of 3"), history(luis))
    }

    @Test
    fun theServerSaysHowManyWereRemoved() = tradeTest { ana, luis ->
        // Ana's phone does not know it.
        luis.removeOne(luis.collection.value!!.single().copiesByPrinting.single())
        runCurrent()
        luis.sync()

        ana.startTrade(ana.friendList.value.single())
        receive(ana, "OP01-025", 2)
        ana.recordTrade()
        assertEquals(listOf("Luis 2026-12-23 by me, not sent: gave , got OP01-025 x2"), history(ana))
        syncAll(ana, luis)

        assertEquals(listOf("Luis 2026-12-23 by me: gave , got OP01-025 x2 of 1"), history(ana))
        assertEquals(emptyList(), collection(luis))
    }

    @Test
    fun anOfflineTradeWaitsAndIsSentOnce() = tradeTest { ana, luis ->
        server.isReachable = false
        giveOne(ana)
        ana.sync()

        assertEquals(listOf("OP01-016 x2"), collection(ana))
        assertEquals(listOf("Luis 2026-12-23 by me, not sent: gave OP01-016 x1, got "), history(ana))
        assertTrue(ana.hasUnsyncedChanges.value)

        server.isReachable = true
        server.losesAnswers = true
        ana.sync()
        server.losesAnswers = false
        syncAll(ana, luis)

        assertEquals(listOf("OP01-016 x2"), collection(ana))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))
        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x1, got "), history(ana))
        assertFalse(ana.hasUnsyncedChanges.value)
    }

    @Test
    fun anUnsentTradeCanBeDeletedWhichReversesIt() = tradeTest { ana, luis ->
        server.isReachable = false
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 5)
        receive(ana, "OP01-025", 1)
        ana.recordTrade()
        // In between she edits by hand.
        own(ana, "OP01-040" to 1, "OP01-016" to 1)
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1", "OP01-040 x1"), collection(ana))

        ana.deleteTrade(ana.trades.value!!.single())
        assertEquals(listOf("OP01-016 x4", "OP01-040 x1"), collection(ana))
        assertEquals(emptyList(), history(ana))

        server.isReachable = true
        syncAll(ana, luis)
        assertEquals(listOf("OP01-016 x4", "OP01-040 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x4", "OP01-040 x1"), server.collection("ana"))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(emptyList(), history(luis))
    }

    @Test
    fun deletingTradesThatDependOnEachOtherLeavesNothingBehind() = tradeTest { ana, luis ->
        for (deletedFirst in listOf(0, 1)) {
            server.isReachable = false
            ana.startTrade(ana.friendList.value.single())
            receive(ana, "OP01-025", 2)
            ana.recordTrade()
            runCurrent()
            now += 1.minutes
            ana.startTrade(ana.friendList.value.single())
            give(ana, "OP01-025", 2)
            ana.recordTrade()
            assertEquals(listOf("OP01-016 x3"), collection(ana))

            ana.deleteTrade(ana.trades.value!![deletedFirst])
            runCurrent()
            ana.deleteTrade(ana.trades.value!!.single())
            assertEquals(listOf("OP01-016 x3"), collection(ana))
            assertEquals(emptyList(), history(ana))
        }
        server.isReachable = true
        syncAll(ana, luis)
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun aTradeRecordedDuringASyncIsReversedToWhatTheServerHas() = tradeTest { ana, _ ->
        val database = testDatabase()
        val other = signedIn(database, "Ana", server.device(), clock)
        other.sync()
        runCurrent()
        ana.collection.value!!.single().copiesByPrinting.single().let { copies -> repeat(3) { ana.removeOne(copies) } }
        runCurrent()
        ana.sync()

        server.whileAnswering = {
            server.whileAnswering = {}
            other.startTrade(other.friendList.value.single())
            give(other, "OP01-016", 2)
            other.recordTrade()
            runCurrent()
            server.isReachable = false
        }
        other.sync()
        assertEquals(emptyList(), collection(other))
        other.deleteTrade(other.trades.value!!.single())

        assertEquals(emptyList(), collection(other))
        database.close()
    }

    @Test
    fun aTradeDeletedAfterItReachedTheServerComesBack() = tradeTest { ana, luis ->
        server.losesAnswers = true
        giveOne(ana)
        ana.sync()
        ana.deleteTrade(ana.trades.value!!.single())
        assertEquals(listOf("OP01-016 x3"), collection(ana))

        server.losesAnswers = false
        syncAll(ana, luis)

        // Because Luis has it.
        assertEquals(listOf("OP01-016 x2"), collection(ana))
        assertEquals(1, history(ana).size)
        assertEquals(1, history(luis).size)

        // Too late to delete it.
        ana.deleteTrade(ana.trades.value!!.single())
        assertEquals(listOf("OP01-016 x2"), collection(ana))
    }

    @Test
    fun aTradeWithAFormerFriendIsReversedAndStopsNothingElse() = tradeTest { ana, luis ->
        server.isReachable = false
        giveOne(ana)
        own(ana, "OP01-040" to 1)
        server.isReachable = true
        luis.endFriendship(luis.friendList.value.single())
        syncAll(ana, luis)

        assertEquals(listOf("OP01-016 x3", "OP01-040 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x3", "OP01-040 x1"), server.collection("ana"))
        assertEquals(emptyList(), history(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertFalse(ana.hasUnsyncedChanges.value)
    }

    @Test
    fun aRejectedTradeIsListedUntilThePlayerHasSeenIt() = tradeTest { ana, luis ->
        server.isReachable = false
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 2)
        receive(ana, "OP01-025", 1)
        ana.recordTrade()
        runCurrent()
        now += 1.minutes
        giveOne(ana)
        server.isReachable = true
        luis.endFriendship(luis.friendList.value.single())
        syncAll(ana, luis)
        ana.sync()

        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(emptyList(), history(ana))
        assertEquals("Trade with Luis: gave OP01-016 x1, got ", rejection(ana))
        ana.closeRejection(ana.rejection.value!!)
        assertEquals("Trade with Luis: gave OP01-016 x2, got OP01-025 x1", rejection(ana))
        ana.closeRejection(ana.rejection.value!!)
        assertNull(rejection(ana))
        assertEquals(emptyList(), history(ana))
    }

    @Test
    fun eitherFriendCanUndoATrade() = tradeTest { ana, luis ->
        for (who in listOf(ana, luis)) {
            ana.startTrade(ana.friendList.value.single())
            give(ana, "OP01-016", 4)
            receive(ana, "OP01-025", 1)
            ana.recordTrade()
            syncAll(ana, luis)
            assertEquals(listOf("OP01-025 x1"), collection(ana))
            now += 400.days

            who.undoTrade(who.trades.value!!.first())
            syncAll(who, ana, luis)

            // Only the 3 that she had come back.
            assertEquals(listOf("OP01-016 x3"), collection(ana))
            assertEquals(listOf("OP01-025 x2"), collection(luis))
        }
        val copies = "gave OP01-016 x4 of 3, got OP01-025 x1"
        assertEquals(
            listOf("Luis 2028-01-27 by me, undone by them: $copies", "Luis 2026-12-23 by me, undone by me: $copies"), history(ana),
        )
        assertEquals(listOf(Undone.ByPlayer, Undone.ByFriend), luis.trades.value!!.map { it.undone })
    }

    @Test
    fun anOfflineUndoChangesTheCollectionAtOnceAndCountsOnce() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana, luis)
        server.isReachable = false
        ana.undoTrade(ana.trades.value!!.single())
        // A second tap does nothing more.
        ana.undoTrade(ana.trades.value!!.single())
        ana.sync()

        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("Luis 2026-12-23 by me, undone but not sent: gave OP01-016 x1, got "), history(ana))
        assertFalse(ana.trades.value!!.single().canBeUndone)
        // It is not the way to take the undo back.
        ana.deleteTrade(ana.trades.value!!.single())
        assertEquals(listOf("OP01-016 x3"), collection(ana))

        server.isReachable = true
        server.losesAnswers = true
        ana.sync()
        server.losesAnswers = false
        syncAll(ana, luis)

        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(listOf("Luis 2026-12-23 by me, undone by me: gave OP01-016 x1, got "), history(ana))
        assertFalse(ana.hasUnsyncedChanges.value)
    }

    @Test
    fun theGiverGetsItBackEvenIfTheReceiverPassedItOn() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana, luis)
        luis.removeOne(luis.collection.value!!.flatMap { it.copiesByPrinting }.single { it.printing.id == "OP01-016" })
        runCurrent()

        luis.undoTrade(luis.trades.value!!.single())
        syncAll(luis, ana)

        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun undoingAPrintingThatMovedInBothDirectionsLeavesNoneExtra() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 2)
        receive(ana, "OP01-016", 1)
        ana.recordTrade()
        syncAll(ana, luis)
        server.isReachable = false
        luis.undoTrade(luis.trades.value!!.single())
        assertEquals(listOf("OP01-025 x2"), collection(luis))

        server.isReachable = true
        syncAll(luis, ana)
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(listOf("OP01-016 x3"), collection(ana))
    }

    @Test
    fun onlyTheFirstUndoCounts() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana, luis)
        server.isReachable = false
        ana.undoTrade(ana.trades.value!!.single())
        luis.undoTrade(luis.trades.value!!.single())
        runCurrent()
        server.isReachable = true
        syncAll(luis, ana, luis)

        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
        assertEquals(listOf("Luis 2026-12-23 by me, undone by them: gave OP01-016 x1, got "), history(ana))
        assertNull(rejection(ana))
    }

    @Test
    fun anUndoMadeWhileTheFriendsArrivesCountsOnce() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana, luis)
        luis.undoTrade(luis.trades.value!!.single())
        syncAll(luis)
        server.whileAnswering = {
            server.whileAnswering = {}
            ana.undoTrade(ana.trades.value!!.single())
            runCurrent()
        }
        syncAll(ana)
        ana.sync()

        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-016 x3"), server.collection("ana"))
        assertFalse(ana.hasUnsyncedChanges.value)
    }

    @Test
    fun aDownloadDoesNotHideAnUndoNotSentYet() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana)
        // Deleting one makes the next sync download every Trade.
        server.isReachable = false
        giveOne(ana)
        ana.deleteTrade(ana.trades.value!!.single { !it.isSent })
        runCurrent()
        server.isReachable = true
        server.whileAnswering = {
            server.whileAnswering = {}
            ana.undoTrade(ana.trades.value!!.single())
            runCurrent()
            server.isReachable = false
        }
        ana.sync()

        assertEquals(listOf("Luis 2026-12-23 by me, undone but not sent: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf("OP01-016 x3"), collection(ana))

        server.isReachable = true
        syncAll(ana, luis)
        assertEquals(listOf("OP01-016 x3"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
    }

    @Test
    fun anUndoWithAFormerFriendIsRejectedAndTheTradeStaysAsItWas() = tradeTest { ana, luis ->
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 2)
        receive(ana, "OP01-025", 2)
        ana.recordTrade()
        syncAll(ana, luis)
        server.isReachable = false
        ana.undoTrade(ana.trades.value!!.single())
        own(ana, "OP01-040" to 1)
        server.isReachable = true
        luis.endFriendship(luis.friendList.value.single())
        syncAll(ana, luis)

        val collection = listOf("OP01-016 x1", "OP01-025 x2", "OP01-040 x1")
        assertEquals(collection, collection(ana))
        assertEquals(collection, server.collection("ana"))
        val copies = "gave OP01-016 x2, got OP01-025 x2"
        assertEquals("Undo with Luis: $copies", rejection(ana))
        assertEquals(listOf("Luis 2026-12-23 by me: $copies"), history(ana))
        assertFalse(ana.hasUnsyncedChanges.value)
        ana.closeRejection(ana.rejection.value!!)
        assertNull(rejection(ana))
        assertEquals(listOf("Luis 2026-12-23 by me: $copies"), history(ana))

        // Nor can it be asked again, until they are Friends again.
        assertFalse(ana.trades.value!!.single().canBeUndone)
        ana.undoTrade(ana.trades.value!!.single())
        assertEquals(collection, collection(ana))
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        syncAll(ana, luis)
        assertTrue(ana.trades.value!!.single().canBeUndone)
        ana.undoTrade(ana.trades.value!!.single())
        syncAll(ana, luis)
        assertEquals(listOf("OP01-016 x3", "OP01-040 x1"), collection(ana))
        assertEquals(listOf("OP01-025 x2"), collection(luis))
    }

    @Test
    fun aRejectedUndoIsReversedToWhatTheServerHas() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana, luis)
        val database = testDatabase()
        val other = signedIn(database, "Luis", server.device(), clock)
        // He passes it on, and his other phone does not know it yet.
        luis.removeOne(luis.collection.value!!.flatMap { it.copiesByPrinting }.single { it.printing.id == "OP01-016" })
        runCurrent()
        luis.sync()

        server.whileAnswering = {
            server.whileAnswering = {}
            other.undoTrade(other.trades.value!!.single())
            runCurrent()
        }
        other.sync()
        ana.endFriendship(ana.friendList.value.single())
        other.sync()

        assertEquals("Undo with Ana: gave , got OP01-016 x1", rejection(other))
        assertEquals(listOf("OP01-025 x2"), collection(other))
        database.close()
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
        giveOne(ana)
        ana.sync()
        server.isReachable = false
        ana.undoTrade(ana.trades.value!!.single())
        runCurrent()
        server.isReachable = true
        luis.sync()
        luis.endFriendship(luis.friendList.value.single())
        syncAll(ana)

        val reopened = mazzo(databases[0], server = device, clock = clock)
        assertEquals("Undo with Luis: gave OP01-016 x1, got ", rejection(reopened))
        databases.forEach { it.close() }
    }

    @Test
    fun theSameTradeRecordedByBothCountsOnce() = tradeTest { ana, luis ->
        val before = bothRecord(ana, luis)

        assertEquals("gave OP01-016 x1, got OP01-025 x1 / Luis: gave OP01-016 x1, got ", duplicate(ana))
        assertNull(duplicate(luis))
        assertEquals(before, history(luis))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))
        // What she edits meanwhile syncs.
        own(ana, "OP01-040" to 1)
        syncAll(ana)
        assertEquals(listOf("OP01-016 x2", "OP01-040 x1"), server.collection("ana"))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1", "OP01-040 x1"), collection(ana))

        ana.discardDuplicate(ana.possibleDuplicate.value!!)
        assertEquals(listOf("OP01-016 x2", "OP01-040 x1"), collection(ana))
        syncAll(ana, luis, ana)

        assertNull(duplicate(ana))
        assertFalse(ana.hasUnsyncedChanges.value)
        assertEquals(listOf("Luis 2026-12-23 by them: gave OP01-016 x1, got "), history(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-040 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-040 x1"), server.collection("ana"))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x2"), collection(luis))
    }

    @Test
    fun aTradeThatIsNotTheSameAppliesToo() = tradeTest { ana, luis ->
        bothRecord(ana, luis)

        // No need to sync by hand.
        ana.keepBoth(ana.possibleDuplicate.value!!)
        runCurrent()
        assertNull(duplicate(ana))
        syncAll(luis)

        assertFalse(ana.hasUnsyncedChanges.value)
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(luis))
        assertEquals(2, history(ana).size)
        assertEquals(2, history(luis).size)
    }

    @Test
    fun anEditThatDependsOnADiscardedTradeIsNotLost() = editAfterAHeldTrade(isSame = true, "OP01-016 x2")

    @Test
    fun anEditThatDependsOnATradeKeptApartIsNotLost() = editAfterAHeldTrade(isSame = false, "OP01-016 x1")

    private fun editAfterAHeldTrade(isSame: Boolean, left: String) = tradeTest { ana, luis ->
        luis.startTrade(luis.friendList.value.single())
        receive(luis, "OP01-016", 1)
        luis.recordTrade()
        syncAll(luis)
        server.isReachable = false
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 1)
        receive(ana, "OP01-025", 1)
        ana.recordTrade()
        runCurrent()
        // She passes on what she got.
        ana.removeOne(ana.collection.value!!.flatMap { it.copiesByPrinting }.single { it.printing.id == "OP01-025" })
        runCurrent()
        server.isReachable = true
        syncAll(ana)
        assertEquals(listOf("OP01-016 x1"), collection(ana))

        ana.possibleDuplicate.value!!.let { if (isSame) ana.discardDuplicate(it) else ana.keepBoth(it) }
        runCurrent()
        syncAll(ana)
        assertEquals(listOf(left), collection(ana))
        assertEquals(listOf(left), server.collection("ana"))
    }

    @Test
    fun theAnswerWaitsForAConnection() = tradeTest { ana, luis ->
        bothRecord(ana, luis)
        server.isReachable = false
        ana.keepBoth(ana.possibleDuplicate.value!!)
        syncAll(ana)
        assertNull(duplicate(ana))

        server.isReachable = true
        syncAll(ana, luis)

        assertNull(duplicate(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(luis))
    }

    @Test
    fun anAnswerDuringASyncIsNotAskedAgain() = tradeTest { ana, luis ->
        bothRecord(ana, luis)
        server.whileAnswering = {
            server.whileAnswering = {}
            ana.keepBoth(ana.possibleDuplicate.value!!)
            runCurrent()
            // The sync that sends the answer waits for this one.
            server.isReachable = false
        }
        syncAll(ana)

        assertNull(duplicate(ana))
        server.isReachable = true
        syncAll(ana, luis)
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(luis))
    }

    @Test
    fun aTradeIsAskedAboutForEachOneItMayBe() = tradeTest { ana, luis ->
        luis.startTrade(luis.friendList.value.single())
        receive(luis, "OP01-016", 2)
        luis.recordTrade()
        runCurrent()
        now += 1.minutes
        bothRecord(ana, luis)

        assertEquals("gave OP01-016 x1 of 0, got OP01-025 x1 / Luis: gave OP01-016 x1, got ", duplicate(ana))
        ana.keepBoth(ana.possibleDuplicate.value!!)
        assertEquals("gave OP01-016 x1 of 0, got OP01-025 x1 / Luis: gave OP01-016 x2, got ", duplicate(ana))
        ana.keepBoth(ana.possibleDuplicate.value!!)
        assertNull(duplicate(ana))
        assertEquals(3, history(ana).size)
        assertTrue(ana.trades.value!!.all { it.isSent })
    }

    @Test
    fun aHeldTradeAppliesOnceTheOtherIsUndone() = tradeTest { ana, luis ->
        bothRecord(ana, luis)
        luis.undoTrade(luis.trades.value!!.single())
        syncAll(luis, ana, luis)

        assertNull(duplicate(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(ana))
        assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), collection(luis))
    }

    @Test
    fun aHeldTradeIsRejectedOnceTheyAreNotFriends() = tradeTest { ana, luis ->
        bothRecord(ana, luis)
        luis.endFriendship(luis.friendList.value.single())
        syncAll(ana)

        assertNull(duplicate(ana))
        assertEquals("Trade with Luis: gave OP01-016 x1, got OP01-025 x1", rejection(ana))
        assertEquals(listOf("OP01-016 x2"), collection(ana))
    }

    @Test
    fun aHeldTradeWaitsUntilTheAppOpensAgain() = runTest {
        val databases = List(2) { testDatabase() }
        val device = server.device()
        val ana = signedIn(databases[0], "Ana", device, clock)
        val luis = signedIn(databases[1], "Luis", server.device(), clock)
        own(ana, "OP01-016" to 3)
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        syncAll(ana, luis, ana)
        bothRecord(ana, luis)
        server.isReachable = false

        val reopened = mazzo(databases[0], server = device, clock = clock)
        assertEquals("gave OP01-016 x1, got OP01-025 x1 of 0 / Luis: gave OP01-016 x1, got ", duplicate(reopened))
        assertEquals(1, history(luis).size)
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

        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x1, got "), history(other))

        other.signOut()
        assertEquals(emptyList(), history(other))
        database.close()
    }

    @Test
    fun aTradeStaysAfterTheFriendshipEnds() = tradeTest { ana, luis ->
        giveOne(ana)
        syncAll(ana, luis)

        // It also closes a Trade being recorded.
        ana.startTrade(ana.friendList.value.single())
        ana.endFriendship(ana.friendList.value.single())
        luis.changeName("Lucho")
        syncAll(ana, luis)

        assertEquals(Tab.Collection, ana.navigation.value.screen)
        assertEquals(listOf("Luis 2026-12-23 by me: gave OP01-016 x1, got "), history(ana))
    }

    /** Ana has 3 Copies of OP01-016 and Luis 2 of OP01-025. */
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
        mazzo.changeTrade(isGiven, mazzo.search(id).first { it.printing.id == id }.printing, copies)
        runCurrent()
    }

    private suspend fun TestScope.giveOne(ana: Mazzo) {
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 1)
        ana.recordTrade()
        runCurrent()
    }

    /**
     * Luis records that Ana gave him a Copy, and so does Ana, with one that she got too. She syncs last. Returns the
     * history of Luis.
     */
    private suspend fun TestScope.bothRecord(ana: Mazzo, luis: Mazzo): List<String> {
        luis.startTrade(luis.friendList.value.single())
        receive(luis, "OP01-016", 1)
        luis.recordTrade()
        syncAll(luis)
        ana.startTrade(ana.friendList.value.single())
        give(ana, "OP01-016", 1)
        receive(ana, "OP01-025", 1)
        ana.recordTrade()
        syncAll(ana, luis)
        return history(luis)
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
            "${if (it.isSent) "Undo" else "Trade"} with ${it.friendName}: gave ${text(it.given)}, got ${text(it.received)}"
        }
    }

    /** What Ana recorded and what the Friend did. */
    private fun TestScope.duplicate(mazzo: Mazzo): String? {
        runCurrent()
        fun moved(trade: Trade) = "gave ${text(trade.given)}, got ${text(trade.received)}"
        return mazzo.possibleDuplicate.value?.let { (mine, other) -> "${moved(mine)} / ${other.friendName}: ${moved(other)}" }
    }

    private fun TestScope.history(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.trades.value!!.map {
            val undone = when (it.undone) {
                null -> ""
                Undone.NotSent -> ", undone but not sent"
                Undone.ByPlayer -> ", undone by me"
                Undone.ByFriend -> ", undone by them"
            }
            val by = (if (it.isMine) "by me" else "by them") + (if (it.isSent) "" else ", not sent") + undone
            "${it.friendName} ${Instant.fromEpochMilliseconds(it.date).toString().take(10)} $by: gave ${text(it.given)}, got ${text(it.received)}"
        }
    }
}
