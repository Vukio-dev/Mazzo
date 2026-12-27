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
    fun pastingTheLinkOrTheWholeMessageIsLikeTypingTheCode() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        val link = "https://mazzo.vukio.dev/join/${codeOfShop(ana)}"
        for (pasted in listOf(
            link, "Join Shop in Mazzo: $link", "Únete a Shop en Mazzo: $link\n",
            "$link?fbclid=IwAR0x", "$link#top", "Join Shop in Mazzo: $link?fbclid=IwAR0x See you on Friday!", "($link), please",
        )) {
            assertEquals(found(members = 1), luis.findCommunity(pasted), pasted)
        }
        assertEquals(CommunityResult.Done, luis.askToJoin("$link?fbclid=IwAR0x"))
        assertEquals("asked Shop", seen(luis))
    }

    @Test
    fun aLinkWithAReplacedCodeLeadsToNoCommunityAndTheNewOneWorks() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        val old = codeOfShop(ana)
        ana.replaceCommunityCode(shop(ana))

        for ((code, answer) in listOf(old to CommunitySearch.Nobody, codeOfShop(ana) to found(members = 1))) {
            luis.handle(Opening.Link("https://mazzo.vukio.dev/join/$code"))
            runCurrent()
            assertEquals(answer, luis.findCommunity(luis.link.value!!.code))
        }
    }

    @Test
    fun aLinkOpenedWithoutAConnectionStaysToTryAgain() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        val code = codeOfShop(ana)
        server.isReachable = false
        luis.handle(Opening.Link("https://mazzo.vukio.dev/join/$code"))
        runCurrent()
        assertEquals(CommunitySearch.Unreachable, luis.findCommunity(code))
        runCurrent()
        assertFalse(luis.link.value!!.isWaiting)

        server.isReachable = true
        assertEquals(found(members = 1), luis.findCommunity(luis.link.value!!.code))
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
    fun theAdminWhoJoinedFirstTakesOverBeforeAnyMember() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        join(ana, eva)
        assertEquals(CommunityResult.Done, ana.setAdmin(shop(ana), member(ana, "Eva"), isAdmin = true))
        assertEquals("Shop: Ana Owner, Luis Member, Eva Admin", seen(ana))
        assertEquals("Eva", shop(ana).nextOwner?.name)

        ana.leaveCommunity(shop(ana))

        assertEquals("Shop: Luis Member, Eva Owner", seen(luis))
    }

    @Test
    fun anAdminRunsItLikeItsOwnerButCannotDeleteIt() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        assertEquals(CommunityResult.Changed, luis.renameCommunity(shop(luis), "Mine"))
        ana.setAdmin(shop(ana), member(ana, "Luis"), isAdmin = true)
        val code = codeOfShop(ana)
        eva.askToJoin(code)
        seen(luis)
        assertEquals(1, luis.friendNews.value.badge)
        assertEquals(CommunityResult.Done, answer(luis, isAccepting = true))
        // Ana still saw the request, and the first answer decided.
        assertEquals(CommunityResult.Changed, ana.answerJoinRequest(shop(ana), OtherPlayer("eva", "Eva"), isAccepting = false))

        assertEquals(CommunityResult.Done, luis.replaceCommunityCode(shop(luis)))
        assertEquals(CommunitySearch.Nobody, ana.findCommunity(code))
        assertEquals(found(members = 3, isMember = true), ana.findCommunity(codeOfShop(luis)))
        assertEquals(CommunityResult.Done, luis.setAdmin(shop(luis), member(luis, "Eva"), isAdmin = true))
        assertEquals(CommunityResult.Done, luis.setAdmin(shop(luis), member(luis, "Eva"), isAdmin = false))
        assertEquals(CommunityResult.Done, luis.expel(shop(luis), member(luis, "Eva")))
        assertEquals(CommunityResult.Changed, luis.expel(shop(luis), member(luis, "Ana")))
        assertEquals(CommunityResult.Changed, luis.setAdmin(shop(luis), member(luis, "Ana"), isAdmin = false))
        assertEquals(CommunityResult.Changed, luis.deleteCommunity(shop(luis)))
        val shop = shop(luis)
        assertEquals(CommunityResult.Done, luis.renameCommunity(shop, " Club "))

        assertEquals("Club: Ana Owner, Luis Admin", seen(ana))
        assertEquals(CommunityResult.Done, ana.deleteCommunity(shop))
        assertEquals("", seen(ana))
        assertEquals(emptyList(), news(ana))
    }

    @Test
    fun whoeverIsExpelledIsToldOnceAndCanAskAgain() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        luis.open(OpenCommunity(shop(luis).id))
        ana.expel(shop(ana), member(ana, "Luis"))

        assertEquals("", seen(luis))
        assertEquals(listOf("Shop: null"), news(luis))
        assertFalse(luis.navigation.value.canGoBack)
        // Until they close it.
        seen(luis)
        assertEquals(listOf("Shop: null"), news(luis))
        luis.closeCommunityNews()
        seen(luis)
        assertEquals(emptyList(), news(luis))

        assertEquals(CommunityResult.Done, luis.askToJoin(codeOfShop(ana)))
        // Being declined is not told.
        seen(ana)
        answer(ana, isAccepting = false)
        assertEquals("", seen(luis))
        assertEquals(emptyList(), news(luis))
    }

    @Test
    fun whatIsNoLongerTrueIsNotTold() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        ana.setAdmin(shop(ana), member(ana, "Luis"), isAdmin = true)
        seen(luis)
        assertEquals(listOf("Shop: Admin"), news(luis))
        ana.setAdmin(shop(ana), member(ana, "Luis"), isAdmin = false)
        seen(luis)
        assertEquals(emptyList(), news(luis))

        ana.expel(shop(ana), member(ana, "Luis"))
        seen(luis)
        assertEquals(listOf("Shop: null"), news(luis))
        join(ana, luis)
        assertEquals(emptyList(), news(luis))
    }

    @Test
    fun whoeverHadACommunityThatIsDeletedIsToldTheSame() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        eva.askToJoin(codeOfShop(ana))

        ana.deleteCommunity(shop(ana))

        for (mazzo in listOf(ana, luis, eva)) assertEquals("", seen(mazzo))
        assertEquals(listOf("Shop: null"), news(luis))
        // She deleted it, and Eva was never in it.
        for (mazzo in listOf(ana, eva)) assertEquals(emptyList(), news(mazzo))
    }

    @Test
    fun leavingIsNotToldOnThatPhoneEvenIfTheAnswerIsLostAndItIsOnAnotherOne() = runTest {
        val databases = List(3) { testDatabase() }
        val ana = signedIn(databases[0], "Ana", server.device())
        val (luis, other) = databases.drop(1).map { signedIn(it, "Luis", server.device()) }
        ana.createCommunity("Shop")
        join(ana, luis)
        seen(other)

        server.losesAnswers = true
        assertEquals(CommunityResult.Failed, luis.leaveCommunity(shop(luis)))
        server.losesAnswers = false

        for (mazzo in listOf(luis, other)) assertEquals("", seen(mazzo))
        assertEquals(emptyList(), news(luis))
        assertEquals(listOf("Shop: null"), news(other))
        databases.forEach { it.close() }
    }

    @Test
    fun whoeverTriedToLeaveWithoutAConnectionIsStillToldIfTheyAreExpelledLater() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        server.isReachable = false
        assertEquals(CommunityResult.Failed, luis.leaveCommunity(shop(luis)))
        server.isReachable = true
        assertEquals("Shop: Ana Owner, Luis Member", seen(luis))

        ana.expel(shop(ana), member(ana, "Luis"))

        seen(luis)
        assertEquals(listOf("Shop: null"), news(luis))
    }

    @Test
    fun becomingAdminOrOwnerIsToldAndCreatingOneOrSigningInIsNot() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        assertEquals(emptyList(), news(ana))
        join(ana, luis)
        assertEquals(emptyList(), news(luis))

        ana.setAdmin(shop(ana), member(ana, "Luis"), isAdmin = true)
        seen(luis)
        assertEquals(listOf("Shop: Admin"), news(luis))
        ana.leaveCommunity(shop(ana))
        seen(luis)
        assertEquals(listOf("Shop: Owner"), news(luis))

        val another = testDatabase()
        val newPhone = signedIn(another, "Luis", server.device())
        assertEquals("Shop: Luis Owner", seen(newPhone))
        assertEquals(emptyList(), news(newPhone))
        another.close()

        luis.signOut()
        assertEquals(emptyList(), news(luis))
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
            opened.expel(shop, shop.members.first()), opened.setAdmin(shop, shop.members.first(), true), opened.renameCommunity(shop, "Club"),
            opened.replaceCommunityCode(shop), opened.deleteCommunity(shop),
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

    private fun TestScope.member(mazzo: Mazzo, name: String) = shop(mazzo).members.single { it.name == name }

    /** What the player is told, as `Shop: Admin`, or `Shop: null` if they are no longer in it. */
    private fun TestScope.news(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.communityNews.value.map { "${it.name}: ${it.role}" }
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
