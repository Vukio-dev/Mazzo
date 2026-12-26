package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/** Communities between the phones of several players, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunitiesTest {
    private val server = SimulatedServer()

    @Test
    fun whoeverCreatesOneIsItsOwnerAndOthersFindItByItsCode() = communitiesTest { ana, luis, _ ->
        assertEquals(CommunityResult.Done, ana.createCommunity(" Shop "))

        assertEquals("Shop: Ana Owner", seen(ana))
        assertEquals("", seen(luis))
        assertEquals(found(members = 1), luis.findCommunity(codeOfShop(ana)))
        assertEquals(CommunitySearch.Nobody, luis.findCommunity("MC-UUUUUUUU"))
    }

    @Test
    fun aRequestWaitsUntilTheOwnerAcceptsItAndCountsForThem() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        val code = codeOfShop(ana)

        assertEquals(CommunityResult.Done, luis.askToJoin(code))
        assertEquals("asked Shop", seen(luis))
        assertEquals(found(members = 1, hasAsked = true), luis.findCommunity(code))
        assertEquals("Shop: Ana Owner, request of Luis", seen(ana))
        assertEquals(1, ana.friendNews.value.badge)
        assertEquals(0, luis.friendNews.value.badge)

        assertEquals(CommunityResult.Done, answer(ana, isAccepting = true))

        assertEquals(0, ana.friendNews.value.badge)
        for (mazzo in listOf(ana, luis)) assertEquals("Shop: Ana Owner, Luis Member", seen(mazzo))
        assertEquals(found(members = 2, isMember = true), luis.findCommunity(code))
        assertEquals(emptyList(), luis.friendList.value)
    }

    @Test
    fun aRequestCanBeCancelledOrDeclinedAndSentAgain() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        val code = codeOfShop(ana)
        luis.askToJoin(code)
        seen(ana)
        assertEquals(CommunityResult.Done, luis.cancelJoinRequest(luis.communities.value!!.asked.single()))
        assertEquals("", seen(luis))
        // Ana still saw it.
        assertEquals(CommunityResult.Changed, answer(ana, isAccepting = true))
        assertEquals("Shop: Ana Owner", seen(ana))

        luis.askToJoin(code)
        seen(ana)
        assertEquals(CommunityResult.Done, answer(ana, isAccepting = false))
        assertEquals("", seen(luis))
        assertEquals(0, luis.friendNews.value.badge)
        assertEquals(CommunityResult.Done, luis.askToJoin(code))
    }

    @Test
    fun theLimitsAreTold() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        server.fill("Shop", members = 50)
        val code = codeOfShop(ana)
        repeat(9) { assertEquals(CommunityResult.Done, luis.createCommunity("Club $it")) }
        assertEquals(CommunityResult.Done, luis.askToJoin(code))
        assertEquals(CommunityResult.TooMany, luis.createCommunity("One more"))

        seen(ana)
        assertEquals(CommunityResult.Full, answer(ana, isAccepting = true))
        // It goes on waiting.
        assertEquals(1, ana.friendNews.value.joinRequests)
    }

    @Test
    fun failedTriesShareTheCountOfTheFriendCodes() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        val code = codeOfShop(ana)
        repeat(10) {
            assertEquals(CommunitySearch.Nobody, luis.findCommunity("MC-UUUUUUUU"))
            assertEquals(FoundPlayer.Nobody, luis.findPlayer("MZ-UUUUU"))
        }

        assertEquals(CommunitySearch.TooManyTries, luis.findCommunity(code))
        assertEquals(CommunityResult.TooManyTries, luis.askToJoin(code))
        assertEquals(FoundPlayer.TooManyTries, luis.findPlayer(ana.friends.value!!.code))
        assertEquals(SyncState.Synced, luis.syncState.value)
    }

    @Test
    fun theOwnerKnowsWhoWillBeItsOwnerBeforeLeaving() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        assertNull(shop(ana).nextOwner)
        // Neither by name nor by when they asked.
        for (mazzo in listOf(luis, eva)) mazzo.askToJoin(codeOfShop(ana))
        seen(ana)
        for (name in listOf("Luis", "Eva")) ana.answerJoinRequest(shop(ana), shop(ana).requests.single { it.name == name }, isAccepting = true)
        assertEquals("Luis", shop(ana).nextOwner?.name)
        ana.open(OpenCommunity(shop(ana).id))

        assertEquals(CommunityResult.Done, ana.leaveCommunity(shop(ana)))

        assertEquals("", seen(ana))
        assertFalse(ana.navigation.value.canGoBack)
        assertEquals("Shop: Luis Owner, Eva Member", seen(eva))
    }

    @Test
    fun itGoesWithItsLastMember() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        val code = codeOfShop(ana)
        luis.askToJoin(code)

        ana.leaveCommunity(shop(ana))

        assertEquals("", seen(luis))
        assertEquals(CommunitySearch.Nobody, luis.findCommunity(code))
    }

    @Test
    fun deletingTheAccountOfTheOwnerPassesItOn() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        eva.createCommunity("Club")
        runCurrent()
        ana.askToJoin(eva.communities.value!!.communities.single().code)

        assertTrue(ana.deleteAccount())

        runCurrent()
        assertEquals(Communities(), ana.communities.value)
        assertEquals("Shop: Luis Owner", seen(luis))
        assertEquals("Club: Eva Owner", seen(eva))
    }

    @Test
    fun blockedMembersDoNotSeeEachOtherAndTheOwnerStillSeesThem() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        join(ana, eva)

        luis.block(OtherPlayer("eva", "Eva"))
        eva.block(OtherPlayer("ana", "Ana"))

        assertEquals("Shop: Ana Owner, Luis Member", seen(luis))
        assertEquals("Shop: Eva Member", seen(eva))
        assertEquals("Shop: Ana Owner, Luis Member, Eva Member", seen(ana))
        assertEquals(found(members = 2, isMember = true), luis.findCommunity(codeOfShop(ana)))
    }

    @Test
    fun withoutAConnectionTheyAreAsLastDownloadedAndNothingCanChange() = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device()) }
        ana.createCommunity("Shop")
        val code = codeOfShop(ana)
        join(ana, luis)
        server.isReachable = false

        // Closing and opening the app.
        val opened = mazzo(databases[1], server = server.device())
        opened.sync()
        runCurrent()

        assertEquals("Shop: Ana Owner, Luis Member", text(opened))
        assertEquals(CommunitySearch.Unreachable, opened.findCommunity(code))
        val shop = shop(opened)
        for (result in listOf(
            opened.createCommunity("Club"), opened.askToJoin(code), opened.leaveCommunity(shop),
            opened.cancelJoinRequest(AskedCommunity(shop.id, shop.name)), opened.answerJoinRequest(shop, OtherPlayer("eva", "Eva"), true),
        )) assertEquals(CommunityResult.Failed, result)
        assertEquals("Shop: Ana Owner, Luis Member", text(opened))
        databases.forEach { it.close() }
    }

    @Test
    fun signingOutTakesThemOffThePhone() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        luis.askToJoin(codeOfShop(ana))
        seen(ana)

        ana.signOut()

        runCurrent()
        assertEquals(Communities(), ana.communities.value)
        assertEquals(FriendNews(), ana.friendNews.value)
    }

    @Test
    fun theServerSaysThemInThisForm() {
        val answer = """
            {"communities": [{"id": "1", "name": "Shop", "code": "MC-00000001", "members": [{"player": "ana", "name": "Ana", "role": "Owner"}],
             "requests": [{"player": "luis", "name": "Luis"}]}], "asked": [{"id": "2", "name": "Club"}]}
        """
        val shop = Community(
            "1", "Shop", "MC-00000001", listOf(CommunityMember("ana", "Ana", CommunityRole.Owner)), listOf(OtherPlayer("luis", "Luis")),
        )
        assertEquals(Communities(listOf(shop), listOf(AskedCommunity("2", "Club"))), Json.decodeFromString(answer))
        assertEquals(found(members = 1), Json.decodeFromString("""{"name": "Shop", "members": 1, "isMember": false, "hasAsked": false}"""))
    }

    /** Ana, Luis and Eva, each one on their phone and with a name. */
    private fun communitiesTest(test: suspend TestScope.(Mazzo, Mazzo, Mazzo) -> Unit) = runTest {
        val databases = List(3) { testDatabase() }
        val (ana, luis, eva) = databases.zip(listOf("Ana", "Luis", "Eva")) { database, name -> signedIn(database, name, server.device()) }
        test(ana, luis, eva)
        databases.forEach { it.close() }
    }

    private fun found(members: Int, isMember: Boolean = false, hasAsked: Boolean = false) = FoundCommunity("Shop", members, isMember, hasAsked)

    private fun TestScope.shop(mazzo: Mazzo): Community {
        runCurrent()
        return mazzo.communities.value!!.communities.single { it.name == "Shop" }
    }

    private fun TestScope.codeOfShop(mazzo: Mazzo) = shop(mazzo).code

    /** The Owner of the shop answers its only request, as they last saw it. */
    private suspend fun TestScope.answer(owner: Mazzo, isAccepting: Boolean) =
        shop(owner).let { owner.answerJoinRequest(it, it.requests.single(), isAccepting) }.also { runCurrent() }

    private suspend fun TestScope.join(owner: Mazzo, other: Mazzo) {
        other.askToJoin(codeOfShop(owner))
        owner.sync()
        assertEquals(CommunityResult.Done, answer(owner, isAccepting = true))
        other.sync()
        runCurrent()
    }

    /** What the player sees after a sync, as `Shop: Ana Owner, request of Luis; asked Club`. */
    private suspend fun TestScope.seen(mazzo: Mazzo): String {
        mazzo.sync()
        return text(mazzo)
    }

    private fun TestScope.text(mazzo: Mazzo): String {
        runCurrent()
        val (communities, asked) = mazzo.communities.value!!
        return (communities.map { community ->
            "${community.name}: " +
                (community.members.map { "${it.name} ${it.role}" } + community.requests.map { "request of ${it.name}" }).joinToString()
        } + asked.map { "asked ${it.name}" }).joinToString("; ")
    }
}
