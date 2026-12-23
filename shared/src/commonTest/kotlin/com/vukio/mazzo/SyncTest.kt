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

/** Accounts and the Collection on several phones, at the app seam, with a simulated server. */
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
        first.mazzo.undoAdding()
        first.mazzo.sync()
        second.mazzo.sync()

        assertEquals(listOf("OP01-016 x1"), collection(second))
    }

    @Test
    fun itSyncsWhenTheAppOpensAfterAnEditAndWhenTheConnectionReturns() = syncTest {
        val connection = MutableStateFlow(true)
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
        assertEquals(0, syncsAfter { connection.value = false })
        assertEquals(1, syncsAfter { connection.value = true })

        phone.mazzo.closed()
        connection.value = false
        assertEquals(0, syncsAfter { connection.value = true }, "With the app closed")
    }

    @Test
    fun aPhoneOpenedWithoutAConnectionSyncsWhenItReturns() = syncTest {
        val connection = MutableStateFlow(false)
        val phone = phone(connection)
        signIn(phone)
        phone.mazzo.opened()
        runCurrent()

        val before = server.syncs
        connection.value = true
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
        assertEquals(JoinChoice(phoneCopies = 4, accountCopies = 2), second.mazzo.joinChoice.value)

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
        second.mazzo.undoAdding()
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
        assertEquals(JoinChoice(phoneCopies = 4, accountCopies = 2), second.mazzo.joinChoice.value)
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
        phone.mazzo.undoAdding()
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
    fun thePlayerChoosesTheirDisplayNameAndChangesItLater() = syncTest {
        val (first, second) = twoPhonesWith()
        assertEquals("Google ana", first.mazzo.account.value?.googleName)
        assertNull(first.mazzo.account.value?.name)
        assertNull(server.name("ana"))

        assertTrue(first.mazzo.changeName(" Ana "))
        runCurrent()
        assertEquals("Ana", first.mazzo.account.value?.name)
        second.mazzo.sync()
        runCurrent()
        assertEquals("Ana", second.mazzo.account.value?.name)

        server.isReachable = false
        assertFalse(first.mazzo.changeName("Anita"))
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

    private fun TestScope.phone(connection: MutableStateFlow<Boolean> = MutableStateFlow(true)): Phone {
        val database = testDatabase().also { databases += it }
        val device = server.device()
        return Phone(mazzo(database, server = device, connection = connection), device)
    }

    private suspend fun TestScope.signIn(phone: Phone, player: String = "ana"): SignInResult {
        val result = phone.mazzo.signIn { GoogleToken(player, "") }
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
