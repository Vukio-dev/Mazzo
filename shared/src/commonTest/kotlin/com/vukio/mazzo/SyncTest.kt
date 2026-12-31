package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Accounts, the Collection and the Decks on several phones, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncTest {
    private val server = SimulatedServer()

    @Test
    fun signingInToAnEmptyAccountUploadsTheCollectionAndOtherPhonesGetIt() = syncTest {
        val first = phone()
        own(first.mazzo, "OP01-016" to 2, "OP01-025" to 1)

        assertEquals(SignInResult.Done, signIn(first))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), server.collection("ana"))

        val second = phone()
        signIn(second)
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(second))
    }

    @Test
    fun editsMadeOfflineOnTwoPhonesAddUp() = syncTest {
        val (first, second) = twoPhonesWith("OP01-016" to 2)

        server.isReachable = false
        own(first.mazzo, "OP01-016" to 1)
        first.mazzo.sync()
        own(second.mazzo, "OP01-016" to 1, "OP01-025" to 1)
        second.mazzo.sync()
        assertEquals(listOf("OP01-016 x3"), collection(first))
        assertEquals(SyncState.Unreachable, first.mazzo.syncState.value)

        server.isReachable = true
        first.mazzo.sync()
        second.mazzo.sync()
        first.mazzo.sync()
        for (phone in listOf(first, second)) {
            assertEquals(listOf("OP01-016 x4", "OP01-025 x1"), collection(phone))
            assertEquals(SyncState.Synced, phone.mazzo.syncState.value)
        }
    }

    @Test
    fun aLostAnswerNeverCountsTwice() = syncTest {
        val phone = phone()
        own(phone.mazzo, "OP01-016" to 2)

        // While it uploads the Collection for the first time.
        server.losesAnswers = true
        assertEquals(SignInResult.Done, signIn(phone))
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
        server.losesAnswers = false
        own(phone.mazzo, "OP01-016" to 1)
        phone.mazzo.sync()
        assertEquals(listOf("OP01-016 x3"), server.collection("ana"))

        // And later.
        server.losesAnswers = true
        own(phone.mazzo, "OP01-016" to 1)
        phone.mazzo.sync()
        server.losesAnswers = false
        phone.mazzo.sync()
        assertEquals(listOf("OP01-016 x4"), server.collection("ana"))
        assertEquals(listOf("OP01-016 x4"), collection(phone))
    }

    @Test
    fun anEditMadeDuringASyncIsKeptAndSentLater() = syncTest {
        val (first, second) = twoPhonesWith("OP01-016" to 1)
        own(first.mazzo, "OP01-016" to 1)

        server.whileAnswering = {
            server.whileAnswering = {}
            own(first.mazzo, "OP01-016" to 1)
            // So that another sync does not correct it before it is checked.
            server.isReachable = false
        }
        first.mazzo.sync()
        assertEquals(listOf("OP01-016 x3"), collection(first))

        server.isReachable = true
        first.mazzo.sync()
        second.mazzo.sync()
        assertEquals(listOf("OP01-016 x3"), collection(second))
    }

    @Test
    fun theSameCopyRemovedOnTwoPhonesNeverLeavesFewerThanNone() = syncTest {
        val (first, second) = twoPhonesWith("OP01-016" to 1)

        // Two taps on one Copy, as when tapping fast.
        val copies = copies(first, "OP01-016")
        repeat(2) { first.mazzo.removeOne(copies) }
        second.mazzo.removeOne(copies(second, "OP01-016"))
        first.mazzo.sync()
        second.mazzo.sync()
        own(first.mazzo, "OP01-016" to 1)
        first.mazzo.sync()
        second.mazzo.sync()

        assertEquals(listOf("OP01-016 x1"), collection(first))
        assertEquals(listOf("OP01-016 x1"), collection(second))
    }

    @Test
    fun undoingReachesTheOtherPhones() = syncTest {
        val (first, second) = twoPhonesWith("OP01-016" to 1)

        first.mazzo.removeOne(copies(first, "OP01-016"))
        runCurrent()
        repeat(2) { first.mazzo.undoRemoving(copies(first, "OP01-016")) }
        own(first.mazzo, "OP01-025" to 3)
        first.mazzo.undoEmptying()
        first.mazzo.sync()
        second.mazzo.sync()

        assertEquals(listOf("OP01-016 x1"), collection(second))
    }

    @Test
    fun itSyncsWhenTheAppOpensAfterAnEditAndWhenTheConnectionReturns() = syncTest {
        val connection = MutableStateFlow(Connection.WiFi)
        val phone = phone(connection)
        phone.mazzo.opened()
        own(phone.mazzo, "OP01-016" to 1)
        advanceTimeBy(1.seconds)
        assertEquals(0, server.syncs, "Without an account")
        signIn(phone)
        phone.mazzo.closed()
        runCurrent()

        fun syncsAfter(action: () -> Unit): Int {
            val before = server.syncs
            action()
            advanceTimeBy(5.seconds)
            return server.syncs - before
        }
        assertEquals(1, syncsAfter { phone.mazzo.opened() })
        // Several taps in a row travel together.
        val copies = copies(phone, "OP01-016")
        assertEquals(1, syncsAfter { repeat(3) { phone.mazzo.addOne(copies) } })
        assertEquals(listOf("OP01-016 x4"), server.collection("ana"))
        assertEquals(0, syncsAfter { connection.value = Connection.None })
        assertEquals(1, syncsAfter { connection.value = Connection.WiFi })
        assertEquals(0, syncsAfter { connection.value = Connection.Mobile }, "It never went")

        phone.mazzo.closed()
        connection.value = Connection.None
        assertEquals(0, syncsAfter { connection.value = Connection.WiFi }, "With the app closed")
    }

    @Test
    fun itStillSyncsWhenAShortcutOpensTheAppAgainBeforeItCloses() = syncTest {
        val connection = MutableStateFlow(Connection.WiFi)
        val phone = phone(connection)
        signIn(phone)
        phone.mazzo.opened()
        phone.mazzo.opened()
        phone.mazzo.closed()
        connection.value = Connection.None
        runCurrent()

        val before = server.syncs
        connection.value = Connection.WiFi
        runCurrent()
        assertEquals(1, server.syncs - before)
    }

    @Test
    fun aPhoneOpenedWithoutAConnectionSyncsWhenItReturns() = syncTest {
        val connection = MutableStateFlow(Connection.None)
        val phone = phone(connection)
        signIn(phone)
        phone.mazzo.opened()
        runCurrent()

        val before = server.syncs
        connection.value = Connection.WiFi
        runCurrent()

        assertEquals(1, server.syncs - before)
    }

    @Test
    fun withCopiesInBothPlacesNothingIsUploadedOrDeleted() = syncTest {
        val first = phone()
        own(first.mazzo, "OP01-016" to 2)
        signIn(first)
        val second = phone()
        own(second.mazzo, "OP01-025" to 1)

        signIn(second)
        own(second.mazzo, "OP01-025" to 1)
        advanceTimeBy(5.seconds)
        second.mazzo.sync()

        assertEquals(SyncState.Refused, second.mazzo.syncState.value)
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
        assertEquals(listOf("OP01-025 x2"), collection(second))

        // Without Copies of its own there is nothing to choose.
        val third = phone()
        signIn(third)
        assertEquals(listOf("OP01-016 x2"), collection(third))
    }

    @Test
    fun aSlowRefusalIsNotAskedForAgain() = syncTest {
        twoPhonesWith("OP01-016" to 2)
        val third = phone()
        own(third.mazzo, "OP01-025" to 1)
        server.whileAnswering = { delay(3.seconds) }

        val before = server.syncs
        signIn(third)
        advanceTimeBy(60.seconds)

        assertEquals(SyncState.Refused, third.mazzo.syncState.value)
        // The refusal, and reading how many Copies the account has.
        assertEquals(2, server.syncs - before)
    }

    @Test
    fun withCopiesInBothPlacesThePlayerCanAddThemUp() = syncTest {
        val (first, second) = twoPhonesWithDifferentCopies()
        assertEquals(JoinChoice(phone = Amounts(copies = 4, decks = 0), account = Amounts(copies = 2, decks = 0)), second.mazzo.joinChoice.value)

        // Interrupted after the server counted them, and tapped twice.
        server.losesAnswers = true
        repeat(2) { second.mazzo.addToAccount() }
        runCurrent()
        assertNull(second.mazzo.joinChoice.value)
        assertEquals(listOf("OP01-016 x1", "OP01-025 x3"), collection(second))
        server.losesAnswers = false
        repeat(2) { second.mazzo.sync() }
        first.mazzo.sync()

        assertEquals(listOf("OP01-016 x3", "OP01-025 x3"), server.collection("ana"))
        for (phone in listOf(first, second)) assertEquals(listOf("OP01-016 x3", "OP01-025 x3"), collection(phone))
    }

    @Test
    fun nothingSyncsUntilThePlayerChoosesSoCancellingAlwaysWorks() = syncTest {
        val (_, second) = twoPhonesWithDifferentCopies()
        val before = server.syncs

        server.isReachable = false
        second.mazzo.opened()
        second.mazzo.sync()
        second.mazzo.cancelSignIn()
        runCurrent()

        assertEquals(0, server.syncs - before)
        assertNull(second.mazzo.account.value)
        assertEquals(listOf("OP01-016 x1", "OP01-025 x3"), collection(second))
    }

    @Test
    fun withCopiesInBothPlacesThePlayerCanKeepOnlyThoseOfTheAccount() = syncTest {
        val (_, second) = twoPhonesWithDifferentCopies()

        second.mazzo.keepOnlyAccount()
        assertEquals(listOf("OP01-016 x2"), collection(second))
        assertNull(second.mazzo.joinChoice.value)
        // What was added before is gone, so undoing it would take Copies from the account.
        second.mazzo.undoEmptying()
        second.mazzo.sync()

        assertEquals(listOf("OP01-016 x2"), collection(second))
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
        assertEquals(SyncState.Synced, second.mazzo.syncState.value)
    }

    @Test
    fun cancellingTheChoiceCancelsTheSignInAndChangesNothing() = syncTest {
        val (_, second) = twoPhonesWithDifferentCopies()

        second.mazzo.cancelSignIn()
        runCurrent()

        assertNull(second.mazzo.account.value)
        assertNull(second.mazzo.joinChoice.value)
        assertEquals(listOf("OP01-016 x1", "OP01-025 x3"), collection(second))
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))

        // It asks again.
        signIn(second)
        assertEquals(JoinChoice(phone = Amounts(copies = 4, decks = 0), account = Amounts(copies = 2, decks = 0)), second.mazzo.joinChoice.value)
    }

    @Test
    fun anExpiredSessionKeepsTheCollectionUsableAndItsChangesForLater() = syncTest {
        val phone = phone()
        own(phone.mazzo, "OP01-016" to 1)
        signIn(phone)

        phone.server.expire()
        own(phone.mazzo, "OP01-016" to 1)
        phone.mazzo.sync()
        assertEquals(SyncState.Expired, phone.mazzo.syncState.value)
        assertEquals(listOf("OP01-016 x2"), collection(phone))

        // Someone else's account would mix both Collections.
        assertEquals(SignInResult.OtherAccount, signIn(phone, "luis"))
        phone.mazzo.sync()
        assertEquals(emptyList(), server.collection("luis"))

        assertEquals(SignInResult.Done, signIn(phone))
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
        assertEquals(SyncState.Synced, phone.mazzo.syncState.value)
    }

    @Test
    fun theAccountAndItsPendingChangesStayAfterClosingTheApp() = syncTest {
        val database = testDatabase()
        val device = server.device()
        val mazzo = mazzo(database, server = device)
        mazzo.signIn { GoogleToken("ana", "") }
        mazzo.acceptTerms()
        server.isReachable = false
        own(mazzo, "OP01-016" to 1)

        val reopened = mazzo(database, server = device)
        server.isReachable = true
        reopened.opened()
        runCurrent()

        assertEquals("Google ana", reopened.account.value?.googleName)
        assertEquals(listOf("OP01-016 x1"), server.collection("ana"))
        database.close()
    }

    @Test
    fun signingOutLeavesNothingOfThePlayerOnThePhone() = syncTest {
        val database = testDatabase().also { databases += it }
        val device = server.device()
        val phone = Phone(mazzo(database, server = device), device)
        own(phone.mazzo, "OP01-016" to 2)
        signIn(phone)
        phone.mazzo.putInTray(phone.mazzo.search("OP01-025").first())
        runCurrent()

        phone.mazzo.signOut()
        // What was added before signing out is gone too.
        phone.mazzo.undoEmptying()
        runCurrent()

        for (mazzo in listOf(phone.mazzo, mazzo(database, server = device))) {
            runCurrent()
            assertNull(mazzo.account.value)
            assertNull(mazzo.syncState.value)
            assertEquals(emptyList(), mazzo.collection.value)
            assertEquals(emptyList(), mazzo.tray.value)
        }
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))

        // Another player can use the phone, and the first one gets their Copies back.
        assertEquals(SignInResult.Done, signIn(phone, "luis"))
        assertEquals(emptyList(), collection(phone))
        assertEquals(emptyList(), server.collection("luis"))
        phone.mazzo.signOut()
        signIn(phone)
        assertEquals(listOf("OP01-016 x2"), collection(phone))
    }

    @Test
    fun signingOutBeforeThePhoneJoinedKeepsTheCopiesDecksAndTray() = syncTest {
        // The connection is lost on the terms screen, or the answer to the first sync after accepting them.
        for (isAccepting in listOf(false, true)) {
            val phone = phone()
            own(phone.mazzo, "OP01-016" to 3)
            create(phone.mazzo, "Zoro")
            phone.mazzo.putInTray(phone.mazzo.search("OP01-025").first())
            runCurrent()
            phone.mazzo.signIn { GoogleToken("ana", "") }
            runCurrent()
            if (isAccepting) {
                server.losesAnswers = true
                phone.mazzo.acceptTerms()
            } else {
                server.isReachable = false
            }
            runCurrent()

            phone.mazzo.signOut()
            runCurrent()

            assertNull(phone.mazzo.account.value)
            assertEquals(listOf("OP01-016 x3"), collection(phone))
            assertEquals(listOf("Zoro"), deckNames(phone))
            assertEquals(1, phone.mazzo.tray.value.size)
            server.isReachable = true
            server.losesAnswers = false
        }
    }

    @Test
    fun deletingTheAccountLeavesNothingAnywhere() = syncTest {
        val (first, second) = twoPhonesWith("OP01-016" to 2)
        create(first.mazzo, "Zoro")
        first.mazzo.putInTray(first.mazzo.search("OP01-025").first())
        runCurrent()

        assertTrue(first.mazzo.deleteAccount())
        first.mazzo.undoEmptying()
        runCurrent()

        assertNull(first.mazzo.account.value)
        assertEquals(emptyList(), collection(first))
        assertEquals(emptyList(), deckNames(first))
        assertEquals(emptyList(), first.mazzo.tray.value)
        // The other phone cannot bring it back.
        second.mazzo.sync()
        runCurrent()
        assertTrue(second.mazzo.isAccountDeleted.value)
        assertEquals(emptyList(), server.collection("ana"))
    }

    @Test
    fun anAccountThatCouldNotBeDeletedStaysOnThePhone() = syncTest {
        val (phone) = twoPhonesWith("OP01-016" to 2)

        server.isReachable = false
        assertFalse(phone.mazzo.deleteAccount())
        server.isReachable = true
        phone.server.expire()
        assertFalse(phone.mazzo.deleteAccount())
        runCurrent()

        assertEquals(SyncState.Expired, phone.mazzo.syncState.value)
        assertEquals("ana", phone.mazzo.account.value?.player)
        assertEquals(listOf("OP01-016 x2"), collection(phone))
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
    }

    @Test
    fun signingOutWaitsForASyncWhoseAnswerWouldBringTheCollectionBack() = syncTest {
        val (phone) = twoPhonesWith("OP01-016" to 1)
        server.whileAnswering = { delay(3.seconds) }

        launch { phone.mazzo.sync() }
        runCurrent()
        phone.mazzo.signOut()

        assertEquals(emptyList(), collection(phone))
        assertNull(phone.mazzo.account.value)
    }

    @Test
    fun aSignOutCancelledWhileItWaitsDoesNothing() = syncTest {
        val (phone) = twoPhonesWith("OP01-016" to 1)
        server.whileAnswering = { delay(3.seconds) }

        val syncing = launch { phone.mazzo.sync() }
        runCurrent()
        val signingOut = launch { phone.mazzo.signOut() }
        runCurrent()
        signingOut.cancel()
        syncing.join()
        advanceTimeBy(5.seconds)

        assertEquals(listOf("OP01-016 x1"), collection(phone))
        assertEquals("ana", phone.mazzo.account.value?.player)
    }

    @Test
    fun signingOutDuringASignInLeavesThePhoneClean() = syncTest {
        val (phone) = twoPhonesWith("OP01-016" to 1)
        phone.server.expire()
        server.whileSigningIn = { delay(3.seconds) }

        val signingIn = launch { signIn(phone) }
        runCurrent()
        phone.mazzo.signOut()
        signingIn.join()

        assertNull(phone.mazzo.account.value)
        assertEquals(emptyList(), collection(phone))
    }

    @Test
    fun thePlayerKnowsWhichChangesSigningOutWouldLose() = syncTest {
        val phone = phone()
        server.losesAnswers = true
        own(phone.mazzo, "OP01-016" to 1)
        signIn(phone)
        assertTrue(phone.mazzo.hasUnsyncedChanges.value)

        server.losesAnswers = false
        phone.mazzo.sync()
        runCurrent()
        assertFalse(phone.mazzo.hasUnsyncedChanges.value)

        server.isReachable = false
        own(phone.mazzo, "OP01-016" to 1)
        assertTrue(phone.mazzo.hasUnsyncedChanges.value)
    }

    @Test
    fun aRefusalThatCannotSayHowManyCopiesThereAreKeepsThemUnsynced() = syncTest {
        val (first, second) = List(2) { phone() }
        own(first.mazzo, "OP01-016" to 2)
        signIn(first)
        own(second.mazzo, "OP01-025" to 1)
        server.whileAnswering = { server.isReachable = false }

        signIn(second)

        assertNull(second.mazzo.joinChoice.value)
        assertTrue(second.mazzo.hasUnsyncedChanges.value)
    }

    @Test
    fun signingInToAnEmptyAccountUploadsTheDecksAndOtherPhonesGetThemWhole() = syncTest {
        val first = phone()
        val zoro = create(first.mazzo, "Zoro")
        first.mazzo.changeFormat(zoro, Format.Extra)
        put(first.mazzo, zoro, "OP01-001" to 1, "OP01-016" to 4)

        signIn(first)
        assertEquals(listOf("Zoro: OP01-001 x1, OP01-016 x4"), server.decks("ana"))

        val second = phone()
        signIn(second)
        val deck = decks(second.mazzo).single()
        assertEquals("Zoro, Extra, OP01-001", "${deck.name}, ${deck.format}, ${deck.leader?.card?.number}")
        assertEquals(listOf("OP01-016 x4"), deck.main.map { "${it.card.number} x${it.quantity}" })
    }

    @Test
    fun decksCreatedEditedAndDeletedOfflineSyncLater() = syncTest {
        val (first, second) = twoPhonesWith()
        val zoro = create(first.mazzo, "Zoro")
        create(first.mazzo, "Nami")
        first.mazzo.sync()
        second.mazzo.sync()
        assertEquals(listOf("Nami", "Zoro"), deckNames(second))

        server.isReachable = false
        first.mazzo.renameDeck(zoro, "Pirates")
        first.mazzo.changeFormat(zoro, Format.Extra)
        put(first.mazzo, zoro, "OP01-001" to 1, "OP01-016" to 2)
        first.mazzo.takeFromDeck(zoro, first.mazzo.search("OP01-016").first().card)
        first.mazzo.deleteDeck(decks(first.mazzo).single { it.name == "Nami" }.id)
        create(first.mazzo, "Luffy")
        first.mazzo.sync()
        runCurrent()
        assertEquals(SyncState.Unreachable, first.mazzo.syncState.value)
        assertTrue(first.mazzo.hasUnsyncedChanges.value)

        server.isReachable = true
        // Without asking for it, shortly after the last edit.
        first.mazzo.renameDeck(zoro, "Red")
        advanceTimeBy(5.seconds)
        runCurrent()
        assertFalse(first.mazzo.hasUnsyncedChanges.value)
        assertEquals(listOf("Luffy: ", "Red: OP01-001 x1, OP01-016 x1"), server.decks("ana"))
        second.mazzo.sync()
        assertEquals(listOf("Luffy", "Red"), deckNames(second))
        assertEquals(Format.Extra, decks(second.mazzo).last().format)
    }

    @Test
    fun editingADeckOnAPhoneWithoutOneOfItsCardsDoesNotLoseIt() = syncTest {
        val first = phone()
        val zoro = create(first.mazzo, "Zoro")
        put(first.mazzo, zoro, "OP01-016" to 4)
        signIn(first)
        val second = phone(shipped = testCatalogue.replace("OP01-016", "OP01-017"))
        signIn(second)

        put(second.mazzo, zoro, "OP01-025" to 2)
        second.mazzo.takeFromDeck(zoro, decks(second.mazzo).single().main.first().card)
        second.mazzo.sync()
        first.mazzo.sync()

        assertEquals(listOf("Zoro: OP01-016 x3, OP01-025 x2"), server.decks("ana"))
        assertEquals(listOf("Nami x3", "Roronoa Zoro x2"), decks(first.mazzo).single().main.map { "${it.card.name} x${it.quantity}" })
    }

    @Test
    fun theLastVersionOfADeckToReachTheServerWinsWhole() = syncTest {
        val (first, second, zoro) = twoPhonesWithADeck()
        // Offline, so that only the order of the syncs below counts.
        server.isReachable = false
        put(first.mazzo, zoro, "OP01-016" to 4)
        put(second.mazzo, zoro, "OP01-025" to 2)
        server.isReachable = true

        second.mazzo.sync()
        first.mazzo.sync()
        second.mazzo.sync()

        assertEquals(listOf("Zoro: OP01-016 x4"), server.decks("ana"))
        assertEquals(listOf("OP01-016"), decks(second.mazzo).single().main.map { it.card.number })
    }

    @Test
    fun aRetryOfAnOldVersionDoesNotReplaceANewerOne() = syncTest {
        val (first, second, zoro) = twoPhonesWithADeck()
        first.mazzo.renameDeck(zoro, "Old")
        runCurrent()
        server.losesAnswers = true
        first.mazzo.sync()
        server.losesAnswers = false
        second.mazzo.renameDeck(zoro, "New")
        runCurrent()
        second.mazzo.sync()

        first.mazzo.sync()

        assertEquals(listOf("New"), deckNames(first))
        assertEquals(listOf("New: "), server.decks("ana"))
    }

    @Test
    fun deletingADeckBeatsEditingItAndClosesIt() = syncTest {
        val (first, second, zoro) = twoPhonesWithADeck()
        second.mazzo.open(OpenDeck(zoro))
        first.mazzo.deleteDeck(zoro)
        runCurrent()
        first.mazzo.sync()
        put(second.mazzo, zoro, "OP01-016" to 4)

        second.mazzo.sync()
        first.mazzo.sync()

        for (phone in listOf(first, second)) assertEquals(emptyList(), deckNames(phone))
        assertEquals(emptyList(), server.decks("ana"))
        assertFalse(second.mazzo.navigation.value.isOpen(OpenDeck(zoro)))
    }

    @Test
    fun aDeckEditedDuringASyncKeepsTheEditUnlessItWasDeleted() = syncTest {
        val (first, second, zoro) = twoPhonesWithADeck()
        suspend fun renameWhileSyncing(name: String) {
            server.whileAnswering = {
                server.whileAnswering = {}
                first.mazzo.renameDeck(zoro, name)
                runCurrent()
            }
            first.mazzo.sync()
        }
        second.mazzo.renameDeck(zoro, "Second")
        runCurrent()
        second.mazzo.sync()

        renameWhileSyncing("First")
        assertEquals(listOf("First"), deckNames(first))
        first.mazzo.sync()
        assertEquals(listOf("First: "), server.decks("ana"))

        second.mazzo.deleteDeck(zoro)
        runCurrent()
        second.mazzo.sync()
        renameWhileSyncing("Again")
        assertEquals(emptyList(), deckNames(first))
        first.mazzo.sync()
        assertEquals(emptyList(), server.decks("ana"))
    }

    @Test
    fun withDecksInBothPlacesThePlayerCanAddThemOnce() = syncTest {
        val (first, second) = twoPhonesWithDifferentDecks()
        assertEquals(JoinChoice(Amounts(copies = 0, decks = 1), Amounts(copies = 0, decks = 1)), second.mazzo.joinChoice.value)
        assertEquals(listOf("Zoro: "), server.decks("ana"))

        // Interrupted after the server stored them, and tapped twice.
        server.losesAnswers = true
        repeat(2) { second.mazzo.addToAccount() }
        runCurrent()
        server.losesAnswers = false
        repeat(2) { second.mazzo.sync() }
        first.mazzo.sync()

        assertEquals(listOf("Nami: ", "Zoro: "), server.decks("ana"))
        for (phone in listOf(first, second)) assertEquals(listOf("Nami", "Zoro"), deckNames(phone))
    }

    @Test
    fun withDecksInBothPlacesThePlayerCanKeepOnlyThoseOfTheAccountOrCancel() = syncTest {
        val (_, second) = twoPhonesWithDifferentDecks()

        second.mazzo.cancelSignIn()
        assertEquals(listOf("Nami"), deckNames(second))
        signIn(second)
        second.mazzo.keepOnlyAccount()
        assertEquals(listOf("Zoro"), deckNames(second))

        second.mazzo.sync()
        assertEquals(listOf("Zoro: "), server.decks("ana"))
    }

    @Test
    fun aDeckEditedAfterTheFirstUploadLostItsAnswerIsNotRefused() = syncTest {
        val phone = phone()
        val zoro = create(phone.mazzo, "Zoro")
        server.losesAnswers = true
        signIn(phone)
        phone.mazzo.renameDeck(zoro, "Pirates")
        runCurrent()

        server.losesAnswers = false
        phone.mazzo.sync()

        assertEquals(SyncState.Synced, phone.mazzo.syncState.value)
        assertEquals(listOf("Pirates: "), server.decks("ana"))
    }

    @Test
    fun signingOutRemovesTheDecksFromThePhoneOnly() = syncTest {
        val (first, _, zoro) = twoPhonesWithADeck()
        put(first.mazzo, zoro, "OP01-016" to 4)
        first.mazzo.sync()

        first.mazzo.signOut()
        assertEquals(emptyList(), deckNames(first))

        signIn(first, "luis")
        assertEquals(emptyList(), deckNames(first))
        assertEquals(emptyList(), server.decks("luis"))
        first.mazzo.signOut()
        signIn(first)
        assertEquals(listOf("Zoro"), deckNames(first))
        assertEquals(4, decks(first.mazzo).single().main.single().quantity)
    }

    @Test
    fun thePlayerChoosesTheirDisplayNameAndChangesItLater() = syncTest {
        val (first, second) = twoPhonesWith()
        assertEquals("Google ana", first.mazzo.account.value?.googleName)
        assertNull(first.mazzo.account.value?.name)
        assertNull(server.name("ana"))

        assertEquals(NameResult.NotAllowed, first.mazzo.changeName("A\tna"))
        assertEquals(NameResult.Done, first.mazzo.changeName(" Ana "))
        runCurrent()
        assertEquals("Ana", first.mazzo.account.value?.name)
        second.mazzo.sync()
        runCurrent()
        assertEquals("Ana", second.mazzo.account.value?.name)

        server.isReachable = false
        assertEquals(NameResult.Failed, first.mazzo.changeName("Anita"))
        runCurrent()
        assertEquals("Ana", first.mazzo.account.value?.name)
    }

    @Test
    fun aNameChangedDuringASyncStays() = syncTest {
        val (phone) = twoPhonesWith()
        server.whileAnswering = { delay(3.seconds) }

        val syncing = launch { phone.mazzo.sync() }
        runCurrent()
        phone.mazzo.changeName("Ana")
        syncing.join()
        runCurrent()

        assertEquals("Ana", phone.mazzo.account.value?.name)
    }

    @Test
    fun signingInCanBeCancelledOrFail() = syncTest {
        val phone = phone()

        assertEquals(SignInResult.Cancelled, phone.mazzo.signIn { null })
        assertEquals(SignInResult.Failed, phone.mazzo.signIn { error("Google does not answer") })
        server.isReachable = false
        assertEquals(SignInResult.Failed, signIn(phone))
        runCurrent()

        assertNull(phone.mazzo.account.value)
    }

    private class Phone(val mazzo: Mazzo, val server: SimulatedServer.Device)

    private val databases = mutableListOf<MazzoDatabase>()

    private fun syncTest(test: suspend TestScope.() -> Unit) = runTest {
        test()
        databases.forEach { it.close() }
    }

    private fun TestScope.phone(
        connection: MutableStateFlow<Connection> = MutableStateFlow(Connection.WiFi),
        shipped: String = testCatalogue,
    ): Phone {
        val database = testDatabase().also { databases += it }
        val device = server.device()
        return Phone(mazzo(database, parseCatalogue(shipped), server = device, connection = connection), device)
    }

    private suspend fun TestScope.signIn(phone: Phone, player: String = "ana"): SignInResult {
        val result = phone.mazzo.signIn { GoogleToken(player, "") }
        runCurrent()
        phone.mazzo.acceptTerms()
        runCurrent()
        return result
    }

    /** Two phones of the same player, whose Collection has [owned]. */
    private suspend fun TestScope.twoPhonesWith(vararg owned: Pair<String, Int>): List<Phone> {
        val phones = List(2) { phone() }
        if (owned.isNotEmpty()) own(phones.first().mazzo, *owned)
        phones.forEach { signIn(it) }
        return phones
    }

    /** A phone that shares its account and one that just signed in to it with other Copies. */
    private suspend fun TestScope.twoPhonesWithDifferentCopies(): List<Phone> {
        val phones = List(2) { phone() }
        own(phones[0].mazzo, "OP01-016" to 2)
        own(phones[1].mazzo, "OP01-016" to 1, "OP01-025" to 3)
        phones.forEach { signIn(it) }
        return phones
    }

    /** Two phones of the same player with an empty Deck called Zoro, and its id. */
    private suspend fun TestScope.twoPhonesWithADeck(): Triple<Phone, Phone, String> {
        val (first, second) = twoPhonesWith()
        val deck = create(first.mazzo, "Zoro")
        first.mazzo.sync()
        second.mazzo.sync()
        return Triple(first, second, deck)
    }

    /** A phone that shares its account and one that just signed in to it with another Deck. */
    private suspend fun TestScope.twoPhonesWithDifferentDecks(): List<Phone> {
        val phones = List(2) { phone() }
        create(phones[0].mazzo, "Zoro")
        create(phones[1].mazzo, "Nami")
        phones.forEach { signIn(it) }
        return phones
    }

    private fun TestScope.deckNames(phone: Phone) = decks(phone.mazzo).map { it.name }

    private fun TestScope.copies(phone: Phone, id: String): PrintingCopies {
        runCurrent()
        return phone.mazzo.collection.value!!.flatMap { it.copiesByPrinting }.single { it.printing.id == id }
    }

    private fun TestScope.collection(phone: Phone): List<String> {
        runCurrent()
        return phone.mazzo.collection.value!!.flatMap { it.copiesByPrinting }
            .filter { it.quantity > 0 }.map { "${it.printing.id} x${it.quantity}" }
    }
}
