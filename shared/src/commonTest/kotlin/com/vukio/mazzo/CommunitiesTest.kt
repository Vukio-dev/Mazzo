package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/** The id that the tests give to their first Community with the name "Shop". */
private const val SHOP = "shop"

/** Communities between the phones of several players, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunitiesTest {
    private var server = SimulatedServer()

    private suspend fun Mazzo.createCommunity(name: String) =
        createCommunity(if (name.trim() == "Shop") SHOP else Uuid.random().toString(), name)

    @Test
    fun whoeverCreatesOneIsItsOwnerAndOthersFindItByItsCode() = communitiesTest { ana, luis, _ ->
        assertEquals(CommunityResult.Done, ana.createCommunity(" Shop "))

        assertEquals("Shop: Ana Owner", seen(ana))
        assertEquals("", seen(luis))
        assertEquals(found(members = 1), luis.findCommunity(codeOfShop(ana)))
        assertEquals(CommunitySearch.Nobody, luis.findCommunity("MC-UUUUUUUU"))
    }

    @Test
    fun tryingAgainAfterTheAnswerWasLostCreatesItOnceWithTheLastName() = communitiesTest { ana, _, _ ->
        server.losesAnswers = true
        assertEquals(CommunityResult.Failed, ana.createCommunity(SHOP, "Shop"))
        server.losesAnswers = false

        assertEquals(CommunityResult.Done, ana.createCommunity(SHOP, "Club"))

        assertEquals("Club: Ana Owner", seen(ana))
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
        assertEquals(CommunityResult.NameNotAllowed, luis.renameCommunity(shop, "Cl\tub"))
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
    fun itGoesWithItsOwnerWhenOnlySuspendedMembersAreLeft() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        join(ana, eva)
        ana.setAdmin(shop(ana), member(ana, "Luis"), isAdmin = true)
        server.suspend("luis", "Insults")
        server.suspend("eva", "Insults")
        seen(ana)
        assertNull(shop(ana).nextOwner)

        assertEquals(CommunityResult.Done, ana.leaveCommunity(shop(ana)))

        server.suspend("luis", null)
        server.suspend("eva", null)
        for (mazzo in listOf(ana, luis, eva)) assertEquals("", seen(mazzo))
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
    fun blockingFromAListTakesThemOutOfItWithoutExpellingThem() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        join(ana, eva)
        seen(luis)
        luis.openMember(member(luis, "Eva"))
        runCurrent()
        assertFalse(shop(luis).canExpel("luis", "eva"))

        assertEquals(CommunityResult.Done, luis.expelAndBlock(OtherPlayer("eva", "Eva"), emptyList()))

        assertEquals("Shop: Ana Owner, Luis Member", text(luis))
        assertFalse(luis.navigation.value.canGoBack)
        assertEquals("Shop: Ana Owner, Luis Member, Eva Member", seen(ana))
        luis.unblock(OtherPlayer("eva", "Eva"))
        assertEquals("Shop: Ana Owner, Luis Member, Eva Member", text(luis))
    }

    @Test
    fun whoeverRunsItCanExpelWhomTheyBlockExceptItsOwner() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        join(ana, eva)
        ana.setAdmin(shop(ana), member(ana, "Luis"), isAdmin = true)
        seen(luis)
        assertEquals(listOf(false, false, true), listOf("ana", "luis", "eva").map { shop(luis).canExpel("luis", it) })

        // Expelling is not lost if the connection is.
        server.isReachable = false
        assertEquals(CommunityResult.Failed, luis.expelAndBlock(OtherPlayer("eva", "Eva"), listOf(shop(luis))))
        server.isReachable = true
        assertEquals("Shop: Ana Owner, Luis Admin, Eva Member", seen(luis))

        assertEquals(CommunityResult.Done, luis.expelAndBlock(OtherPlayer("eva", "Eva"), listOf(shop(luis))))
        assertEquals("Shop: Ana Owner, Luis Admin", seen(ana))
        assertEquals("", seen(eva))
        assertEquals(listOf("Eva"), luis.friends.value!!.blocked.map { it.name })

        // Luis stopped being an Admin meanwhile, so nothing is done.
        join(ana, eva)
        luis.unblock(OtherPlayer("eva", "Eva"))
        seen(luis)
        ana.setAdmin(shop(ana), member(ana, "Luis"), isAdmin = false)
        assertEquals(CommunityResult.Changed, luis.expelAndBlock(OtherPlayer("eva", "Eva"), listOf(shop(luis))))
        assertEquals(emptyList(), luis.friends.value!!.blocked)
    }

    @Test
    fun blockingSomeoneWhoAskedDeclinesItAndLaterOnesReachOnlyTheOthers() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        val code = codeOfShop(ana)
        join(ana, luis)
        ana.setAdmin(shop(ana), member(ana, "Luis"), isAdmin = true)
        eva.askToJoin(code)
        assertEquals("Shop: Ana Owner, Luis Admin, request of Eva", seen(ana))

        ana.block(OtherPlayer("eva", "Eva"))

        assertEquals("Shop: Ana Owner, Luis Admin", text(ana))
        assertEquals(0, ana.friendNews.value.badge)
        assertEquals("", seen(eva))
        eva.askToJoin(code)
        assertEquals("Shop: Ana Owner, Luis Admin", seen(ana))
        assertEquals("Shop: Ana Owner, Luis Admin, request of Eva", seen(luis))
    }

    @Test
    fun aSuspendedOwnerLosesTheRoleAndReturnsAsAMember() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        join(ana, eva)
        ana.setAdmin(shop(ana), member(ana, "Eva"), isAdmin = true)

        server.suspend("ana", "Insults")
        assertEquals("Shop: Luis Member, Eva Owner", seen(luis))
        seen(eva)
        assertEquals(listOf("Shop: Owner"), news(eva))

        server.suspend("ana", null)
        assertEquals("Shop: Ana Member, Luis Member, Eva Owner", seen(ana))
        assertEquals(emptyList(), news(ana))
    }

    @Test
    fun aSuspendedOwnerKeepsTheRoleWhileThereIsNobodyElse() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        server.suspend("ana", "Insults")
        server.suspend("ana", null)
        assertEquals("Shop: Ana Owner", seen(ana))

        join(ana, luis)
        server.suspend("luis", "Insults")
        server.suspend("ana", "Insults")
        server.suspend("luis", null)
        assertEquals("Shop: Luis Owner", seen(luis))
    }

    @Test
    fun aCommunityIsReportedFromInsideAndBeforeJoining() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        join(ana, luis)
        assertEquals(listOf(ReportReason.OffensiveName, ReportReason.Impersonation, ReportReason.SomethingElse), ReportReason.ofCommunity)

        val found = eva.findCommunity(codeOfShop(ana)) as FoundCommunity
        assertEquals(ReportResult.Done, eva.reportCommunity(found.id, ReportReason.OffensiveName, ""))
        assertEquals(ReportResult.AlreadyReported, eva.reportCommunity(found.id, ReportReason.Impersonation, ""))
        assertEquals(ReportResult.Failed, luis.reportCommunity(shop(luis).id, ReportReason.SomethingElse, " "))
        assertEquals(ReportResult.Done, luis.reportCommunity(shop(luis).id, ReportReason.SomethingElse, " It is a scam "))
        assertEquals(listOf("eva reports Shop for OffensiveName: ", "luis reports Shop for SomethingElse: It is a scam"), server.reports())

        // The outcome comes also if it was closed.
        server.closeCommunity("Shop")
        server.closeReports(tookAction = true)
        assertEquals("", seen(luis))
        assertEquals(listOf("Shop: null"), news(luis))
        luis.opened()
        runCurrent()
        assertEquals(listOf(true), luis.reportOutcomes.value.map { it.tookAction })
        luis.closed()
    }

    @Test
    fun aCommunityWhoseNameWasRemovedHasNoneUntilWhoeverRunsItChoosesAnother() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        server.removeCommunityName("Shop")
        assertEquals(": Ana Owner, Luis Member", seen(luis))

        seen(ana)
        assertEquals(CommunityResult.Done, ana.renameCommunity(ana.communities.value!!.communities.single(), "Club"))
        assertEquals("Club: Ana Owner, Luis Member", seen(luis))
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
    fun eachMemberOffersWhatExceedsTheirPlaysetAndNeverAKeptCopy() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        for (mazzo in listOf(luis, eva)) join(ana, mazzo)
        own(ana, "OP01-025" to 5)
        own(luis, "OP01-016" to 4, "OP01-016_p1" to 2, "OP01-025" to 4)
        luis.keep(setOf(PrintingId("en", "OP01-016_p1")), true)
        // Without a Playset there are no Spares.
        own(eva, "OP01-016" to 3, "OP01-016_p1" to 3, "OP02-024" to 7, "OP01-075" to 9)
        listOf(luis, eva, ana).forEach { it.sync() }

        assertEquals(mapOf("Ana" to 1, "Luis" to 2, "Eva" to 5), offered(ana))
        assertEquals(listOf("OP01-016 2: OP01-016 up to 2"), spares(ana, "luis"))
        assertEquals(listOf("OP01-016 2: OP01-016 up to 2, OP01-016_p1 up to 2", "OP02-024 3: OP02-024 up to 3"), spares(ana, "eva"))
        assertEquals(listOf("OP02", "OP01"), ana.memberFilters("eva").first().sets())
    }

    @Test
    fun theSparesOfAMemberAreSearchedFilteredAndSortedAsACollection() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        own(ana, "OP01-016" to 4, "OP01-025" to 1)
        // Of the first Card more of each Printing could be asked for than of the last one, but fewer in total.
        own(luis, "OP01-016" to 3, "OP01-016_p1" to 3, "OP01-025" to 5, "OP02-024" to 7)
        listOf(luis, ana).forEach { it.sync() }
        openMember(ana, "Luis")
        assertEquals(OpenMember("luis"), ana.navigation.value.screen)
        fun numbers(all: List<OwnedCard>) = all.map { "${it.card.number} ${it.total}, you ${it.playerCopies}" }

        ana.browseFriend(Browsing(order = Order.Copies))
        assertEquals(listOf("OP02-024 3, you 0", "OP01-016 2, you 4", "OP01-025 1, you 1"), numbers(ana.memberSpares("luis").first()))
        ana.browseFriend(Browsing(playset = PlaysetFilter.Incomplete, text = "zoro"))
        assertEquals(listOf("OP01-025 1, you 1"), numbers(ana.memberSpares("luis").first()))

        // As with anything opened again.
        openMember(ana, "Luis")
        assertEquals(Browsing(), ana.friendBrowsing.value)
    }

    @Test
    fun theSparesOfAMemberGoByTheirValue() = communitiesTest(
        downloadValues = { """{"day": "${Clock.System.now().toString().take(10)}", "printings": {"OP01-016": 100, "OP01-025": 500}, "cards": {}}""" },
    ) { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        own(luis, "OP01-016" to 5, "OP01-025" to 5, "OP02-024" to 5)
        listOf(luis, ana).forEach { it.sync() }
        ana.opened()
        openMember(ana, "Luis")

        suspend fun ordered(order: Order): List<String> {
            ana.browseFriend(Browsing(order = order))
            runCurrent()
            return ana.memberSpares("luis").first().map { it.card.number }
        }

        assertEquals(listOf("OP01-025", "OP01-016", "OP02-024"), ordered(Order.MostValuable))
        assertEquals(listOf("OP01-016", "OP01-025", "OP02-024"), ordered(Order.LeastValuable))
    }

    @Test
    fun aMemberWhoIsAlsoAFriendOpensTheWholeCollection() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        own(luis, "OP01-016" to 5, "OP01-016_p1" to 1, "OP01-025" to 1)
        luis.keep(setOf(PrintingId("en", "OP01-016_p1")), true)
        luis.sync()
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        runCurrent()
        ana.sync()

        assertEquals(2, offered(ana)["Luis"])
        openMember(ana, "Luis")
        assertEquals(OpenFriend("luis"), ana.navigation.value.screen)
        assertEquals(emptyList(), spares(ana, "luis"))

        // Only a member again, though nothing of his changed.
        ana.endFriendship(ana.friendList.value.single())
        ana.sync()
        assertEquals(2, offered(ana)["Luis"])
        assertEquals(listOf("OP01-016 2: OP01-016 up to 2"), spares(ana, "luis"))
    }

    @Test
    fun sparesGoAtOnceWithWhoeverLeavesAndComeOnlyOnceAccepted() = communitiesTest { ana, luis, eva ->
        ana.createCommunity("Shop")
        own(luis, "OP01-016" to 5)
        own(eva, "OP01-016" to 6)
        join(ana, luis)
        eva.askToJoin(codeOfShop(ana))
        assertEquals(mapOf("Ana" to 0, "Luis" to 1), offered(ana))
        assertEquals(emptyMap(), offered(eva))
        openMember(ana, "Luis")

        luis.leaveCommunity(shop(luis))

        assertEquals(mapOf("Ana" to 0), offered(ana))
        assertEquals(emptyList(), spares(ana, "luis"))
        assertEquals(emptyList(), spares(luis, "ana"))
        assertEquals(Tab.Collection, ana.navigation.value.screen)

        assertEquals(CommunityResult.Done, answer(ana, isAccepting = true))
        assertEquals(mapOf("Ana" to 0, "Eva" to 2), offered(ana))
        ana.expel(shop(ana), shop(ana).members.single { it.name == "Eva" })
        assertEquals(mapOf("Ana" to 0), offered(ana))
        assertEquals(emptyList(), spares(eva, "ana"))
    }

    @Test
    fun whoeverIsBlockedOffersNothingAndStillShowsToTheOwner() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        own(luis, "OP01-016" to 5)
        luis.sync()
        assertEquals(1, offered(ana)["Luis"])

        luis.block(OtherPlayer("ana", "Ana"))

        assertEquals(mapOf("Ana" to 0), offered(ana))
        assertEquals("Shop: Ana Owner, Luis Member", seen(ana))
    }

    @Test
    fun sparesAreDownloadedOnlyIfSomethingChanged() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        own(luis, "OP01-016" to 5)
        luis.sync()
        ana.sync()
        val sent = server.sparesSent

        repeat(2) { ana.sync() }
        assertEquals(sent, server.sparesSent)
        assertEquals(1, offered(ana)["Luis"])

        // The job stores another limit.
        server.copyLimits += "OP01-016" to 2
        assertEquals(3, offered(ana)["Luis"])
        assertEquals(sent + 1, server.sparesSent)

        luis.keep(setOf(PrintingId("en", "OP01-016")), true)
        luis.sync()
        assertEquals(0, offered(ana)["Luis"])
        assertEquals(emptyList(), spares(ana, "luis"))
    }

    @Test
    fun withoutAConnectionTheSparesAreAsLastDownloaded() = runTest {
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device()) }
        ana.createCommunity("Shop")
        join(ana, luis)
        own(luis, "OP01-016" to 5)
        luis.sync()
        ana.sync()
        server.isReachable = false
        val opened = mazzo(databases.first(), server = server.device())

        assertEquals(1, offered(opened)["Luis"])
        assertEquals(listOf("OP01-016 1: OP01-016 up to 1"), spares(opened, "luis"))

        opened.signOut()
        assertEquals(emptyList(), spares(opened, "luis"))
        databases.forEach { it.close() }
    }

    @Test
    fun aPrintingOfAMemberThatThisPhoneDoesNotKnowYetShowsItsNumber() = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        server.copyLimits += "OP99-001" to 4
        val newer = parseCatalogue(testCatalogue).withStandIns(setOf(PrintingId("en", "OP99-001_p1")))
        val printing = newer.ownedCards(listOf(OwnedPrinting("en", "OP99-001_p1", 1))).single().copiesByPrinting.single().printing
        repeat(5) { luis.addPrinting(printing) }
        runCurrent()
        luis.sync()

        assertEquals(1, offered(ana)["Luis"])
        assertEquals(listOf("OP99-001 1: OP99-001_p1 up to 1"), spares(ana, "luis"))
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
        val spares = """
            [{"player": "luis", "version": 3, "spares": [{"language": "en", "printing": "OP01-016", "offered": 2, "most": 1}]},
             {"player": "eva", "version": 4, "spares": null}]
        """
        val members = listOf(DownloadedMember("luis", 3, listOf(DownloadedSpares("en", "OP01-016", 2, 1))), DownloadedMember("eva", 4, null))
        assertEquals(members, Json.decodeFromString(spares))
        assertEquals(found(members = 1), Json.decodeFromString("""{"id": "$SHOP", "name": "Shop", "members": 1, "isMember": false, "hasAsked": false}"""))
    }

    @Test
    fun twoMembersProposeTradesAskingOnlyForWhatTheOtherOneOffers() = tradesTest { ana, luis ->
        ana.startTrade(OtherPlayer("luis", "Luis"), printing(ana, "OP01-016"))
        runCurrent()

        assertEquals(OpenTrade("luis"), ana.navigation.value.screen)
        suspend fun found(isGiven: Boolean) =
            ana.searchForTrade("", isGiven).first().map { "${it.printing.id} ${it.quantity} of ${it.inCollection}" }
        assertEquals(listOf("OP01-016 1 of 2", "OP01-016_p1 0 of 2"), found(isGiven = false))
        assertEquals(listOf("OP01-025 0 of 3"), found(isGiven = true))
        // The two that he offers can be of any Printing.
        add(ana, "OP01-016_p1", isGiven = false)
        with(ana.tradeDraft.value!!) {
            assertEquals("Luis", other.name)
            assertTrue(canBeSent)
            assertEquals(listOf(false, false), received.map { canAdd(it, isGiven = false) })
            assertEquals(listOf(false, false), received.map { isShort(it, isGiven = false) || leavesDeckShort(it) })
        }
        add(ana, "OP01-016", isGiven = false)
        assertFalse(ana.tradeDraft.value!!.canBeSent)
        assertEquals(ProposeResult.Unavailable, ana.proposeTrade())
        add(ana, "OP01-016", isGiven = false, -1)
        add(ana, "OP01-025", isGiven = true, 3)
        assertEquals(ProposeResult.Done, ana.proposeTrade())

        luis.sync()
        runCurrent()
        assertEquals("Ana [Shop] Pending: gives OP01-016 x1, OP01-016_p1 x1, gets OP01-025 x3", trade(luis))
        assertEquals("Luis [Shop] Pending: gives OP01-025 x3, gets OP01-016 x1, OP01-016_p1 x1", trade(ana))
        assertFalse(luis.trades.value!!.single().friendHasToUpdate)
    }

    @Test
    fun twoMembersChangeItInTurnsAndAcceptItThoughItAsksForNoSparesAnyMore() = tradesTest { ana, luis ->
        propose(ana, "luis", gets = "OP01-016")
        luis.sync()
        runCurrent()
        // He asks for what she does not offer.
        luis.startChange(luis.trades.value!!.single())
        assertEquals(emptyList(), luis.searchForTrade("", isGiven = false).first())
        add(luis, "OP01-016", isGiven = true, 1)
        assertEquals(ProposeResult.Done, luis.proposeTrade())
        // Now he has only the Playset, and she can still leave what he gave.
        repeat(2) { luis.removeOne(luis.collection.value!!.single().copiesByPrinting.last()) }
        luis.sync()
        ana.sync()
        runCurrent()
        assertEquals(emptyList(), spares(ana, "luis"))
        val changed = ana.trades.value!!.single()
        ana.startChange(changed)
        runCurrent()
        with(ana.tradeDraft.value!!) {
            assertEquals(false to false, isShort(received.single(), isGiven = false) to canAdd(received.single(), isGiven = false))
        }

        assertEquals(TradeCheck(AnswerResult.Done), ana.checkTrade(changed))
        assertEquals(AnswerResult.Done, ana.act(changed, TradeAction.Accept))

        assertEquals("Luis [Shop] Accepted: gives , gets OP01-016 x2", trade(ana))
        assertEquals(listOf("OP01-016 x2", "OP01-025 x3"), server.collection("ana"))
        // They can undo it as two Friends do.
        assertTrue(ana.trades.value!!.single().canBeUndone)
        assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.AskUndo))
        luis.sync()
        runCurrent()
        assertEquals(AnswerResult.Done, luis.act(luis.trades.value!!.single(), TradeAction.AcceptUndo))
        assertEquals(listOf("OP01-025 x3"), server.collection("ana"))
    }

    @Test
    fun aTradeShowsEveryCommunityThatTheTwoShareAndNoneBetweenFriends() = tradesTest { ana, luis ->
        propose(ana, "luis", gets = "OP01-016")
        assertEquals(listOf("Shop"), ana.trades.value!!.single().communities)

        luis.createCommunity("Club")
        runCurrent()
        ana.askToJoin(luis.communities.value!!.communities.single { it.name == "Club" }.code)
        luis.sync()
        runCurrent()
        val club = luis.communities.value!!.communities.single { it.name == "Club" }
        luis.answerJoinRequest(club, club.requests.single(), isAccepting = true)
        ana.sync()
        runCurrent()
        assertEquals(listOf("Club", "Shop"), ana.trades.value!!.single().communities)
        // Nothing is lost with only one of them.
        assertEquals(0, ana.tradesLostWithout(shop(ana)).first())
        ana.leaveCommunity(shop(ana))
        runCurrent()
        assertEquals(listOf("Club"), ana.trades.value!!.single().communities)

        assertEquals(RequestResult.Done, ana.requestFriend(OtherPlayer("luis", "Luis")))
        assertEquals(RequestResult.Done, luis.requestFriend(OtherPlayer("ana", "Ana")))
        ana.sync()
        runCurrent()
        assertEquals(emptyList(), ana.trades.value!!.single().communities)
        assertEquals(0, ana.tradesLostWithout(ana.communities.value!!.communities.single()).first())
    }

    @Test
    fun leavingBeingExpelledAndDeletingEndWhatWaitsForBoth() {
        val ways = listOf<suspend TestScope.(Mazzo, Mazzo) -> CommunityResult>(
            { _, luis -> luis.leaveCommunity(shop(luis)) },
            { ana, _ -> ana.expel(shop(ana), member(ana, "Luis")) },
            { ana, _ -> ana.deleteCommunity(shop(ana)) },
        )
        for (end in ways) {
            server = SimulatedServer()
            endingTest(end)
        }
    }

    private fun endingTest(end: suspend TestScope.(Mazzo, Mazzo) -> CommunityResult) = tradesTest { ana, luis ->
        propose(ana, "luis", gets = "OP01-016")
        luis.sync()
        runCurrent()
        luis.act(luis.trades.value!!.single(), TradeAction.Accept)
        luis.act(luis.trades.value!!.single(), TradeAction.AskUndo)
        propose(ana, "luis", gets = "OP01-016")
        luis.startTrade(OtherPlayer("ana", "Ana"))
        add(luis, "OP01-016", isGiven = true)
        listOf(luis, ana).forEach { it.sync() }
        runCurrent()
        listOf(ana, luis).forEach { it.seeTrades() }
        runCurrent()
        assertEquals(listOf(1, 1), listOf(ana, luis).map { it.tradesLostWithout(shop(it)).first() })
        assertEquals(2, ana.friendNews.value.trades + luis.friendNews.value.trades)

        assertEquals(CommunityResult.Done, end(ana, luis))
        listOf(luis, ana).forEach { it.sync() }
        runCurrent()

        assertEquals("Luis [] Accepted: gives , gets OP01-016 x1", trade(ana))
        assertEquals("Ana [] Accepted: gives OP01-016 x1, gets ", trade(luis))
        for (mazzo in listOf(ana, luis)) {
            val left = mazzo.trades.value!!.single()
            assertEquals(emptyList(), TradeAction.entries.filter(left::allows))
            assertEquals(AnswerResult.Changed, mazzo.act(left, TradeAction.AskUndo))
            assertEquals(0, mazzo.friendNews.value.newTrades)
        }
        // The one that he was filling in goes too.
        assertNull(luis.tradeDraft.value)
        assertEquals(Tab.Collection, luis.navigation.value.screen)
    }

    @Test
    fun endingAFriendshipEndsThemThoughTheTwoStillShareACommunity() = tradesTest { ana, luis ->
        for ((one, other) in listOf(ana to "luis", luis to "ana")) one.requestFriend(OtherPlayer(other, other))
        listOf(ana, luis).forEach { it.sync() }
        runCurrent()
        for (i in 1..2) {
            propose(ana, "luis", gets = "OP01-016")
            luis.sync()
            runCurrent()
            if (i == 1) luis.act(luis.trades.value!!.single(), TradeAction.Accept)
        }

        luis.endFriendship(luis.friendList.value.single())
        listOf(luis, ana).forEach { it.sync() }
        runCurrent()

        assertEquals("Luis [Shop] Accepted: gives , gets OP01-016 x1", trade(ana))
        for (mazzo in listOf(ana, luis)) {
            assertFalse(mazzo.trades.value!!.single().canBeUndone)
            assertEquals(AnswerResult.Changed, mazzo.act(mazzo.trades.value!!.single(), TradeAction.AskUndo))
        }
        // They are members to each other now.
        propose(ana, "luis", gets = "OP01-016")
        assertEquals(2, ana.trades.value!!.size)
    }

    @Test
    fun aMemberIsAskedToBeAFriendWithoutTheirCode() = tradesTest { ana, luis ->
        assertEquals(RequestResult.Done, ana.requestFriend(OtherPlayer("luis", "Luis")))
        assertEquals(listOf("Luis"), ana.friends.value!!.sent.map { it.name })
        luis.refreshFriends()
        assertEquals(listOf("Ana"), luis.friends.value!!.received.map { it.name })

        luis.leaveCommunity(shop(luis))
        assertEquals(RequestResult.Nobody, luis.requestFriend(OtherPlayer("ana", "Ana")))
        server.isReachable = false
        assertEquals(RequestResult.Failed, luis.requestFriend(OtherPlayer("ana", "Ana")))
    }

    @Test
    fun aBlockedMemberCannotPropose() = tradesTest { ana, luis ->
        luis.startTrade(OtherPlayer("ana", "Ana"))
        add(luis, "OP01-016", isGiven = true)
        ana.block(OtherPlayer("luis", "Luis"))

        assertEquals(ProposeResult.NotRelated, luis.proposeTrade())
        assertEquals(RequestResult.Nobody, luis.requestFriend(OtherPlayer("ana", "Ana")))
    }

    /** Ana and Luis are not Friends and share the shop, of which she is the Owner. She has 3 of OP01-025, and he offers 2 of OP01-016. */
    private fun tradesTest(test: suspend TestScope.(Mazzo, Mazzo) -> Unit) = communitiesTest { ana, luis, _ ->
        ana.createCommunity("Shop")
        join(ana, luis)
        own(ana, "OP01-025" to 3)
        own(luis, "OP01-016" to 4, "OP01-016_p1" to 2)
        listOf(luis, ana).forEach { it.sync() }
        runCurrent()
        test(ana, luis)
    }

    private suspend fun printing(mazzo: Mazzo, id: String) = mazzo.search(id.substringBefore('_')).first { it.printing.id == id }.printing

    /** To the Trade being filled in. */
    private suspend fun TestScope.add(mazzo: Mazzo, id: String, isGiven: Boolean, copies: Int = 1) {
        mazzo.changeTrade(isGiven, printing(mazzo, id), copies)
        runCurrent()
    }

    private suspend fun TestScope.propose(mazzo: Mazzo, to: String, gets: String) {
        mazzo.startTrade(OtherPlayer(to, to), printing(mazzo, gets))
        runCurrent()
        assertEquals(ProposeResult.Done, mazzo.proposeTrade())
        runCurrent()
    }

    /** The only Trade, as `Luis [Shop] Pending: gives OP01-025 x3, gets OP01-016 x1`. */
    private fun TestScope.trade(mazzo: Mazzo): String {
        runCurrent()
        fun text(side: List<TradedCopies>) = side.joinToString { "${it.printing.id} x${it.quantity}" }
        return mazzo.trades.value!!.single()
            .let { "${it.friendName} ${it.communities} ${it.state}: gives ${text(it.given)}, gets ${text(it.received)}" }
    }

    /** Ana, Luis and Eva, each one on their phone and with a name. */
    private fun communitiesTest(
        downloadValues: suspend () -> String = { error("No connection") },
        test: suspend TestScope.(Mazzo, Mazzo, Mazzo) -> Unit,
    ) = runTest {
        val databases = List(3) { testDatabase() }
        val (ana, luis, eva) = databases.zip(listOf("Ana", "Luis", "Eva")) { database, name -> signedIn(database, name, server.device(), downloadValues = downloadValues) }
        test(ana, luis, eva)
        databases.forEach { it.close() }
    }

    private fun found(members: Int, isMember: Boolean = false, hasAsked: Boolean = false) =
        FoundCommunity(SHOP, "Shop", members, isMember, hasAsked)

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

    /** How many Spares each member of the shop offers after a sync, by name. */
    private suspend fun TestScope.offered(mazzo: Mazzo): Map<String, Int> {
        mazzo.sync()
        runCurrent()
        val offered = mazzo.sparesOffered.first()
        return mazzo.communities.value!!.communities.flatMap { it.members }
            .mapNotNull { member -> offered[member.player]?.let { member.name to it } }.toMap()
    }

    /** What a member offers, as `OP01-016 2: OP01-016 up to 2, OP01-016_p1 up to 1`. */
    private suspend fun TestScope.spares(mazzo: Mazzo, player: String): List<String> {
        runCurrent()
        return mazzo.memberSpares(player).first().map { row ->
            "${row.card.number} ${row.total}: " + row.copiesByPrinting.joinToString { "${it.printing.id} up to ${it.quantity}" }
        }
    }

    private fun TestScope.openMember(mazzo: Mazzo, name: String) {
        mazzo.openMember(shop(mazzo).members.single { it.name == name })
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
