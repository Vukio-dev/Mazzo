package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** What opens Mazzo other than its icon, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class OpeningTest {
    @Test
    fun addCardsDoesTheSameAsThePlusAndGoingBackReturnsToTheTrade() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(Opening.AddCards)
        // Another one while adding changes nothing.
        ana.handle(Opening.AddCards)
        assertTrue(ana.navigation.value.isAdding)

        ana.goBack()
        assertFalse(ana.navigation.value.isAdding)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    @Test
    fun newDeckAsksForItsNameInDecksAndCreatesNothingBefore() = mazzoTest { mazzo ->
        create(mazzo, "Zoro")
        mazzo.startAdding()

        mazzo.handle(Opening.NewDeck)

        assertEquals(Tab.Decks, mazzo.navigation.value.screen)
        assertFalse(mazzo.navigation.value.isAdding)
        assertTrue(mazzo.navigation.value.isNamingDeck)

        mazzo.stopNamingDeck()
        assertFalse(mazzo.navigation.value.isNamingDeck)
        assertEquals(Tab.Decks, mazzo.navigation.value.screen)
        assertEquals(listOf("Zoro"), decks(mazzo).map { it.name })
    }

    @Test
    fun newDeckKeepsATradeInAnotherTab() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(Opening.NewDeck)
        assertEquals(Tab.Decks, ana.navigation.value.screen)

        ana.selectTab(Tab.Friends)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    @Test
    fun newDeckKeepsATradeThatStartedInADeck() = tradeTest { ana, luis ->
        create(ana, "Zoro")
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(Opening.NewDeck)
        assertTrue(ana.navigation.value.isNamingDeck)
        ana.createDeck("Nami")
        ana.goBack()

        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    @Test
    fun aShortcutClosesWhatWouldCoverIt() = mazzoTest { mazzo ->
        for (opening in listOf(Opening.AddCards, Opening.NewDeck)) {
            mazzo.enlarge(mazzo.search("OP01-016").first().printing)
            mazzo.importDeck("4xOP01-016")
            runCurrent()
            mazzo.handle(opening)
            runCurrent()
            assertNull(mazzo.large.value)
            assertNull(mazzo.importing.value)
        }
    }

    @Test
    fun aSharedDeckOpensOverATradeAndKeepsIt() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(Opening.SharedDeck("Look at my deck:\n4xOP01-016"))
        runCurrent()
        assertEquals("4/50", assertIs<DeckImport.Ready>(ana.importing.value).counter)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))

        ana.createImported("Nami")
        assertEquals(OpenDeck(decks(ana).single().id), ana.navigation.value.screen)
        ana.selectTab(Tab.Friends)
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    /** An image without a text arrives as an empty one. */
    @Test
    fun aShareWithoutADeckSaysSo() = mazzoTest { mazzo ->
        for (text in listOf("", "See you at 18:00 at the shop?")) {
            mazzo.handle(Opening.SharedDeck(text))
            runCurrent()
            assertEquals(DeckImport.Editing(text, DeckImport.Reason.NoDeck), mazzo.importing.value)
        }
        assertEquals(emptyList(), decks(mazzo))
    }

    @Test
    fun aSharedDeckTakesThePlaceOfWhatWouldCoverIt() = mazzoTest { mazzo ->
        mazzo.nameNewDeck()
        mazzo.enlarge(mazzo.search("OP01-016").first().printing)
        mazzo.importDeck("4xOP01-016")
        runCurrent()

        mazzo.handle(Opening.SharedDeck("2xOP01-016"))
        runCurrent()

        assertFalse(mazzo.navigation.value.isNamingDeck)
        assertNull(mazzo.large.value)
        assertEquals("2/50", assertIs<DeckImport.Ready>(mazzo.importing.value).counter)
    }

    @Test
    fun aFriendLinkAsksOverATradeWithoutLosingIt() = tradeTest { ana, luis ->
        ana.selectTab(Tab.Friends)
        ana.startTrade(luis)
        fillIn(ana)

        ana.handle(link("MZ-7K4QP"))
        runCurrent()

        assertEquals("MZ-7K4QP", asked(ana))
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)

        // What "See Collection" does if they are Friends already.
        ana.closeLink()
        ana.openFriend(luis)
        assertEquals(OpenFriend(luis.player), ana.navigation.value.screen)
        ana.goBack()
        assertEquals(OpenTrade(luis.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
    }

    @Test
    fun aFriendLinkAsksWhileAddingCardsAndItsFriendOpensOverThem() = tradeTest { ana, luis ->
        ana.startAdding()
        ana.handle(link("MZ-7K4QP"))
        runCurrent()
        assertEquals("MZ-7K4QP", asked(ana))
        assertTrue(ana.navigation.value.isAdding)

        repeat(2) { ana.openFriend(luis) }
        assertFalse(ana.navigation.value.isAdding)
        assertEquals(OpenFriend(luis.player), ana.navigation.value.screen)
        ana.goBack()
        assertEquals(Tab.Collection, ana.navigation.value.screen)
    }

    @Test
    fun seeCollectionClosesWhatWouldCoverIt() = tradeTest { ana, luis ->
        ana.nameNewDeck()
        ana.importDeck("4xOP01-016")
        runCurrent()

        ana.openFriend(luis)
        runCurrent()

        assertFalse(ana.navigation.value.isNamingDeck)
        assertNull(ana.importing.value)
        assertEquals(OpenFriend(luis.player), ana.navigation.value.screen)
    }

    @Test
    fun aCommunityLinkAsksOverATradeWithoutLosingItOrSendingAnything() = runTest {
        val server = SimulatedServer()
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device()) }
        ana.requestFriend(luis.friends.value!!.code)
        luis.requestFriend(ana.friends.value!!.code)
        ana.sync()
        own(ana, "OP01-016" to 1)
        luis.createCommunity("Shop")
        runCurrent()
        val code = luis.communities.value!!.communities.single().code
        val friend = ana.friendList.value.single()
        ana.selectTab(Tab.Friends)
        ana.startTrade(friend)
        fillIn(ana)

        ana.handle(communityLink(code))
        runCurrent()

        assertEquals(code, asked(ana))
        assertTrue(ana.link.value!!.isOfCommunity)
        assertEquals(FoundCommunity(luis.communities.value!!.communities.single().id, "Shop", members = 1, isMember = false, hasAsked = false), ana.findCommunity(code))
        ana.closeLink()
        ana.sync()
        runCurrent()
        assertEquals(Communities(), ana.communities.value)
        assertNull(ana.link.value)
        assertEquals(OpenTrade(friend.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))
        databases.forEach { it.close() }
    }

    @Test
    fun aCommunityLinkWaitsInCommunitiesForAnAccountAndAName() = mazzoTest { ana ->
        ana.startAdding()
        ana.handle(communityLink("MC-7K4QP2AB"))
        runCurrent()
        assertTrue(ana.link.value!!.isWaiting)
        assertEquals(Tab.Friends, ana.navigation.value.screen)
        assertEquals(FriendsPart.Communities, ana.navigation.value.friendsPart)
        assertFalse(ana.navigation.value.isAdding)

        ana.signIn { GoogleToken("ana", "") }
        ana.acceptTerms()
        runCurrent()
        assertTrue(ana.link.value!!.isWaiting)

        ana.changeName("Ana")
        runCurrent()
        assertEquals("MC-7K4QP2AB", asked(ana))
    }

    /** Some apps add them to the links that they show. */
    @Test
    fun theQueryAndTheFragmentOfALinkAreIgnored() = tradeTest { ana, _ ->
        for (added in listOf("?fbclid=IwAR0-x_y", "#top", "?a=1&b=/2#top", "?")) {
            for ((link, code) in listOf(link("MZ-7K4QP$added") to "MZ-7K4QP", communityLink("MC-7K4QP2AB$added") to "MC-7K4QP2AB")) {
                ana.handle(link)
                runCurrent()
                assertEquals(code, asked(ana), added)
                ana.closeLink()
                runCurrent()
            }
        }
    }

    @Test
    fun onlyTheLinksThatMazzoSharesAreAccepted() = tradeTest { ana, _ ->
        for (address in listOf(
            "http://mazzo.vukio.dev/add/MZ-7K4QP",
            "https://mazzo.vukio.dev.example.com/add/MZ-7K4QP",
            "https://mazzoxvukio.dev/add/MZ-7K4QP",
            "https://mazzo.vukio.dev/privacy.html",
            "https://mazzo.vukio.dev/add/",
            "https://mazzo.vukio.dev/add/MZ-7K4Q",
            "https://mazzo.vukio.dev/add/MZ-7K4QPP",
            "https://mazzo.vukio.dev/add/MZ-7K4QU",
            "https://mazzo.vukio.dev/add/mz-7k4qp",
            "https://mazzo.vukio.dev/add/MZ-7K4QP/more",
            "https://mazzo.vukio.dev/add/MZ-7K4QP/?a=1",
            "https://mazzo.vukio.dev/add/MZ-7K4QPP?a=1",
            "https://mazzo.vukio.dev/add/?code=MZ-7K4QP",
            "https://example.com/?to=https://mazzo.vukio.dev/add/MZ-7K4QP",
            "http://mazzo.vukio.dev/join/MC-7K4QP2AB",
            "https://mazzo.vukio.dev.example.com/join/MC-7K4QP2AB",
            "https://mazzo.vukio.dev/join/",
            "https://mazzo.vukio.dev/join/MC-7K4QP2A",
            "https://mazzo.vukio.dev/join/MC-7K4QP2ABC",
            "https://mazzo.vukio.dev/join/MC-7K4QP2AU",
            "https://mazzo.vukio.dev/join/mc-7k4qp2ab",
            "https://mazzo.vukio.dev/join/MC-7K4QP2AB/more",
            "https://mazzo.vukio.dev/join/?code=MC-7K4QP2AB",
            "https://example.com/?to=https://mazzo.vukio.dev/join/MC-7K4QP2AB",
            // The code of one at the address of the other.
            "https://mazzo.vukio.dev/join/MZ-7K4QP",
            "https://mazzo.vukio.dev/add/MC-7K4QP2AB",
        )) {
            ana.handle(Opening.Link(address))
            runCurrent()
            assertNull(ana.link.value, address)
        }
    }

    @Test
    fun aFriendLinkIsHandledOnceAndForgottenWhenMazzoCloses() = runTest {
        val server = SimulatedServer()
        val phone = server.device()
        val database = testDatabase()
        val ana = signedIn(database, "Ana", phone)
        ana.handle(link("MZ-7K4QP"))
        runCurrent()
        ana.closeLink()
        runCurrent()
        assertNull(ana.link.value)

        // The same one, tapped again.
        ana.handle(link("MZ-7K4QP"))
        runCurrent()
        assertEquals("MZ-7K4QP", asked(ana))

        val reopened = mazzo(database, server = phone)
        runCurrent()
        assertNull(reopened.link.value)
        database.close()
    }

    @Test
    fun aFriendLinkThatOpensMazzoAsksWithoutGoingToFriends() = runTest {
        val phone = SimulatedServer().device()
        val database = testDatabase()
        signedIn(database, "Ana", phone)

        val ana = mazzo(database, server = phone)
        // Before the account is read from the phone.
        ana.handle(link("MZ-7K4QP"))
        runCurrent()

        assertEquals("MZ-7K4QP", asked(ana))
        assertEquals(CodeOwner.Self, ana.findPlayer(ana.also { it.refreshFriends() }.friends.value!!.code))
        assertEquals(Tab.Collection, ana.navigation.value.screen)
        database.close()
    }

    @Test
    fun aFriendLinkWaitsInFriendsForAnAccountAndAName() = mazzoTest { ana ->
        ana.startAdding()
        ana.handle(link("MZ-7K4QP"))
        runCurrent()
        assertTrue(ana.link.value!!.isWaiting)
        assertEquals(Tab.Friends, ana.navigation.value.screen)
        assertFalse(ana.navigation.value.isAdding)

        // The same one goes to Friends again.
        ana.selectTab(Tab.Decks)
        ana.handle(link("MZ-7K4QP"))
        runCurrent()
        assertEquals(Tab.Friends, ana.navigation.value.screen)

        ana.signIn { null }
        runCurrent()
        assertTrue(ana.link.value!!.isWaiting)

        ana.signIn { GoogleToken("ana", "") }
        runCurrent()
        assertTrue(ana.link.value!!.isWaiting)

        ana.acceptTerms()
        runCurrent()
        assertTrue(ana.link.value!!.isWaiting)

        ana.changeName("Ana")
        runCurrent()
        assertEquals("MZ-7K4QP", asked(ana))
    }

    @Test
    fun anExpiredSessionKeepsTheLinkAndTheTradeUntilSigningInAgain() = runTest {
        val server = SimulatedServer()
        val databases = List(2) { testDatabase() }
        val phone = server.device()
        val ana = signedIn(databases[0], "Ana", phone)
        val luis = signedIn(databases[1], "Luis", server.device())
        val code = luis.friends.value!!.code
        ana.requestFriend(code)
        luis.requestFriend(ana.friends.value!!.code)
        ana.sync()
        own(ana, "OP01-016" to 1)
        val friend = ana.friendList.value.single()
        ana.selectTab(Tab.Friends)
        ana.startTrade(friend)
        fillIn(ana)

        phone.expire()
        ana.handle(link(code))
        runCurrent()
        assertEquals(code, asked(ana))
        // What the question does first, which finds out.
        assertEquals(FoundPlayer.Unreachable, ana.findPlayer(code))
        runCurrent()
        assertTrue(ana.link.value!!.isWaiting)
        assertEquals(Tab.Friends, ana.navigation.value.screen)

        // Neither the same link nor the tab take away the Trade behind.
        ana.handle(link(code))
        runCurrent()
        ana.selectTab(Tab.Friends)
        ana.signIn { GoogleToken("ana", "") }
        runCurrent()
        assertEquals(code, asked(ana))
        assertEquals(CodeOwner.AlreadyFriend(OtherPlayer("luis", "Luis")), ana.findPlayer(code))

        assertTrue(ana.navigation.value.canGoBack)
        ana.goBack()
        assertEquals(OpenTrade(friend.player), ana.navigation.value.screen)
        assertEquals(1, given(ana))

        // A Trade that starts over the screen to sign in leaves only one Friends behind.
        phone.expire()
        ana.handle(link(code))
        ana.findPlayer(code)
        runCurrent()
        assertEquals(Tab.Friends, ana.navigation.value.screen)
        ana.startTrade(friend)
        ana.goBack()
        assertEquals(Tab.Friends, ana.navigation.value.screen)
        assertFalse(ana.navigation.value.canGoBack)
        databases.forEach { it.close() }
    }

    @Test
    fun aFriendLinkWaitsUntilThePlayerChoosesWhatToKeep() = runTest {
        val server = SimulatedServer()
        val databases = List(2) { testDatabase() }
        own(signedIn(databases[0], "Ana", server.device()), "OP01-016" to 1).also { runCurrent() }
        advanceTimeBy(2.seconds)
        val other = mazzo(databases[1], server = server.device())
        own(other, "OP01-025" to 1)
        other.handle(link("MZ-7K4QP"))
        other.signIn { GoogleToken("ana", "") }
        runCurrent()
        assertEquals(SyncState.Refused, other.syncState.value)
        assertTrue(other.link.value!!.isWaiting)

        other.addToAccount()
        runCurrent()
        assertEquals("MZ-7K4QP", asked(other))
        databases.forEach { it.close() }
    }

    @Test
    fun aShortcutTakesThePlaceOfTheQuestionOfALinkButNotOfOneThatWaits() = tradeTest { ana, _ ->
        ana.handle(link("MZ-7K4QP"))
        runCurrent()
        ana.handle(Opening.AddCards)
        runCurrent()
        assertNull(ana.link.value)

        ana.signOut()
        ana.handle(link("MZ-7K4QP"))
        runCurrent()
        ana.handle(Opening.AddCards)
        runCurrent()
        assertTrue(ana.link.value!!.isWaiting)
        assertTrue(ana.navigation.value.isAdding)
    }

    private fun link(code: String) = Opening.Link("https://mazzo.vukio.dev/add/$code")

    private fun communityLink(code: String) = Opening.Link("https://mazzo.vukio.dev/join/$code")

    /** The code that Mazzo is asking about, over the screen. */
    private fun asked(mazzo: Mazzo) = mazzo.link.value?.takeIf { !it.isWaiting }?.code

    private fun TestScope.fillIn(mazzo: Mazzo) {
        runCurrent()
        mazzo.changeTrade(isGiven = true, mazzo.collection.value!!.single().copiesByPrinting.single().printing, 1)
        runCurrent()
    }

    private fun given(mazzo: Mazzo) = mazzo.tradeDraft.value?.given?.single()?.quantity

    /** Ana, who has a Copy and is a Friend of Luis. */
    private fun tradeTest(test: suspend TestScope.(ana: Mazzo, luis: Friend) -> Unit) = runTest {
        val server = SimulatedServer()
        val databases = List(2) { testDatabase() }
        val ana = signedIn(databases[0], "Ana", server.device())
        val luis = signedIn(databases[1], "Luis", server.device())
        ana.requestFriend(luis.friends.value!!.code)
        luis.requestFriend(ana.friends.value!!.code)
        ana.sync()
        own(ana, "OP01-016" to 1)
        test(ana, ana.friendList.value.single())
        databases.forEach { it.close() }
    }
}
