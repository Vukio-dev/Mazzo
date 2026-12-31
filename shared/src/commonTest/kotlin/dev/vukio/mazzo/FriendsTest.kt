package dev.vukio.mazzo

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
import kotlinx.serialization.json.Json

/** Codes and requests between the phones of several players, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendsTest {
    private val server = SimulatedServer()

    @Test
    fun aCodeShowsTheNameBeforeAskingAndAcceptingMakesThemFriends() = friendsTest { ana, luis ->
        val code = luis.friends.value!!.code
        assertEquals(CodeOwner.Stranger("Luis"), ana.findPlayer(code))
        assertEquals("", seen(luis))

        assertEquals(RequestResult.Done, ana.requestFriend(code))
        assertEquals("sent Luis", seen(ana))
        assertEquals("received Ana", seen(luis))

        assertTrue(luis.acceptRequest(luis.friends.value!!.received.single()))
        assertEquals("friend Ana", seen(luis))
        assertEquals("friend Luis", seen(ana))
    }

    @Test
    fun aCodeSaysHowItsOwnerIsRelated() = friendsTest { ana, luis ->
        val (codeOfAna, codeOfLuis) = listOf(ana, luis).map { it.friends.value!!.code }
        assertEquals(CodeOwner.Self, ana.findPlayer(codeOfAna))
        assertEquals(CodeOwner.Stranger("Luis"), ana.findPlayer(codeOfLuis))

        ana.requestFriend(codeOfLuis)
        assertEquals(CodeOwner.Asked(OtherPlayer("luis", "Luis")), ana.findPlayer(codeOfLuis))
        val asked = luis.findPlayer(codeOfAna)
        assertEquals(CodeOwner.HasAsked(OtherPlayer("ana", "Ana")), asked)

        // The answer is enough to accept.
        assertTrue(luis.acceptRequest((asked as CodeOwner.HasAsked).player))
        assertEquals(CodeOwner.AlreadyFriend(OtherPlayer("ana", "Ana")), luis.findPlayer(codeOfAna))
    }

    @Test
    fun pastingTheLinkOrTheWholeMessageIsLikeTypingTheCode() = friendsTest { ana, luis ->
        val link = "https://mazzo.vukio.dev/add/${luis.friends.value!!.code}"
        for (pasted in listOf(
            link, "Add me as a Friend in Mazzo: $link", "Añádeme como Amigo en Mazzo: $link\n",
            "$link?fbclid=IwAR0x", "$link#top", "Add me as a Friend in Mazzo: $link?fbclid=IwAR0x See you on Friday!", "($link), please",
        )) {
            assertEquals(CodeOwner.Stranger("Luis"), ana.findPlayer(pasted), pasted)
        }
        assertEquals(RequestResult.Done, ana.requestFriend("$link?fbclid=IwAR0x"))
        assertEquals("sent Luis", seen(ana))
    }

    @Test
    fun theCodeOfSomeoneWhoJustAcceptedBringsTheirCollection() = friendsTest { ana, luis ->
        val code = luis.friends.value!!.code
        ana.requestFriend(code)
        luis.requestFriend(ana.friends.value!!.code)
        runCurrent()
        assertEquals(emptyList(), ana.friendList.value)

        assertEquals(CodeOwner.AlreadyFriend(OtherPlayer("luis", "Luis")), ana.findPlayer(code))

        runCurrent()
        assertEquals(listOf("Luis"), ana.friendList.value.map { it.name })
    }

    @Test
    fun theServerSaysWhoHasACodeInTheseForms() {
        val player = """"player":{"player":"id","name":"Luis"}"""
        val luis = OtherPlayer("id", "Luis")
        for ((answer, owner) in mapOf(
            """{"type":"self"}""" to CodeOwner.Self,
            """{"type":"friend",$player}""" to CodeOwner.AlreadyFriend(luis),
            """{"type":"sent",$player}""" to CodeOwner.Asked(luis),
            """{"type":"received",$player}""" to CodeOwner.HasAsked(luis),
            """{"type":"blocked",$player}""" to CodeOwner.Blocked(luis),
            """{"type":"none","name":"Luis"}""" to CodeOwner.Stranger("Luis"),
        )) assertEquals(owner, Json.decodeFromString<CodeOwner>(answer))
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
    fun afterTooManyCodesOfNobodyItSaysSoUntilSomeTimePasses() = friendsTest { ana, luis ->
        val code = luis.friends.value!!.code
        repeat(20) { assertEquals(FoundPlayer.Nobody, ana.findPlayer("MZ-UUUUU")) }

        assertEquals(FoundPlayer.TooManyTries, ana.findPlayer(code))
        assertEquals(FoundPlayer.TooManyTries, ana.findPlayer("MZ-UUUUU"))
        assertEquals(RequestResult.TooManyTries, ana.requestFriend(code))
        assertEquals("", seen(ana))
        // It is not taken for a session that expired, and no other player notices.
        assertEquals(SyncState.Synced, ana.syncState.value)
        assertEquals(CodeOwner.Stranger("Ana"), luis.findPlayer(ana.friends.value!!.code))

        server.forgetFailedTries()
        assertEquals(CodeOwner.Stranger("Luis"), ana.findPlayer(code))
        assertEquals(RequestResult.Done, ana.requestFriend(code))
    }

    @Test
    fun blockingEndsTheFriendshipAndOnlyWhoeverDidItKnows() = friendsTest { ana, luis ->
        val (codeOfAna, codeOfLuis) = listOf(ana, luis).map { it.friends.value!!.code }
        ana.requestFriend(codeOfLuis)
        luis.requestFriend(codeOfAna)
        assertEquals("friend Luis", seen(ana))
        val friend = ana.friendList.value.single()
        ana.openFriend(friend)

        assertTrue(ana.block(OtherPlayer(friend.player, friend.name)))

        runCurrent()
        assertEquals(emptyList(), ana.friendList.value)
        assertFalse(ana.navigation.value.isOpen(OpenFriend("luis")))
        assertEquals("blocked Luis", seen(ana))
        assertEquals(CodeOwner.Blocked(OtherPlayer("luis", "Luis")), ana.findPlayer(codeOfLuis))
        assertEquals("", seen(luis))
        assertEquals(emptyList(), luis.friendList.value)
        assertEquals(FriendNews(), luis.friendNews.value)
        assertEquals(FoundPlayer.Nobody, luis.findPlayer(codeOfAna))
        assertEquals(RequestResult.Nobody, luis.requestFriend(codeOfAna))
    }

    @Test
    fun aRequestGoesWhenEitherOfThemBlocksTheOther() = friendsTest { ana, luis ->
        val codeOfLuis = luis.friends.value!!.code
        ana.requestFriend(codeOfLuis)
        seen(luis)
        assertTrue(luis.block(luis.friends.value!!.received.single()))
        assertEquals("blocked Ana", seen(luis))
        assertEquals("", seen(ana))
        assertEquals(0, luis.friendNews.value.requests)

        luis.unblock(luis.friends.value!!.blocked.single())
        ana.requestFriend(codeOfLuis)
        assertTrue(ana.block(ana.friends.value!!.sent.single()))
        assertEquals("", seen(luis))
    }

    @Test
    fun unblockingRestoresNothingAndLetsThemStartAgain() = friendsTest { ana, luis ->
        val codeOfLuis = luis.friends.value!!.code
        ana.requestFriend(codeOfLuis)
        luis.requestFriend(ana.friends.value!!.code)
        ana.block(OtherPlayer("luis", "Luis"))

        assertTrue(ana.unblock(ana.friends.value!!.blocked.single()))

        assertEquals("", seen(ana))
        assertEquals("", seen(luis))
        assertEquals(CodeOwner.Stranger("Luis"), ana.findPlayer(codeOfLuis))
        assertEquals(CodeOwner.Stranger("Ana"), luis.findPlayer(ana.friends.value!!.code))
    }

    @Test
    fun blockingNeedsAConnection() = friendsTest { ana, _ ->
        val luis = OtherPlayer("luis", "Luis")
        server.isReachable = false
        assertFalse(ana.block(luis))
        server.isReachable = true
        assertEquals("", seen(ana))
        assertTrue(ana.block(luis))

        server.isReachable = false
        assertFalse(ana.unblock(luis))
        server.isReachable = true
        assertEquals("blocked Luis", seen(ana))
    }

    @Test
    fun aBlockGoesWithEitherAccount() = friendsTest { ana, luis ->
        ana.block(OtherPlayer("luis", "Luis"))
        assertTrue(luis.deleteAccount())

        assertEquals("", seen(ana))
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
        runCurrent()
        ana.acceptTerms()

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
        ana.acceptTerms()
        assertEquals("", seen(ana))
    }

    /** Ana and Luis, each one on their phone, with a name and their code. */
    private fun friendsTest(test: suspend TestScope.(Mazzo, Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device()) }
        test(ana, luis)
        databases.forEach { it.close() }
    }

    /** What the player sees on opening Friends, and whom they blocked, as `friend Ana, received Eva, sent Luis, blocked Leo`. */
    private suspend fun TestScope.seen(mazzo: Mazzo): String {
        assertTrue(mazzo.refreshFriends())
        runCurrent()
        val friends = mazzo.friends.value!!
        return listOf("friend" to friends.friends, "received" to friends.received, "sent" to friends.sent, "blocked" to friends.blocked)
            .flatMap { (part, players) -> players.map { "$part ${it.name}" } }.joinToString()
    }
}
