package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Accepting the terms of use, at the app seam, with a simulated server. */
@OptIn(ExperimentalCoroutinesApi::class)
class TermsTest {
    private val server = SimulatedServer()
    private val connection = MutableStateFlow(Connection.WiFi)

    @Test
    fun nothingLeavesThePhoneBeforeANewPlayerAccepts() = termsTest { ana ->
        ana.opened()
        own(ana, "OP01-016" to 2)
        signInOnly(ana)

        assertEquals(1, ana.termsToAccept.value)
        assertEquals(0, server.syncs)
        assertEquals(emptyMap(), server.phones)
        // Neither does what the player does next, nor does opening Mazzo again.
        assertEquals(NameResult.Failed, ana.changeName("Ana"))
        ana.sync()
        ana.closed()
        ana.opened()
        runCurrent()
        assertNull(server.name("ana"))
        assertEquals(0, server.syncs)

        ana.acceptTerms()
        runCurrent()

        assertNull(ana.termsToAccept.value)
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
        assertEquals(NameResult.Done, ana.changeName("Ana"))
    }

    @Test
    fun aNewPlayerWhoDoesNotAcceptIsSignedOutAndKeepsTheCards() = termsTest { ana ->
        own(ana, "OP01-016" to 2)
        create(ana, "Zoro")
        signInOnly(ana)

        ana.cancelSignIn()
        runCurrent()

        assertNull(ana.account.value)
        assertNull(ana.termsToAccept.value)
        assertEquals(emptyList(), server.collection("ana"))
        assertEquals(2, copies(ana))
        assertEquals(listOf("Zoro"), decks(ana).map { it.name })

        // Changing their mind counts everything once.
        signIn(ana, "Ana")
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
    }

    /** The first upload got lost, and the terms changed before the next one. */
    @Test
    fun notAcceptingKeepsTheCardsAlsoIfTheFirstUploadWasNotConfirmed() = termsTest { ana ->
        own(ana, "OP01-016" to 2)
        server.losesAnswers = true
        signInOnly(ana)
        ana.acceptTerms()
        server.losesAnswers = false
        server.requiredTerms = 2
        ana.sync()
        runCurrent()
        assertEquals(2, ana.termsToAccept.value)

        ana.cancelSignIn()
        runCurrent()

        assertNull(ana.account.value)
        assertEquals(2, copies(ana))
    }

    @Test
    fun aNewPlayerCanDeleteTheAccountInsteadAndKeepsTheCards() = termsTest { ana ->
        own(ana, "OP01-016" to 2)
        signInOnly(ana)

        assertTrue(ana.deleteAccount())
        runCurrent()

        assertNull(ana.account.value)
        assertEquals(2, copies(ana))
    }

    @Test
    fun aPlayerFromBeforeTheTermsAcceptsAndNothingIsLost() = termsTest { ana ->
        playerFromBefore(ana)
        own(ana, "OP01-025" to 1)

        ana.sync()
        runCurrent()
        assertEquals(1, ana.termsToAccept.value)
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))

        ana.acceptTerms()
        runCurrent()
        assertNull(ana.termsToAccept.value)
        assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), server.collection("ana"))
    }

    @Test
    fun aPlayerFromBeforeTheTermsCanSignOutOrDeleteTheAccount() = termsTest { ana ->
        playerFromBefore(ana)
        ana.sync()
        runCurrent()

        // Only undoes a sign-in that did not finish.
        ana.cancelSignIn()
        runCurrent()
        assertEquals("ana", ana.account.value?.player)

        ana.signOut()
        runCurrent()
        assertNull(ana.account.value)
        assertNull(ana.termsToAccept.value)
        assertEquals(emptyList(), ana.collection.value!!)
        assertEquals(listOf("OP01-016 x2"), server.collection("ana"))

        signInOnly(ana)
        assertTrue(ana.deleteAccount())
        assertNull(server.name("ana"))
    }

    @Test
    fun withoutAConnectionTheTermsWaitAndMazzoWorks() = termsTest { ana ->
        playerFromBefore(ana)
        ana.opened()
        server.isReachable = false
        ana.sync()
        runCurrent()
        assertNull(ana.termsToAccept.value)
        own(ana, "OP01-025" to 1)
        assertEquals(3, copies(ana))

        server.isReachable = true
        ana.sync()
        runCurrent()
        assertEquals(1, ana.termsToAccept.value)

        // It goes with the connection and comes back with it.
        connection.value = Connection.None
        runCurrent()
        assertNull(ana.termsToAccept.value)
        connection.value = Connection.WiFi
        runCurrent()
        assertEquals(1, ana.termsToAccept.value)

        server.isReachable = false
        ana.acceptTerms()
        runCurrent()
        assertNull(ana.termsToAccept.value)
        assertEquals(emptyMap(), server.acceptedTerms)
    }

    @Test
    fun aNewVersionAsksAgainWhateverThePlayerIsDoing() = termsTest { ana ->
        signIn(ana, "Ana")
        for ((version, action) in listOf<suspend () -> Unit>(
            { ana.sync() }, { ana.refreshFriends() }, { ana.changeName("Eva") }, { ana.findPlayer("MZ-7K4QP") },
        ).withIndex().map { (index, action) -> index + 2 to action }) {
            server.requiredTerms = version

            action()
            runCurrent()

            assertEquals(version, ana.termsToAccept.value)
            ana.acceptTerms()
            runCurrent()
            assertNull(ana.termsToAccept.value)
            assertEquals(version, server.acceptedTerms["ana"])
        }
        assertEquals("Ana", server.name("ana"))
    }

    /** The maintainer required another version while the player was reading. */
    @Test
    fun onlyTheVersionThatThePlayerSawIsAccepted() = termsTest { ana ->
        signInOnly(ana)
        server.requiredTerms = 2

        ana.acceptTerms()
        runCurrent()

        assertEquals(emptyMap(), server.acceptedTerms)
        assertEquals(2, ana.termsToAccept.value)
    }

    @Test
    fun theTermsGoBeforeTheNewsOfAnUpdate() = runTest {
        val database = testDatabase()
        suspend fun opened(version: String): Mazzo {
            val news = listOf(VersionNews("1.1.0", "", ""), VersionNews("1.0.13", "", "")).dropWhile { it.version != version }
            return mazzo(database, server = server.device().also { it.signIn(GoogleToken("ana", "")) }, changelog = news)
        }
        server.requiredTerms = 0
        signIn(opened("1.0.13"), "Ana")
        server.requiredTerms = 1

        val updated = opened("1.1.0")
        runCurrent()
        // Nothing is known yet.
        assertEquals(emptyList(), updated.whatsNew.value)
        updated.opened()
        runCurrent()
        assertEquals(1, updated.termsToAccept.value)
        assertEquals(emptyList(), updated.whatsNew.value)

        updated.acceptTerms()
        runCurrent()
        assertEquals(listOf("1.1.0"), updated.whatsNew.value.map { it.version })
        database.close()
    }

    /** Ana's phone and account have 2 Copies of OP01-016, from before the server asked for the terms. */
    private suspend fun TestScope.playerFromBefore(ana: Mazzo) {
        server.requiredTerms = 0
        own(ana, "OP01-016" to 2)
        signIn(ana, "Ana")
        server.requiredTerms = 1
    }

    private fun copies(mazzo: Mazzo) = mazzo.collection.value!!.sumOf { it.copies }

    private suspend fun TestScope.signInOnly(ana: Mazzo) {
        assertEquals(SignInResult.Done, ana.signIn { GoogleToken("ana", "") })
        runCurrent()
    }

    private fun termsTest(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        test(mazzo(database, server = server.device(), connection = connection))
        database.close()
    }
}
