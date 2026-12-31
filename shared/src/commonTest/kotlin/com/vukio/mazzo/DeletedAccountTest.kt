package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** An account deleted on another phone, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeletedAccountTest {
    private val server = SimulatedServer()

    @Test
    fun withASessionStillValidTheOtherPhoneSaysSoAndKeepsTheCards() = deletedTest { phone, deleteElsewhere ->
        deleteElsewhere()

        phone.mazzo.sync()
        runCurrent()

        assertLeftTheAccount(phone.mazzo)
        assertEquals(2, copies(phone.mazzo))
        assertEquals(listOf("OP01-025 x1"), onTheWay(phone.mazzo))

        phone.mazzo.keepAfterDeletion()
        runCurrent()

        assertFalse(phone.mazzo.isAccountDeleted.value)
        assertEquals(2, copies(phone.mazzo))
        assertEquals(listOf("Zoro"), decks(phone.mazzo).map { it.name })
        // The same Google account makes a new one, which gets them once.
        signIn(phone.mazzo, "Ana")
        assertEquals(listOf("OP01-016 x2"), server.collection("ana#1"))
        assertEquals(listOf("OP01-025 x1"), server.onTheWay("ana#1"))
    }

    @Test
    fun withAnExpiredSessionItAsksWhetherTheAccountExistsAndCanRemoveEverything() = deletedTest { phone, deleteElsewhere ->
        deleteElsewhere()
        phone.device.expire()

        phone.mazzo.sync()
        runCurrent()

        assertLeftTheAccount(phone.mazzo)

        phone.mazzo.removeAfterDeletion()
        runCurrent()

        assertFalse(phone.mazzo.isAccountDeleted.value)
        assertEquals(0, copies(phone.mazzo))
        assertEquals(emptyList(), onTheWay(phone.mazzo))
        assertEquals(emptyList(), decks(phone.mazzo))
        assertEquals(SignInResult.Done, phone.mazzo.signIn { GoogleToken("eva", "") })
    }

    @Test
    fun withoutAConnectionNothingIsConcluded() = deletedTest { phone, deleteElsewhere ->
        deleteElsewhere()
        phone.device.expire()
        server.isReachable = false

        phone.mazzo.sync()
        runCurrent()

        assertFalse(phone.mazzo.isAccountDeleted.value)
        assertEquals("ana", phone.mazzo.account.value?.player)
        assertEquals(1, phone.mazzo.friendList.value.size)
    }

    @Test
    fun theQuestionIsStillThereAfterClosingMazzo() = deletedTest { phone, deleteElsewhere ->
        deleteElsewhere()
        phone.mazzo.sync()
        runCurrent()
        server.isReachable = false

        val reopened = mazzo(phone.database, server = phone.device)
        runCurrent()

        assertLeftTheAccount(reopened)
    }

    @Test
    fun signingInAgainBeforeThePhoneFoundOutIsNotAnotherAccount() = deletedTest { phone, deleteElsewhere ->
        deleteElsewhere()
        phone.device.expire()

        assertEquals(SignInResult.Cancelled, phone.mazzo.signIn { GoogleToken("ana", "") })
        runCurrent()

        assertLeftTheAccount(phone.mazzo)
    }

    private fun TestScope.assertLeftTheAccount(mazzo: Mazzo) {
        runCurrent()
        assertTrue(mazzo.isAccountDeleted.value)
        assertNull(mazzo.account.value)
        assertNull(mazzo.termsToAccept.value)
        assertEquals(emptyList(), mazzo.friendList.value)
        assertEquals(emptyList(), mazzo.trades.value)
        assertNull(mazzo.communities.value?.communities?.firstOrNull())
    }

    private fun copies(mazzo: Mazzo) = mazzo.collection.value!!.sumOf { it.copies }

    private class Phone(val mazzo: Mazzo, val database: MazzoDatabase, val device: SimulatedServer.Device)

    /** Ana's phone, with cards, a Deck, a Friend, a Trade and a Community, and what deletes her account from another one. */
    private fun deletedTest(test: suspend TestScope.(Phone, suspend () -> Unit) -> Unit) = runTest {
        val databases = List(3) { testDatabase() }
        val device = server.device()
        val ana = signedIn(databases[0], "Ana", device)
        val luis = signedIn(databases[1], "Luis", server.device())
        own(ana, "OP01-016" to 2)
        sendOnTheWay(ana, "OP01-025" to 1)
        create(ana, "Zoro")
        ana.requestFriend(luis.friends.value!!.code)
        luis.refreshFriends()
        luis.acceptRequest(luis.friends.value!!.received.single())
        ana.refreshFriends()
        ana.sync()
        runCurrent()
        ana.startTrade(ana.friendList.value.single())
        ana.changeTrade(isGiven = false, ana.search("OP01-025").single().printing, 1)
        runCurrent()
        ana.recordTrade()
        ana.createCommunity("shop", "Shop")
        runCurrent()
        assertEquals(1, ana.trades.value?.size)
        test(Phone(ana, databases[0], device)) {
            val other = signedIn(databases[2], "Ana", server.device())
            assertTrue(other.deleteAccount())
        }
        databases.forEach { it.close() }
    }
}
