package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What a push shows and when a phone registers to get them, at the app seam, with a simulated Firebase. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsTest {
    private val server = SimulatedServer()

    @Test
    fun aRequestAndItsAnswerAreShown() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")

        push("ana", "RequestReceived", "Luis", ana)
        push("ana", "RequestAccepted", "Eva", ana)

        assertEquals(listOf(PushKind.RequestReceived to "Luis", PushKind.RequestAccepted to "Eva"), ana.shown)
    }

    @Test
    fun whatAFriendDoesWithATradeIsShown() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")

        for (kind in tradeKinds.map { it.name }) push("ana", kind, "Luis", ana)

        assertEquals(tradeKinds.map { it to "Luis" }, ana.shown)
    }

    @Test
    fun aTradeKeepsOneNotificationWithItsLatestNews() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")

        push("ana", "TradeProposed", "Luis", ana, id = "one")
        push("ana", "TradeProposed", "Luis", ana, id = "other")
        push("ana", "TradeProposed", "Luis", ana, id = "one")
        push("ana", "TradeChanged", "Luis", ana, id = "one")
        push("ana", "TradeDeclined", "Luis", ana, id = "one")

        assertEquals(listOf(PushKind.TradeDeclined to "Luis", PushKind.TradeProposed to "Luis"), ana.shown)
        // It is silent only when it repeats the one that is showing.
        assertEquals(listOf(true, true, false, true, true), ana.sounds)

        push("ana", "TradeAgreed", "Luis", ana, id = "other")
        push("ana", "TradeCancelled", "Luis", ana, id = "other")
        assertEquals(PushKind.TradeCancelled to "Luis", ana.shown.last())
        assertEquals(listOf(true, true), ana.sounds.takeLast(2))

        ana.mazzo.seeTrades()
        assertEquals(emptyList(), ana.shown)
        push("ana", "TradeDeclined", "Luis", ana, id = "one")
        assertEquals(true, ana.sounds.last())
    }

    /** From a server that is not updated yet, and those about Friends. */
    @Test
    fun withoutAnIdThereIsOneForEachKindAndPlayer() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")

        for (kind in listOf("TradeRecorded", "TradeRecorded", "TradeAccepted", "RequestReceived")) push("ana", kind, "Luis", ana)
        push("ana", "RequestReceived", "Eva", ana)

        assertEquals(4, ana.shown.size)
        assertEquals(listOf(true, false, true, true, true), ana.sounds)
    }

    @Test
    fun seeingTheTradesClearsTheirNotificationsAndKeepsThoseOfFriends() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        for (kind in PushKind.entries) push("ana", kind.name, "Luis", ana)

        ana.mazzo.seeTrades()

        assertEquals((PushKind.entries - tradeKinds.toSet()).map { it to "Luis" }, ana.shown)
    }

    @Test
    fun aCommunityKeepsOneNotificationForItsRequestsAndOnlyTheFirstSounds() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")

        push("ana", "JoinRequested", "Luis", ana, id = "shop", community = "Shop")
        push("ana", "JoinRequested", "Eva", ana, id = "shop", community = "Shop")
        push("ana", "JoinRequested", "Luis", ana, id = "club", community = "Club")

        assertEquals(listOf(PushKind.JoinRequested to "Eva", PushKind.JoinRequested to "Luis"), ana.shown)
        assertEquals(listOf("Shop", "Club"), ana.communities)
        assertEquals(listOf(true, false, true), ana.sounds)

        ana.dismissAll()
        push("ana", "JoinRequested", "Dani", ana, id = "shop", community = "Shop")
        assertEquals(true, ana.sounds.last())
    }

    @Test
    fun beingAcceptedInACommunityStaysBesideTheRequestsToJoinIt() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")

        push("ana", "JoinAccepted", null, ana, id = "shop", community = "Shop")
        push("ana", "JoinRequested", "Eva", ana, id = "shop", community = "Shop")

        assertEquals(listOf(PushKind.JoinAccepted to "", PushKind.JoinRequested to "Eva"), ana.shown)
        assertEquals(listOf("Shop", "Shop"), ana.communities)
        assertEquals(listOf(true, true), ana.sounds)
    }

    @Test
    fun seeingTheCommunitiesClearsOnlyTheirNotifications() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        for (kind in PushKind.entries) push("ana", kind.name, "Luis", ana)

        ana.mazzo.seeCommunities()

        assertEquals((PushKind.entries - communityKinds).map { it to "Luis" }, ana.shown)
    }

    @Test
    fun withMazzoOnScreenAPushAboutACommunityBringsTheRequest() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val database = testDatabase()
        val luis = signedIn(database, "Luis", server.device())
        ana.mazzo.createCommunity("Shop")
        ana.mazzo.opened()
        runCurrent()
        luis.askToJoin(ana.mazzo.communities.value!!.communities.single().code)
        runCurrent()
        assertEquals(0, ana.mazzo.friendNews.value.joinRequests)

        push("ana", "JoinRequested", "Luis", ana, id = "shop", community = "Shop")
        runCurrent()

        assertEquals(emptyList(), ana.shown)
        assertEquals(1, ana.mazzo.friendNews.value.joinRequests)
        database.close()
    }

    /** Nothing else on the phone says that it arrived, so it shows with Mazzo on the screen too, and no tab clears it. */
    @Test
    fun theMaintainerHasOneNotificationHoweverManyReportsCome() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val report = mapOf("kind" to "Report", "signIn" to server.phones.getValue("ana's phone").second)

        ana.mazzo.receive(report)
        ana.mazzo.opened()
        ana.mazzo.receive(report)
        ana.mazzo.seeRequests()
        ana.mazzo.seeTrades()

        assertEquals(listOf(PushKind.Report to ""), ana.shown)
        assertEquals(listOf(true, false), ana.sounds)
    }

    @Test
    fun onlyAPhoneWithAnAccountAndPermissionRegisters() = notificationsTest { ana ->
        ana.open()
        assertEquals(0, ana.asked)

        ana.areAllowed = false
        signIn(ana.mazzo, "Ana")
        ana.open()
        assertEquals(0, ana.asked)
        assertEquals(emptyMap(), server.phones)

        // The player answers Android's dialog.
        ana.areAllowed = true
        ana.mazzo.registerOrRemovePhone()
        runCurrent()
        assertEquals(mapOf("ana's phone" to "ana"), registered())
    }

    /** Not even with Google. */
    @Test
    fun aPhoneRegistersOnlyOnceThePlayerAcceptsTheTerms() = notificationsTest { ana ->
        ana.mazzo.signIn { GoogleToken("ana", "") }
        ana.open()
        assertEquals(0, ana.asked)
        ana.mazzo.registerPhone("ana's phone")
        assertEquals(emptyMap(), server.phones)

        ana.mazzo.acceptTerms()
        runCurrent()
        assertEquals(mapOf("ana's phone" to "ana"), registered())
    }

    @Test
    fun aPhoneRegistersAgainEveryTimeThatMazzoOpens() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        // As when Firebase said that it no longer existed.
        server.phones.clear()

        server.isReachable = false
        ana.open()
        assertEquals(emptyMap(), registered())

        server.isReachable = true
        ana.open()
        assertEquals(mapOf("ana's phone" to "ana"), registered())
    }

    @Test
    fun aPhoneRegistersWhenThePlayerSignsInAgainAfterTheSessionExpired() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        server.phones.clear()
        ana.device.expire()
        ana.open()
        assertEquals(emptyMap(), registered())

        signIn(ana.mazzo, "Ana")
        assertEquals(mapOf("ana's phone" to "ana"), registered())
    }

    /** A phone restored from the backup of another has its value until it signs in, and must not take the other one away. */
    @Test
    fun signingInAgainAfterTheSessionExpiredRegistersThePhoneWithAnotherValue() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val before = server.phones.getValue("ana's phone")
        ana.device.expire()
        ana.open()
        assertEquals(before, server.phones["ana's phone"])

        signIn(ana.mazzo, "Ana")

        val (player, signIn) = server.phones.getValue("ana's phone")
        assertEquals("ana", player)
        assertNotEquals(before.second, signIn)
        push("ana", "RequestReceived", "Luis", ana)
        assertEquals(listOf(PushKind.RequestReceived to "Luis"), ana.shown)
    }

    @Test
    fun notificationsTurnedOffWhileTheSessionWasExpiredTakeTheIdAwayFromGoogle() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        ana.device.expire()
        ana.open()
        ana.areAllowed = false

        signIn(ana.mazzo, "Ana")

        // The server still has the phone with the value of before, until Firebase says that it no longer exists.
        assertEquals(false, ana.isKnownToGoogle)
    }

    @Test
    fun aPushThatArrivesDuringASignOutLeavesNothingShown() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val isShowing = CompletableDeferred<Unit>()
        val hasSignedOut = CompletableDeferred<Unit>()
        ana.whileShowing = {
            isShowing.complete(Unit)
            runBlocking { hasSignedOut.await() }
        }

        // As on Android, on a thread of its own.
        val receiving = launch(Dispatchers.Default) { push("ana", "RequestReceived", "Luis", ana) }
        isShowing.await()
        ana.mazzo.signOut()
        hasSignedOut.complete(Unit)
        receiving.join()

        assertEquals(emptyList(), ana.shown)
    }

    @Test
    fun aPushForAnAccountThatLeftThePhoneIsDiscarded() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val (_, old) = server.phones.getValue("ana's phone")

        ana.mazzo.signOut()
        ana.mazzo.receive(mapOf("kind" to "RequestReceived", "name" to "Luis", "signIn" to old))
        assertEquals(emptyList(), ana.shown)

        // Even with the same player again, or another one.
        for (name in listOf("Ana", "Eva")) {
            signIn(ana.mazzo, name)
            assertNotEquals(old, server.phones.getValue("ana's phone").second)
            ana.mazzo.receive(mapOf("kind" to "RequestReceived", "name" to "Luis", "signIn" to old))
            assertEquals(emptyList(), ana.shown)
            ana.mazzo.signOut()
        }
    }

    @Test
    fun aKindFromANewerServerIsDiscarded() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")

        push("ana", "SomethingNew", "Luis", ana)

        assertEquals(emptyList(), ana.shown)
    }

    @Test
    fun withMazzoOnScreenAPushSyncsAtOnceAndShowsNothing() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val database = testDatabase()
        val luis = signedIn(database, "Luis", server.device())
        ana.mazzo.opened()
        runCurrent()
        luis.requestFriend(ana.mazzo.friends.value!!.code)
        runCurrent()
        assertEquals(0, ana.mazzo.friendNews.value.requests)

        for (kind in PushKind.entries - PushKind.Report) push("ana", kind.name, "Luis", ana)
        runCurrent()

        assertEquals(emptyList(), ana.shown)
        assertEquals(1, ana.mazzo.friendNews.value.requests)
        database.close()
    }

    @Test
    fun seeingTheFriendsAndRequestsTakesTheirNotificationsAwayOnThatPhoneOnly() = runTest {
        val databases = List(2) { testDatabase() }
        val (one, other) = databases.mapIndexed { index, database ->
            Phone("phone $index", this) { mazzo(database, server = it.device, notifications = it) }
        }
        signIn(one.mazzo, "Ana")
        signIn(other.mazzo, "Ana")
        for (kind in PushKind.entries) push("ana", kind.name, "Luis", one, other)

        one.mazzo.seeRequests()

        assertEquals((tradeKinds + communityKinds + PushKind.Report).map { it to "Luis" }, one.shown)
        assertEquals(PushKind.entries.map { it to "Luis" }, other.shown)
        databases.forEach { it.close() }
    }

    @Test
    fun signingOutTakesTheNotificationsAndThePhoneAway() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        for (kind in PushKind.entries) push("ana", kind.name, "Luis", ana)

        ana.mazzo.signOut()

        assertEquals(emptyList(), ana.shown)
        assertEquals(emptyMap(), registered())
        assertEquals(false, ana.isKnownToGoogle)
    }

    @Test
    fun signingOutWorksWithoutAConnectionAndTheNextPlayerGetsThePhone() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        push("ana", "RequestReceived", "Luis", ana)
        server.isReachable = false

        ana.mazzo.signOut()
        runCurrent()

        assertEquals(null, ana.mazzo.account.value)
        assertEquals(emptyList(), ana.shown)
        // The server did not know, so it goes on sending.
        assertEquals(mapOf("ana's phone" to "ana"), registered())
        push("ana", "RequestReceived", "Luis", ana)
        assertEquals(emptyList(), ana.shown)

        server.isReachable = true
        signIn(ana.mazzo, "Eva")
        assertEquals(mapOf("ana's phone" to "eva"), registered())
    }

    @Test
    fun cancellingASignInTakesThePhoneAwayToo() = notificationsTest { ana ->
        val database = testDatabase()
        own(signedIn(database, "Ana", server.device()), "OP01-016" to 1)
        advanceTimeBy(2.seconds)
        own(ana.mazzo, "OP01-025" to 1)
        signIn(ana.mazzo, "Ana")
        assertNotNull(ana.mazzo.joinChoice.value)
        assertEquals(mapOf("ana's phone" to "ana"), registered())

        ana.mazzo.cancelSignIn()
        runCurrent()

        assertEquals(emptyMap(), registered())
        assertEquals(false, ana.isKnownToGoogle)
        database.close()
    }

    @Test
    fun anExpiredSessionKeepsThePhoneAndItsNotifications() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        ana.device.expire()
        ana.open()

        assertEquals(mapOf("ana's phone" to "ana"), registered())
        push("ana", "RequestReceived", "Luis", ana)
        assertEquals(listOf(PushKind.RequestReceived to "Luis"), ana.shown)
    }

    @Test
    fun openingMazzoWithNotificationsOffTakesThePhoneAwayUntilTheyAreOnAgain() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")

        ana.areAllowed = false
        ana.open()
        assertEquals(emptyMap(), registered())

        ana.areAllowed = true
        ana.open()
        assertEquals(mapOf("ana's phone" to "ana"), registered())
    }

    @Test
    fun aTapOpensFriendsAndKeepsATradeBehind() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val trade = OpenTrade("luis")
        ana.mazzo.selectTab(Tab.Friends)
        ana.mazzo.showInFriends(FriendsPart.Trades)
        ana.mazzo.open(trade)
        ana.mazzo.startAdding()

        ana.mazzo.handle(Opening.Friends)

        with(ana.mazzo.navigation.value) { assertEquals(listOf<Any>(Tab.Friends, FriendsPart.Friends, false), listOf(screen, friendsPart, isAdding)) }
        ana.mazzo.goBack()
        assertEquals(trade, ana.mazzo.navigation.value.screen)
    }

    @Test
    fun aTapOnOneAboutATradeOpensTheTradesAndKeepsAnotherBehind() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val trade = OpenTrade("luis")
        ana.mazzo.selectTab(Tab.Friends)
        ana.mazzo.open(trade)
        ana.mazzo.startAdding()

        ana.mazzo.handle(Opening.Trades)

        with(ana.mazzo.navigation.value) { assertEquals(listOf<Any>(Tab.Friends, FriendsPart.Trades, false), listOf(screen, friendsPart, isAdding)) }
        ana.mazzo.goBack()
        assertEquals(trade, ana.mazzo.navigation.value.screen)
    }

    @Test
    fun aTapOnOneAboutACommunityOpensTheCommunitiesAndKeepsATradeBehind() = notificationsTest { ana ->
        signIn(ana.mazzo, "Ana")
        val trade = OpenTrade("luis")
        ana.mazzo.selectTab(Tab.Friends)
        ana.mazzo.open(trade)
        ana.mazzo.startAdding()

        ana.mazzo.handle(Opening.Communities)

        with(ana.mazzo.navigation.value) {
            assertEquals(listOf<Any>(Tab.Friends, FriendsPart.Communities, false), listOf(screen, friendsPart, isAdding))
        }
        ana.mazzo.goBack()
        assertEquals(trade, ana.mazzo.navigation.value.screen)
    }

    @Test
    fun signingInWithAnAccountThatHasANameIsTheTimeToAsk() = notificationsTest { ana ->
        signInAsAnother(ana, "Ana")

        assertTrue(isTime(ana.mazzo))
    }

    /** Signing in without the permission deletes the id of an earlier account. */
    @Test
    fun allowingThemWhileTheOldIdIsBeingDeletedRegistersThePhone() = notificationsTest { ana ->
        val deleting = CompletableDeferred<Unit>()
        ana.beforeDeleting = deleting::await
        ana.areAllowed = false
        signInAsAnother(ana, "Ana")
        runCurrent()

        ana.areAllowed = true
        ana.mazzo.registerOrRemovePhone()
        runCurrent()
        deleting.complete(Unit)
        runCurrent()

        assertTrue(ana.isKnownToGoogle)
        assertEquals(mapOf("ana's phone" to "ana"), registered())
    }

    @Test
    fun anAccountWithoutANameIsAskedOnceItHasOneAndFriendsOpens() = notificationsTest { ana ->
        ana.mazzo.signIn { GoogleToken("ana", "") }
        ana.mazzo.acceptTerms()
        assertFalse(isTime(ana.mazzo))

        ana.mazzo.changeName("Ana")
        assertFalse(isTime(ana.mazzo))

        ana.mazzo.selectTab(Tab.Friends)
        assertTrue(isTime(ana.mazzo))
    }

    @Test
    fun theTermsGoBeforeAskingForNotifications() = notificationsTest { ana ->
        val database = testDatabase()
        signedIn(database, "Ana", server.device())
        server.requiredTerms = 2

        ana.mazzo.signIn { GoogleToken("ana", "") }
        assertFalse(isTime(ana.mazzo))
        assertNotNull(ana.mazzo.termsToAccept.value)

        ana.mazzo.acceptTerms()
        assertTrue(isTime(ana.mazzo))
        database.close()
    }

    @Test
    fun theJoinQuestionGoesBeforeAskingForNotifications() = notificationsTest { ana ->
        val database = testDatabase()
        own(signedIn(database, "Ana", server.device()), "OP01-016" to 1)
        advanceTimeBy(2.seconds)
        own(ana.mazzo, "OP01-025" to 1)

        ana.mazzo.signIn { GoogleToken("ana", "") }
        assertFalse(isTime(ana.mazzo))
        assertNotNull(ana.mazzo.joinChoice.value)

        ana.mazzo.addToAccount()
        assertTrue(isTime(ana.mazzo))
        database.close()
    }

    @Test
    fun aPlayerAlreadySignedInIsNotAskedUntilFriendsOpens() = reopenedTest { mazzo, _ ->
        assertFalse(isTime(mazzo))

        mazzo.selectTab(Tab.Friends)
        assertTrue(isTime(mazzo))

        mazzo.startAdding()
        assertFalse(isTime(mazzo))
    }

    @Test
    fun sendingARequestFromAFriendLinkAsksOnceTheLinkCloses() = reopenedTest { mazzo, luis ->
        val code = luis.friends.value!!.code
        mazzo.handle(Opening.Link("https://mazzo.vukio.dev/add/$code"))
        assertFalse(isTime(mazzo))

        assertEquals(RequestResult.Done, mazzo.requestFriend(code))
        assertFalse(isTime(mazzo))

        mazzo.closeLink()
        assertTrue(isTime(mazzo))
        assertNotEquals<Screen>(Tab.Friends, mazzo.navigation.value.screen)
    }

    /** Android may close Mazzo while "request sent" is still on the screen. */
    @Test
    fun aRequestSentBeforeMazzoClosedStillAsksWhenItOpensAgain() = runTest {
        val databases = List(2) { testDatabase() }
        val phone = Phone("ana's phone", this) { mazzo(databases[0], server = it.device, notifications = it) }
        signIn(phone.mazzo, "Ana")
        val code = signedIn(databases[1], "Luis", server.device()).friends.value!!.code
        phone.mazzo.handle(Opening.Link("https://mazzo.vukio.dev/add/$code"))
        assertEquals(RequestResult.Done, phone.mazzo.requestFriend(code))
        assertFalse(isTime(phone.mazzo))

        val reopened = mazzo(databases[0], server = phone.device, notifications = phone)
        reopened.opened()
        assertTrue(isTime(reopened))
        databases.forEach { it.close() }
    }

    @Test
    fun signingInStillAsksAfterMazzoClosesAtTheTerms() = runTest {
        val databases = List(2) { testDatabase() }
        signedIn(databases[1], "Ana", server.device())
        server.requiredTerms = 2
        val phone = Phone("ana's phone", this) { mazzo(databases[0], server = it.device, notifications = it) }
        phone.mazzo.signIn { GoogleToken("ana", "") }
        runCurrent()

        val reopened = mazzo(databases[0], server = phone.device, notifications = phone)
        reopened.opened()
        assertFalse(isTime(reopened))

        reopened.acceptTerms()
        assertTrue(isTime(reopened))
        databases.forEach { it.close() }
    }

    @Test
    fun closingAFriendLinkWithoutSendingAnythingDoesNotAsk() = reopenedTest { mazzo, luis ->
        mazzo.handle(Opening.Link("https://mazzo.vukio.dev/add/${luis.friends.value!!.code}"))
        mazzo.closeLink()

        assertFalse(isTime(mazzo))
    }

    @Test
    fun askingToJoinFromACommunityLinkAsksOnceTheLinkCloses() = reopenedTest { mazzo, luis ->
        luis.createCommunity("Shop")
        runCurrent()
        val code = luis.communities.value!!.communities.single().code
        mazzo.handle(Opening.Link("https://mazzo.vukio.dev/join/$code"))

        assertEquals(CommunityResult.Done, mazzo.askToJoin(code))
        assertFalse(isTime(mazzo))

        mazzo.closeLink()
        assertTrue(isTime(mazzo))
    }

    @Test
    fun acceptingARequestIsTheTimeToAsk() = reopenedTest { mazzo, luis ->
        mazzo.refreshFriends()
        luis.requestFriend(mazzo.friends.value!!.code)
        mazzo.refreshFriends()
        assertFalse(isTime(mazzo))

        assertTrue(mazzo.acceptRequest(mazzo.friends.value!!.received.single()))
        assertTrue(isTime(mazzo))
    }

    @Test
    fun aBuildWithoutNotificationsNeverAsks() = runTest {
        val databases = List(2) { testDatabase() }
        signedIn(databases[0], "Ana", server.device())
        val ana = mazzo(databases[1], server = server.device())

        ana.signIn { GoogleToken("ana", "") }
        ana.selectTab(Tab.Friends)

        assertFalse(isTime(ana))
        databases.forEach { it.close() }
    }

    /** A phone whose Firebase answers at once. */
    private inner class Phone(private val id: String, private val test: TestScope, open: (Phone) -> Mazzo) : Notifications {
        override var areAllowed = true
        /** Those on the screen of the phone. */
        val shown get() = byTag.values.map { (kind, name) -> kind to name }

        /** The Community that each of those names. */
        val communities get() = byTag.values.map { it.third }
        private val byTag = mutableMapOf<String, Triple<PushKind, String, String>>()

        /** What it did for each push. */
        val sounds = mutableListOf<Boolean>()
        val device = server.device()

        /** How many times Mazzo asked Firebase for the id. */
        var asked = 0
            private set

        /** Whether Google has an id of this phone. */
        var isKnownToGoogle = false
            private set
        val mazzo = open(this)

        override fun register() {
            asked++
            isKnownToGoogle = true
            test.backgroundScope.launch { mazzo.registerPhone(id) }
        }

        /** What happens between receiving a push and its notification being on the screen. */
        var whileShowing: () -> Unit = {}

        override fun shown(tag: String) = byTag[tag]?.first

        override fun show(tag: String, kind: PushKind, name: String, community: String, isRepeated: Boolean) {
            whileShowing()
            byTag[tag] = Triple(kind, name, community)
            sounds += !isRepeated
        }

        override fun clear(kinds: Set<PushKind>) {
            byTag.values.removeAll { (kind) -> kind in kinds }
        }

        fun dismissAll() = byTag.clear()

        /** What Google waits for before it deletes the id. */
        var beforeDeleting: suspend () -> Unit = {}

        override suspend fun unregister() {
            beforeDeleting()
            if (server.isReachable) isKnownToGoogle = false
        }

        /** The player opens Mazzo and leaves it. */
        fun open() {
            mazzo.opened()
            test.runCurrent()
            mazzo.closed()
        }
    }

    private fun registered() = server.phones.mapValues { (_, registration) -> registration.first }

    private val tradeKinds = PushKind.entries.filter { it.part == FriendsPart.Trades }
    private val communityKinds = setOf(PushKind.JoinRequested, PushKind.JoinAccepted)

    /**
     * What the server sends when another player with that [name] does something, to the Trade or the [community] with that [id]
     * if there is one.
     */
    private suspend fun push(
        player: String, kind: String, name: String?, vararg phones: Phone, id: String? = null, community: String? = null,
    ) {
        val signIns = server.phones.values.filter { it.first == player }.map { it.second }
        assertEquals(phones.size, signIns.size)
        val about = mapOf("kind" to kind) +
            listOfNotNull(name?.let { "name" to it }, id?.let { "id" to it }, community?.let { "community" to it })
        phones.zip(signIns).forEach { (phone, signIn) -> phone.mazzo.receive(about + ("signIn" to signIn)) }
    }

    private fun TestScope.isTime(mazzo: Mazzo): Boolean {
        runCurrent()
        return mazzo.isTimeForNotifications.value
    }

    /** Signs in on [phone] with an account that already has that [name], made on another phone. */
    private suspend fun TestScope.signInAsAnother(phone: Phone, name: String) {
        val database = testDatabase()
        signedIn(database, name, server.device())
        phone.mazzo.signIn { GoogleToken(name.lowercase(), "") }
        database.close()
    }

    /** Ana, who was signed in when Mazzo started, and Luis. */
    private fun reopenedTest(test: suspend TestScope.(ana: Mazzo, luis: Mazzo) -> Unit) = runTest {
        val databases = List(2) { testDatabase() }
        val phone = Phone("ana's phone", this) { mazzo(databases[0], server = it.device, notifications = it) }
        signIn(phone.mazzo, "Ana")
        val reopened = mazzo(databases[0], server = phone.device, notifications = phone)
        reopened.opened()
        runCurrent()
        test(reopened, signedIn(databases[1], "Luis", server.device()))
        databases.forEach { it.close() }
    }

    private fun notificationsTest(test: suspend TestScope.(ana: Phone) -> Unit) = runTest {
        val database = testDatabase()
        test(Phone("ana's phone", this) { mazzo(database, server = it.device, notifications = it) })
        database.close()
    }
}
