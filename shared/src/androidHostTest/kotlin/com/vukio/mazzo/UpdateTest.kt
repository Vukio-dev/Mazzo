package com.vukio.mazzo

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
    fun theTradesFromBeforeTheyHadToBeAcceptedStayAcceptedOrUndone() = runTest {
        val file = File.createTempFile("mazzo", ".db")
        createDatabase(file, version = 12)
        val connection = BundledSQLiteDriver().open(file.path)
        connection.execSQL("INSERT INTO account (player, version, stage, `row`) VALUES ('ana', 7, 'Joined', 0)")
        connection.execSQL("INSERT INTO owned (language, printing, quantity) VALUES ('en', 'OP01-016', 2)")
        for ((id, isSent, undone) in listOf(Triple(3, 1, "NULL"), Triple(2, 1, "'ByFriend'"), Triple(1, 0, "NULL"))) {
            connection.execSQL(
                "INSERT INTO trades (id, friend, friendName, isMine, date, isSent, undone, heldBy) VALUES ('$id', 'luis', 'Luis', 1, $id, $isSent, $undone, NULL)"
            )
            connection.execSQL("INSERT INTO trade_copies (trade, isGiven, language, printing, quantity, removed) VALUES ('$id', 1, 'en', 'OP01-016', 2, 1)")
        }
        connection.close()

        val database = Room.databaseBuilder<MazzoDatabase>(file.path).open(StandardTestDispatcher(testScheduler))
        val updated = mazzo(database)
        runCurrent()

        val trades = updated.trades.value!!
        assertEquals(listOf(TradeState.Accepted, TradeState.Accepted, TradeState.Pending), trades.map { it.state })
        assertEquals(listOf(null, Undone.ByFriend, null), trades.map { it.undone })
        assertEquals(listOf(1, 1, 1), trades.map { it.given.single().inCollection })
        assertEquals(FriendNews(), updated.friendNews.value)
        assertEquals(2, updated.collection.value!!.single().copiesByPrinting.single().quantity)
        database.close()
        file.delete()
    }

    private suspend fun createDatabase(file: File, version: Int) {
        val schema = Json.parseToJsonElement(File("schemas/com.vukio.mazzo.MazzoDatabase/$version.json").readText())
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
