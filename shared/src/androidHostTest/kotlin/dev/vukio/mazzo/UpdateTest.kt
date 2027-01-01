package dev.vukio.mazzo

import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Updating the app over the data of an older one, whose tables are in `schemas`. */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateTest {
    @Test
    fun theDecksOfAPhoneWithAnAccountSyncAfterTheUpdateThatAddsIt() = runTest {
        val file = File.createTempFile("mazzo", ".db")
        createDatabase(file, version = 5)
        val connection = BundledSQLiteDriver().open(file.path)
        connection.execSQL("INSERT INTO account (player, version, stage, `row`) VALUES ('ana', 7, 'Joined', 0)")
        connection.execSQL("INSERT INTO decks (id, name, format) VALUES ('1', 'Zoro', 'Standard')")
        connection.execSQL("INSERT INTO deck_cards (deck, section, card, quantity) VALUES ('1', 'Main', 'OP01-016', 4)")
        connection.close()
        val server = SimulatedServer()
        // Another phone, updated before.
        val other = testDatabase()
        val first = mazzo(other, server = server.device())
        create(first, "Nami")
        first.signIn { GoogleToken("ana", "") }
        first.acceptTerms()

        val database = Room.databaseBuilder<MazzoDatabase>(file.path).open(StandardTestDispatcher(testScheduler))
        val device = server.device().also { it.signIn(GoogleToken("ana", "")) }
        val updated = mazzo(database, server = device)
        updated.sync()
        runCurrent()

        assertEquals(listOf("Nami: ", "Zoro: OP01-016 x4"), server.decks("ana"))
        assertEquals(listOf("Nami", "Zoro"), decks(updated).map { it.name })
        database.close()
        other.close()
        file.delete()
    }

    @Test
    fun anUnsentTradeIsReversedOnceAndWaitsToBeAccepted() = updateTest { server, luis ->
        // Ana gave 4 having 3 and got 1. Later she added 2 of the first and removed the other one.
        val file = releasedPhone(
            account(version = 1), owned("OP01-016", 2),
            trade("mine", isSent = false), copies("mine", isGiven = true, "OP01-016", 4, removed = 3),
            copies("mine", isGiven = false, "OP01-025", 1, removed = 1),
            change("OP01-016", -4, trade = "mine"), change("OP01-025", 1, trade = "mine"), change("OP01-016", 2), change("OP01-025", -1),
        )
        // Without a connection, and closing the app.
        val device = server.device().also { it.resume("ana") }
        server.isReachable = false
        repeat(2) {
            opened(file, device) { ana ->
                assertEquals(listOf("OP01-016 x5"), collection(ana))
                assertEquals(listOf("mine by me, not sent: gave OP01-016 x4, got OP01-025 x1"), history(ana))
                ana.sync()
                assertEquals(SyncState.Unreachable, ana.syncState.value)
            }
        }
        server.isReachable = true

        opened(file, server) { ana ->
            ana.sync()
            assertEquals(listOf("OP01-016 x5"), server.collection("ana"))
            assertEquals(listOf("OP01-016 x5"), collection(ana))
            assertEquals(listOf("mine by me, Pending: gave OP01-016 x4, got OP01-025 x1"), history(ana))
            luis.sync()
            assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single()))
            ana.sync()
            // The Copy that she removed had not arrived yet, so there was nothing to remove.
            assertEquals(listOf("OP01-016 x1", "OP01-025 x1"), collection(ana))
            assertEquals(listOf("OP01-016 x4", "OP01-025 x1"), server.collection("luis"))
        }
    }

    @Test
    fun aHeldTradeIsReversedWithoutLosingTheEditsThatWaitedForIt() = updateTest { server, _ ->
        server.record("theirs", by = "luis", with = "ana", NewTradeCopies(isGiven = false, "en", "OP01-016", 1))
        server.accept("theirs", "ana")
        val file = releasedPhone(
            account(version = 5), owned("OP01-016", 2),
            trade("theirs", isSent = true, isMine = false, isUnseen = true), copies("theirs", isGiven = true, "OP01-016", 1, removed = 1),
            trade("mine", isSent = false, heldBy = "theirs"), copies("mine", isGiven = true, "OP01-016", 1, removed = 1),
            change("OP01-016", -1, trade = "mine"), change("OP01-016", 1),
        )

        opened(file, server) { ana ->
            assertEquals(listOf("OP01-016 x3"), collection(ana))
            ana.sync()
            assertEquals(listOf("OP01-016 x3"), collection(ana))
            assertEquals(listOf("OP01-016 x3"), server.collection("ana"))
            assertEquals(
                listOf("mine by me, Pending: gave OP01-016 x1, got ", "theirs by them, Accepted: gave OP01-016 x1, got "), history(ana),
            )
            // What she had not seen before the update is still new.
            assertEquals(FriendNews(trades = 1, newTrades = 1), ana.friendNews.value)
        }
    }

    @Test
    fun anUnsentUndoIsReversedAndTheTradeStaysAccepted() = updateTest { server, _ ->
        server.record("sent", by = "ana", with = "luis", *gave2AndGot1)
        server.accept("sent", "luis")
        val file = releasedPhone(
            account(version = 2), owned("OP01-016", 4),
            trade("sent", isSent = true, undone = "NotSent"), copies("sent", isGiven = true, "OP01-016", 2, removed = 2),
            copies("sent", isGiven = false, "OP01-025", 1, removed = 1),
            change("OP01-025", -1, trade = "sent", isUndo = true), change("OP01-016", 2, trade = "sent", isUndo = true), change("OP01-016", 1),
        )

        opened(file, server) { ana ->
            repeat(2) {
                assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), collection(ana))
                assertEquals(listOf("sent by me, Accepted: gave OP01-016 x2, got OP01-025 x1"), history(ana))
                assertEquals(FriendNews(), ana.friendNews.value)
                ana.sync()
            }
            assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), server.collection("ana"))
            assertEquals(listOf("OP01-016 x2", "OP01-025 x1"), server.collection("luis"))
            assertEquals(AnswerResult.Done, ana.act(ana.trades.value!!.single(), TradeAction.AskUndo))
        }
    }

    @Test
    fun whatTheServerHadRejectedIsStillExplained() = updateTest { server, _ ->
        server.record("sent", by = "ana", with = "luis", NewTradeCopies(isGiven = true, "en", "OP01-016", 1))
        server.accept("sent", "luis")
        val file = releasedPhone(
            account(version = 3), owned("OP01-016", 2),
            trade("sent", isSent = true, isRejected = true), copies("sent", isGiven = true, "OP01-016", 1, removed = 1),
            trade("mine", isSent = false, isRejected = true), copies("mine", isGiven = true, "OP01-016", 2, removed = 2),
        )

        opened(file, server) { ana ->
            ana.sync()
            runCurrent()
            assertEquals(listOf("OP01-016 x2"), collection(ana))
            val explained = List(2) { ana.rejection.value!!.also { ana.closeRejection(it) }.also { runCurrent() } }
            assertEquals(setOf("sent" to 1, "mine" to 2), explained.map { it.id to it.given.single().quantity }.toSet())
            assertNull(ana.rejection.value)
            assertEquals(listOf("sent by me, Accepted: gave OP01-016 x1, got "), history(ana))
            assertEquals(listOf("OP01-016 x2"), server.collection("ana"))
        }
    }

    @Test
    fun everythingIsDownloadedAgainAndNoneOfTheHistoryIsNew() = updateTest { server, _ ->
        server.record("accepted", by = "luis", with = "ana", NewTradeCopies(isGiven = false, "en", "OP01-016", 1))
        server.accept("accepted", "ana")
        server.record("undone", by = "ana", with = "luis", NewTradeCopies(isGiven = true, "en", "OP01-016", 1))
        server.accept("undone", "luis")
        server.undo("undone", asking = "ana", answering = "luis")
        server.record("pending", by = "luis", with = "ana", NewTradeCopies(isGiven = true, "en", "OP01-025", 1))
        // An older app got the last version without any of these.
        val file = releasedPhone(account(version = 1000), owned("OP01-016", 2))

        opened(file, server) { ana ->
            ana.sync()
            assertEquals(
                listOf(
                    "accepted by them, Accepted: gave OP01-016 x1, got ",
                    "pending by them, Pending: gave , got OP01-025 x1",
                    "undone by me, Accepted, ByPlayer: gave OP01-016 x1, got ",
                ),
                history(ana),
            )
            // Only the one that waits for her answer.
            assertEquals(FriendNews(trades = 1), ana.friendNews.value)
        }
    }

    @Test
    fun whatHadReachedTheServerIsNeitherRecordedNorAppliedTwice() = updateTest { server, luis ->
        server.record("undone", by = "ana", with = "luis", NewTradeCopies(isGiven = true, "en", "OP01-016", 1))
        server.accept("undone", "luis")
        server.undo("undone", asking = "ana", answering = "luis")
        server.record("mine", by = "ana", with = "luis", NewTradeCopies(isGiven = true, "en", "OP01-016", 2))
        server.accept("mine", "luis")
        // The answer never arrived.
        val file = releasedPhone(
            account(version = 2), owned("OP01-016", 1),
            trade("undone", isSent = true, undone = "NotSent"), copies("undone", isGiven = true, "OP01-016", 1, removed = 1),
            trade("mine", isSent = false), copies("mine", isGiven = true, "OP01-016", 2, removed = 2),
            change("OP01-016", 1, trade = "undone", isUndo = true), change("OP01-016", -2, trade = "mine"),
        )

        opened(file, server) { ana ->
            assertEquals(listOf("OP01-016 x2"), collection(ana))
            ana.sync()
            luis.sync()
            assertEquals(listOf("OP01-016 x1"), collection(ana))
            assertEquals(listOf("OP01-016 x1"), server.collection("ana"))
            assertEquals(listOf("OP01-016 x2", "OP01-025 x2"), server.collection("luis"))
            assertEquals(
                listOf("mine by me, Accepted: gave OP01-016 x2, got ", "undone by me, Accepted, ByPlayer: gave OP01-016 x1, got "), history(ana),
            )
            assertEquals(2, history(luis).size)
            assertEquals(FriendNews(), ana.friendNews.value)
        }
    }

    @Test
    fun aPhoneWhoseSessionExpiredOrThatLosesTheFirstAnswerSendsItsTradeOnce() = updateTest { server, luis ->
        val file = releasedPhone(*severalOfOnePrinting)
        server.recordForSeveral()
        opened(file, server.device()) { ana ->
            ana.sync()
            assertEquals(SyncState.Expired, ana.syncState.value)
            assertEquals(listOf("OP01-016 x1"), collection(ana))
            server.losesAnswers = true
            ana.signIn { GoogleToken("ana", "") }
            runCurrent()
            assertEquals(SyncState.Unreachable, ana.syncState.value)
        }
        server.losesAnswers = false

        opened(file, server) { ana ->
            ana.sync()
            luis.sync()
            assertEquals(listOf("OP01-016 x1"), collection(ana))
            assertEquals(listOf("OP01-016 x1"), server.collection("ana"))
            assertEquals(3, history(ana).size)
            assertEquals(2, luis.trades.value!!.count { it.waitsForPlayer })
        }
    }

    @Test
    fun aPhoneWith110GetsWhatIsOnTheWayAndNothingCountsAsNew() = updateTest { server, _ ->
        server.record("accepted", by = "luis", with = "ana", NewTradeCopies(isGiven = true, "en", "OP01-025", 1))
        server.accept("accepted", "ana")
        val other = testDatabase()
        val another = signedIn(other, "Ana", server.device())
        sendOnTheWay(another, "OP01-016" to 2)
        another.sync()
        // 1.1.0 got the last version and left out what is on the way. It had a Copy not sent yet.
        val file = phone(
            version = 26,
            "INSERT INTO account VALUES ('ana', 'Google ana', 'Ana', 1000, 'Joined', 0, 'her phone', 0, NULL)",
            owned("OP01-016", 4), "INSERT INTO pending (id, language, printing, change) VALUES ('added', 'en', 'OP01-016', 1)",
        )

        opened(file, server) { ana ->
            ana.sync()
            assertEquals(listOf("OP01-016 x2"), onTheWay(ana))
            assertEquals(listOf("OP01-016 x4", "OP01-025 x1"), collection(ana))
            assertEquals(listOf("OP01-016 x4", "OP01-025 x1"), server.collection("ana"))
            assertEquals(FriendNews(), ana.friendNews.value)
        }
        other.close()
    }

    @Test
    fun aPhoneWith110AndAnUnreleasedCardInADeckIsToldThatItIsAnother() = runTest {
        fun catalogue(date: String, card: String) = testCatalogue
            .replaceFirst("{", """{"published": "$date",""")
            .replace(""""cards": [""", """"cards": [{"number": "EB06-004", "category": "Character", "colors": ["Red"], "cost": 1, "copyLimit": 4, $card},""")
        val downloaded = catalogue("2026-12-23", """"name": "Higuma", "effect": "Draw 1 card.", "unreleased": true""").replace("\'", "\'\'")
        val file = phone(
            version = 26,
            "INSERT INTO downloaded VALUES (0, 0, '$downloaded')",
            "INSERT INTO decks VALUES ('deck', 'Zoro', 'Standard')",
            "INSERT INTO deck_cards VALUES ('deck', 'Main', 'EB06-004', 1)",
        )
        val database = Room.databaseBuilder<MazzoDatabase>(file.path).open(StandardTestDispatcher(testScheduler))
        val mazzo = mazzo(database, parseCatalogue(catalogue("2026-12-24", """"name": "Morgan", "effect": "[Blocker]"""")))
        runCurrent()

        assertEquals(listOf("Morgan"), mazzo.turnedNews.value.map { it.newName })
        database.close()
    }

    /** They are still asked when Friends opens. */
    @Test
    fun updatingIsNoReasonToAskForNotifications() = runTest {
        val file = phone(version = 30, "INSERT INTO account VALUES ('ana', 'Google ana', 'Ana', 1000, 'Joined', 0, 'her phone', 0, NULL)")
        val database = Room.databaseBuilder<MazzoDatabase>(file.path).open(StandardTestDispatcher(testScheduler))

        assertEquals(false, database.sync().readAccount()?.expectsNotifications)
        database.close()
    }

    @Test
    fun theDecksOfAPhoneWith110OpenIntactAndGoByNameAfterTheNewOnes() = runTest {
        val file = phone(
            version = 26,
            "INSERT INTO decks VALUES ('2', 'Zoro', 'Extra')",
            "INSERT INTO decks VALUES ('1', 'Nami', 'Standard')",
            "INSERT INTO deck_cards VALUES ('2', 'Main', 'OP01-016', 4)",
        )
        val database = Room.databaseBuilder<MazzoDatabase>(file.path).open(StandardTestDispatcher(testScheduler))
        val mazzo = mazzo(database)

        assertEquals(
            listOf("Nami Standard []", "Zoro Extra [OP01-016 x4]"),
            decks(mazzo).map { deck -> "${deck.name} ${deck.format} ${deck.main.map { "${it.card.number} x${it.quantity}" }}" },
        )
        create(mazzo, "Robin")
        mazzo.orderDecks(DeckOrder.Newest)
        backgroundScope.launch { mazzo.deckList.collect {} }
        runCurrent()
        assertEquals(listOf("Robin", "Nami", "Zoro"), mazzo.deckList.value!!.decks.map { it.name })
        database.close()
    }

    @Test
    fun aPhoneWithoutAnAccountKeepsItsCollection() = updateTest { server, _ ->
        val file = releasedPhone(owned("OP01-016", 2), friends = false)

        opened(file, server) { ana ->
            ana.sync()
            assertEquals(listOf("OP01-016 x2"), collection(ana))
            assertNull(ana.syncState.value)
            assertEquals(emptyList(), history(ana))
        }
    }

    @Test
    fun anAccountFromBeforeTheNotificationsGetsItsOwnValueForThem() = updateTest { server, _ ->
        val values = mutableSetOf<String>()
        repeat(2) {
            opened(releasedPhone(account(version = 1)), server) { ana ->
                ana.registerPhone("phone")
                values += server.phones.getValue("phone").second
            }
        }
        assertEquals(2, (values - "").size)
    }

    @Test
    fun anUpdateThatStopsHalfwayStartsAgain() = updateTest { server, _ ->
        val file = releasedPhone(*severalOfOnePrinting)
        var stops = 0
        while (true) {
            // Dies before one more statement each time, so not even a rollback runs.
            val driver = StoppingDriver(statements = stops)
            val database = Room.databaseBuilder<MazzoDatabase>(file.path).setDriver(driver)
                .setQueryCoroutineContext(StandardTestDispatcher(testScheduler)).build()
            val isUpdated = runCatching { database.copies().readOwned() }.isSuccess
            database.close()
            driver.opened.forEach { it.close() }
            if (isUpdated) break
            stops++
        }

        assertTrue(stops > 20)
        opened(file, server) { ana ->
            assertEquals(listOf("OP01-016 x1"), collection(ana))
            assertEquals(
                listOf(
                    "last by me, not sent: gave OP01-016 x1, got ",
                    "mine by me, not sent: gave OP01-016 x3, got OP01-016 x1",
                    "sent by me, Accepted: gave OP01-016 x2, got OP01-016 x1",
                ),
                history(ana),
            )
        }
    }

    @Test
    fun aPhoneThatSkipsVersionsIsReversedToo() = updateTest { server, _ ->
        // Since the first one with Trades.
        for (version in 8..11) {
            val file = phone(
                version, account(version = 1), owned("OP01-016", 1),
                trade("mine$version", isSent = false), copies("mine$version", isGiven = true, "OP01-016", 2, removed = 2),
                change("OP01-016", -2, trade = "mine$version"),
            )
            opened(file, server) { ana ->
                assertEquals(listOf("OP01-016 x3"), collection(ana))
                ana.sync()
                assertEquals(listOf("OP01-016 x3"), server.collection("ana"))
                assertTrue("mine$version by me, Pending: gave OP01-016 x2, got " in history(ana))
            }
        }
    }

    @Test
    fun aPhoneWith1013UpdatesWithoutLosingOrCountingAnythingTwice() = updateTest { server, luis ->
        fun gives(printing: String) = NewTradeCopies(isGiven = true, "en", printing, 1)
        server.record("undone", by = "ana", with = "luis", gives("OP01-016"))
        server.accept("undone", "luis")
        server.undo("undone", asking = "luis", answering = "ana")
        server.record("asked", by = "ana", with = "luis", gives("OP01-016"))
        server.accept("asked", "luis")
        assertTrue(server.device().also { it.resume("luis") }.requestUndo("luis", "asked"))
        server.record("theirs", by = "luis", with = "ana", gives("OP01-025"))
        server.record("mine", by = "ana", with = "luis", gives("OP01-016"))
        // The old function hid the Trades that waited, though the phone has the last version. It also lacks a Copy of Luis.
        val file = phone(
            version = 15,
            "INSERT INTO account VALUES ('ana', 'Google ana', 'Ana', 1000, 'Joined', 0, 'her phone')",
            "INSERT INTO friends VALUES ('luis', 'Luis', 1000, 0)", "INSERT INTO friend_owned VALUES ('luis', 'en', 'OP01-025', 1)",
            owned("OP01-016", 3), "INSERT INTO pending (id, language, printing, change) VALUES ('added', 'en', 'OP01-016', 1)",
            "INSERT INTO trades (id, friend, friendName, isMine, date, isSent, state, undone) " +
                "VALUES ('undone', 'luis', 'Luis', 1, 0, 1, 'Accepted', 'ByFriend'), ('asked', 'luis', 'Luis', 1, 0, 1, 'Accepted', NULL), " +
                "('unsent', 'luis', 'Luis', 1, 0, 0, 'Pending', NULL), ('theirs', 'luis', 'Luis', 0, 0, 1, 'Pending', NULL)",
            "INSERT INTO trade_copies VALUES ('undone', 1, 'en', 'OP01-016', 1, 1), ('asked', 1, 'en', 'OP01-016', 1, 1), " +
                "('unsent', 1, 'en', 'OP01-016', 1, NULL), ('theirs', 0, 'en', 'OP01-025', 1, NULL)",
        )

        // The first answer gets lost, and the app closes.
        server.losesAnswers = true
        opened(file, server) { ana ->
            assertEquals(listOf("OP01-016 x3"), collection(ana))
            // Those that waited go on waiting for who had to answer, as recorded.
            assertEquals(listOf("theirs"), ana.trades.value!!.filter { it.waitsForPlayer }.map { it.id })
            assertTrue(ana.trades.value!!.none { it.isProposed })
            ana.sync()
            assertEquals(SyncState.Unreachable, ana.syncState.value)
            assertTrue("unsent by me, not sent: gave OP01-016 x1, got " in history(ana))
            // The sync that waits for more changes, or it would start with the app closed.
            advanceTimeBy(2.seconds)
        }
        server.losesAnswers = false
        opened(file, server) { ana ->
            repeat(2) {
                ana.sync()
                assertEquals(listOf("OP01-016 x3"), collection(ana))
                assertEquals(
                    listOf(
                        "asked by me, Accepted, AskedByFriend: gave OP01-016 x1, got ",
                        "mine by me, Pending: gave OP01-016 x1, got ",
                        "theirs by them, Pending: gave , got OP01-025 x1",
                        "undone by me, Accepted, ByFriend: gave OP01-016 x1, got ",
                        "unsent by me, Pending: gave OP01-016 x1, got ",
                    ),
                    history(ana),
                )
                // Only the two that wait for her answer.
                assertEquals(FriendNews(trades = 2), ana.friendNews.value)
            }
            assertEquals(listOf("OP01-016 x3"), server.collection("ana"))
            // The Collection of a Friend comes whole again, although the phone had its last version.
            val friend = ana.friendCollection("luis").first()
            assertEquals(
                listOf("OP01-016 x1", "OP01-025 x2"),
                friend.flatMap { it.copiesByPrinting }.map { "${it.printing.id} x${it.quantity}" }.sorted(),
            )

            luis.sync()
            assertEquals(2, luis.trades.value!!.count { it.waitsForPlayer })
            assertEquals(AnswerResult.Done, luis.acceptTrade(luis.trades.value!!.single { it.id == "unsent" }))
            ana.sync()
            assertEquals(listOf("OP01-016 x2"), collection(ana))
        }
    }

    /** Luis has the Collection of a phone already updated, and Ana's phone is for the test. She has 3 OP01-016 and he 2 OP01-025. */
    private fun updateTest(test: suspend TestScope.(SimulatedServer, Mazzo) -> Unit) = runTest {
        val server = SimulatedServer()
        val databases = List(2) { testDatabase() }
        val (ana, luis) = databases.zip(listOf("Ana", "Luis")) { database, name -> signedIn(database, name, server.device()) }
        own(ana, "OP01-016" to 3)
        own(luis, "OP01-025" to 2)
        luis.requestFriend(ana.friends.value!!.code)
        ana.requestFriend(luis.friends.value!!.code)
        repeat(2) { listOf(ana, luis).forEach { it.sync() } }
        databases[0].close()
        test(server, luis)
        databases[1].close()
    }

    /** Opens the app over [file], as the phone of Ana, and closes it. */
    private suspend fun TestScope.opened(file: File, server: SimulatedServer, test: suspend (Mazzo) -> Unit) =
        opened(file, server.device().also { it.resume("ana") }, test)

    private suspend fun TestScope.opened(file: File, device: Server, test: suspend (Mazzo) -> Unit) {
        val database = Room.databaseBuilder<MazzoDatabase>(file.path).open(StandardTestDispatcher(testScheduler))
        test(mazzo(database, server = device))
        runCurrent()
        database.close()
    }

    private fun TestScope.collection(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.collection.value!!.flatMap { it.copiesByPrinting }.map { "${it.printing.id} x${it.quantity}" }
    }

    private fun TestScope.history(mazzo: Mazzo): List<String> {
        runCurrent()
        fun text(copies: List<TradedCopies>) = copies.joinToString { "${it.printing.id} x${it.quantity}" }
        return mazzo.trades.value!!.map {
            val state = (if (it.isSent) "${it.state}" else "not sent") + it.undo?.let { undo -> ", $undo" }.orEmpty()
            "${it.id} by ${if (it.isMine) "me" else "them"}, $state: gave ${text(it.given)}, got ${text(it.received)}"
        }.sorted()
    }

    @Test
    fun comingFromAVersionThatNotedNothingShowsWhatIsNewOnce() = runTest {
        val file = phone(version = 15)
        for (expected in listOf(listOf("1.1.0"), emptyList())) {
            val database = Room.databaseBuilder<MazzoDatabase>(file.path).open(StandardTestDispatcher(testScheduler))
            val updated = mazzo(database)
            runCurrent()
            assertEquals(expected, updated.whatsNew.value.map { it.version })
            updated.closeWhatsNew()
            runCurrent()
            database.close()
        }
    }

    @Test
    fun aPhoneWith1013GetsWhatIsNewOfAnotherPhoneAndOfAFriendWhoDidNotChange() = updateTest { server, luis ->
        val other = testDatabase()
        val another = signedIn(other, "Ana", server.device())
        another.keep(setOf(PrintingId("en", "OP01-016")), isKept = true)
        luis.keep(setOf(PrintingId("en", "OP01-025")), isKept = true)
        own(luis, "OP01-040" to 1)
        put(luis, create(luis, "Kin'emon"), "OP01-040" to 1)
        runCurrent()
        listOf(another, luis).forEach { it.sync() }
        val file = phone(
            version = 15,
            "INSERT INTO account VALUES ('ana', 'Google ana', 'Ana', 1000, 'Joined', 0, 'her phone')",
            "INSERT INTO friends VALUES ('luis', 'Luis', 1000, 0)", "INSERT INTO friend_owned VALUES ('luis', 'en', 'OP01-025', 2)",
            owned("OP01-016", 3),
        )

        opened(file, server) { ana ->
            ana.sync()
            runCurrent()
            for (collection in listOf(ana.collection.value!!, ana.friendCollection("luis").first())) {
                assertTrue(collection.first().copiesByPrinting.single().isKept)
            }
            ana.startTrade(ana.friendList.value.single(), ana.search("OP01-040").single().printing, isProposed = true)
            runCurrent()
            assertTrue(with(ana.tradeDraft.value!!) { leavesDeckShort(received.single()) })
        }
        other.close()
    }

    private val gave2AndGot1 =
        arrayOf(NewTradeCopies(isGiven = true, "en", "OP01-016", 2), NewTradeCopies(isGiven = false, "en", "OP01-025", 1))

    /**
     * Ana had 3 and gave 2 for 1 of the same Printing. Offline, she then gave 3 for 1, undid the first Trade, removed one and
     * gave the last one.
     */
    private val severalOfOnePrinting = arrayOf(
        account(version = 2),
        trade("sent", isSent = true, undone = "NotSent"),
        copies("sent", isGiven = true, "OP01-016", 2, removed = 2), copies("sent", isGiven = false, "OP01-016", 1, removed = 1),
        trade("mine", isSent = false),
        copies("mine", isGiven = true, "OP01-016", 3, removed = 2), copies("mine", isGiven = false, "OP01-016", 1, removed = 1),
        trade("last", isSent = false), copies("last", isGiven = true, "OP01-016", 1, removed = 1),
        change("OP01-016", -3, trade = "mine"), change("OP01-016", 1, trade = "mine"), change("OP01-016", 1, trade = "sent", isUndo = true),
        change("OP01-016", -1), change("OP01-016", -1, trade = "last"),
    )

    private suspend fun SimulatedServer.recordForSeveral() {
        record(
            "sent", by = "ana", with = "luis",
            NewTradeCopies(isGiven = true, "en", "OP01-016", 2), NewTradeCopies(isGiven = false, "en", "OP01-016", 1),
        )
        accept("sent", "luis")
    }

    private suspend fun SimulatedServer.record(id: String, by: String, with: String, vararg copies: NewTradeCopies) {
        val trade = NewTrade(id, with, date = 0, copies.toList())
        device().also { it.resume(by) }.sync(by, emptyList(), emptyList(), emptyList(), listOf(trade), since = 0, isJoining = false)
    }

    private suspend fun SimulatedServer.accept(id: String, by: String) =
        assertTrue(device().also { it.resume(by) }.answerTrade(by, id, version = 1, isAccepting = true))

    private suspend fun SimulatedServer.undo(id: String, asking: String, answering: String) {
        assertTrue(device().also { it.resume(asking) }.requestUndo(asking, id))
        assertTrue(device().also { it.resume(answering) }.answerUndo(answering, id, isAccepting = true))
    }

    /** The session outlives the app. */
    private suspend fun SimulatedServer.Device.resume(player: String) {
        signIn(GoogleToken(player, ""))
    }

    // The rows as version 1.0.4 writes them, taken from what it left in each of these cases.

    private suspend fun releasedPhone(vararg rows: String, friends: Boolean = true) =
        phone(version = 12, *rows, *if (friends) arrayOf("INSERT INTO friends VALUES ('luis', 'Luis', 1, 0)") else emptyArray())

    private suspend fun phone(version: Int, vararg rows: String): File {
        val file = File.createTempFile("mazzo", ".db").also { it.deleteOnExit() }
        createDatabase(file, version)
        val connection = BundledSQLiteDriver().open(file.path)
        rows.forEach { connection.execSQL(it) }
        connection.close()
        return file
    }

    private fun account(version: Int) = "INSERT INTO account VALUES ('ana', 'Google ana', 'Ana', $version, 'Joined', 0)"

    private fun owned(printing: String, quantity: Int) = "INSERT INTO owned (language, printing, quantity) VALUES ('en', '$printing', $quantity)"

    /** Only with the columns that it needs, because the first versions lack the others. */
    private fun trade(
        id: String, isSent: Boolean, isMine: Boolean = true, undone: String? = null, isRejected: Boolean = false,
        heldBy: String? = null, isUnseen: Boolean = false,
    ): String {
        val others = listOfNotNull(
            undone?.let { "undone" to "'$it'" }, ("isRejected" to "1").takeIf { isRejected },
            heldBy?.let { "heldBy" to "'$it'" }, ("isUnseen" to "1").takeIf { isUnseen },
        )
        return "INSERT INTO trades (id, friend, friendName, isMine, date, isSent${others.joinToString("") { ", ${it.first}" }}) " +
            "VALUES ('$id', 'luis', 'Luis', $isMine, 0, $isSent${others.joinToString("") { ", ${it.second}" }})"
    }

    private fun copies(trade: String, isGiven: Boolean, printing: String, quantity: Int, removed: Int) =
        "INSERT INTO trade_copies VALUES ('$trade', $isGiven, 'en', '$printing', $quantity, $removed)"

    private fun change(printing: String, change: Int, trade: String? = null, isUndo: Boolean = false) =
        "INSERT INTO pending (id, language, printing, change, trade${if (isUndo) ", isUndo" else ""}) " +
            "VALUES (lower(hex(randomblob(16))), 'en', '$printing', $change, ${trade?.let { "'$it'" } ?: "NULL"}${if (isUndo) ", 1" else ""})"

    /** Fails from the statement after so many [statements], as if the app had closed. */
    private class StoppingDriver(private var statements: Int) : SQLiteDriver {
        val opened = mutableListOf<SQLiteConnection>()

        override fun open(fileName: String): SQLiteConnection {
            val connection = BundledSQLiteDriver().open(fileName).also { opened += it }
            return object : SQLiteConnection by connection {
                override fun prepare(sql: String): SQLiteStatement {
                    check(statements-- > 0) { "The app closed" }
                    return connection.prepare(sql)
                }
            }
        }
    }

    private suspend fun createDatabase(file: File, version: Int) {
        val schema = Json.parseToJsonElement(File("schemas/dev.vukio.mazzo.MazzoDatabase/$version.json").readText())
            .jsonObject.getValue("database").jsonObject
        val connection = BundledSQLiteDriver().open(file.path)
        for (table in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
            val sql = table.getValue("createSql").jsonPrimitive.content
            connection.execSQL(sql.replace("\${TABLE_NAME}", table.getValue("tableName").jsonPrimitive.content))
        }
        schema.getValue("setupQueries").jsonArray.forEach { connection.execSQL(it.jsonPrimitive.content) }
        connection.execSQL("PRAGMA user_version = $version")
        connection.close()
    }
}
