package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Codes and requests between the phones of several players, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendsTest {
    private val server = SimulatedServer()

    @Test
    fun aCodeShowsTheNameBeforeAskingAndAcceptingMakesThemFriends() = friendsTest { ana, luis ->
        val code = luis.friends.value!!.code
        assertEquals(FoundPlayer.Named("Luis"), ana.findPlayer(code))
        assertEquals("", seen(luis))

        assertEquals(RequestResult.Done, ana.requestFriend(code))
        assertEquals("sent Luis", seen(ana))
        assertEquals("received Ana", seen(luis))

        assertTrue(luis.acceptRequest(luis.friends.value!!.received.single()))
        assertEquals("friend Ana", seen(luis))
        assertEquals("friend Luis", seen(ana))
    }

    @Test
    fun crossedRequestsMakeThemFriendsAtOnce() = friendsTest { ana, luis ->
        ana.requestFriend(luis.friends.value!!.code)
        luis.requestFriend(ana.friends.value!!.code)

        assertEquals("friend Ana", seen(luis))
        assertEquals("friend Luis", seen(ana))
    }

    @Test
    fun aRequestCanBeDeclinedOrCancelledAndSentAgain() = friendsTest { ana, luis ->
        val code = luis.friends.value!!.code
        ana.requestFriend(code)
        seen(luis)
        assertTrue(luis.declineRequest(luis.friends.value!!.received.single()))
        assertEquals("", seen(luis))
        assertEquals("", seen(ana))

        ana.requestFriend(code)
        assertEquals("sent Luis", seen(ana))
        assertTrue(ana.cancelRequest(ana.friends.value!!.sent.single()))
        assertEquals("", seen(ana))
        assertEquals("", seen(luis))
    }

    @Test
    fun aNewCodeStopsTheOldOneAndKeepsFriends() = friendsTest { ana, luis ->
        val old = luis.friends.value!!.code
        ana.requestFriend(old)
        luis.requestFriend(ana.friends.value!!.code)

        assertTrue(luis.replaceCode())

        runCurrent()
        assertNotEquals(old, luis.friends.value!!.code)
        assertEquals(FoundPlayer.Nobody, ana.findPlayer(old))
        assertEquals(RequestResult.Nobody, ana.requestFriend(old))
        assertEquals("friend Luis", seen(ana))
    }

    @Test
    fun withoutAConnectionEveryActionSaysSoAndChangesNothing() = friendsTest { ana, luis ->
        val code = luis.friends.value!!.code
        ana.requestFriend(code)
        seen(luis)
        val request = luis.friends.value!!.received.single()

        server.isReachable = false
        assertFalse(luis.refreshFriends())
        assertEquals(FoundPlayer.Unreachable, ana.findPlayer(code))
        assertEquals(RequestResult.Failed, ana.requestFriend(code))
        assertFalse(luis.acceptRequest(request))
        assertFalse(luis.declineRequest(request))
        assertFalse(ana.cancelRequest(ana.friends.value!!.sent.single()))
        assertFalse(luis.replaceCode())
        // What was already there stays on the screen.
        assertEquals(code, luis.friends.value!!.code)

        server.isReachable = true
        assertEquals("received Ana", seen(luis))
        assertEquals("sent Luis", seen(ana))
    }

    @Test
    fun anExpiredSessionIsToldApartFromNoConnection() = runTest {
        val database = testDatabase()
        val device = server.device()
        val ana = mazzo(database, server = device)
        ana.signIn { GoogleToken("ana", "") }

        device.expire()
        assertFalse(ana.refreshFriends())
        assertEquals(SyncState.Expired, ana.syncState.value)

        ana.signIn { GoogleToken("ana", "") }
        assertTrue(ana.refreshFriends())
        assertEquals(SyncState.Synced, ana.syncState.value)
        database.close()
    }

    @Test
    fun anotherAccountOnThePhoneNeverSeesTheFriendsOfTheOneBefore() = friendsTest { ana, luis ->
        ana.requestFriend(luis.friends.value!!.code)

        ana.signOut()
        runCurrent()
        assertNull(ana.friends.value)
        assertFalse(ana.refreshFriends())

        ana.signIn { GoogleToken("eva", "") }
        runCurrent()
        assertNull(ana.friends.value)
        assertEquals("", seen(ana))
    }

    /** Ana and Luis, each one on their phone, with a name and their code. */
    private fun friendsTest(test: suspend TestScope.(Mazzo, Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name ->
            mazzo(database, server = server.device()).also {
                it.signIn { GoogleToken(name.lowercase(), "") }
                runCurrent()
                it.changeName(name)
                it.refreshFriends()
                runCurrent()
            }
        }
        test(ana, luis)
        databases.forEach { it.close() }
    }

    /** What the player sees on opening Friends, as `friend Ana, received Eva, sent Luis`. */
    private suspend fun TestScope.seen(mazzo: Mazzo): String {
        assertTrue(mazzo.refreshFriends())
        runCurrent()
        val friends = mazzo.friends.value!!
        return listOf("friend" to friends.friends, "received" to friends.received, "sent" to friends.sent)
            .flatMap { (part, players) -> players.map { "$part ${it.name}" } }.joinToString()
    }
}
