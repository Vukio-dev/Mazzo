package com.vukio.mazzo

import androidx.room3.AutoMigration
import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Transaction
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.Flow

/** How many Copies of a Printing the player owns. */
@Entity(tableName = "owned", primaryKeys = ["language", "printing"])
data class OwnedPrinting(val language: String, val printing: String, val quantity: Int)

/** Copies in the tray. [printing] and its [language] are empty until the player chooses a Printing of the [card]. */
@Entity(tableName = "tray", primaryKeys = ["card", "language", "printing"])
data class WaitingCopies(val card: String, val language: String, val printing: String, val quantity: Int)

/** The Copies the player owns and the ones waiting in the tray. */
@Dao
interface CopiesDao {
    @Query("SELECT * FROM owned")
    fun owned(): Flow<List<OwnedPrinting>>

    /** Adds [change] Copies, or takes them away if negative. A row without Copies goes. */
    @Transaction
    suspend fun changeOwned(language: String, printing: String, change: Int) {
        addToOwned(language, printing, change)
        deleteEmptyOwnedRows()
    }

    /** Leaves one Copy of a Printing that has none, so that a second tap adds nothing. */
    @Query("INSERT OR IGNORE INTO owned (language, printing, quantity) VALUES (:language, :printing, 1)")
    suspend fun returnLastCopy(language: String, printing: String)

    /** By card number, so that a row stays in its place when its Printing changes. */
    @Query("SELECT * FROM tray ORDER BY card, printing")
    fun tray(): Flow<List<WaitingCopies>>

    /** Adds [change] Copies, or takes them away if negative. A row without Copies goes. */
    @Transaction
    suspend fun changeTray(card: String, language: String, printing: String, change: Int) {
        addToTray(card, language, printing, change)
        deleteEmptyTrayRows()
    }

    /** Adds to [row] what its Card needs to have [cardCopies] in the whole tray, so that a second tap adds nothing. */
    @Transaction
    suspend fun fillTray(row: WaitingCopies, cardCopies: Int) {
        val missing = cardCopies - readTray().filter { it.card == row.card }.sumOf { it.quantity }
        if (missing > 0) addToTray(row.card, row.language, row.printing, missing)
    }

    /** Makes as many as [copies] of the Copies in [row] be of another Printing, of the same [card] or of another. */
    @Transaction
    suspend fun moveInTray(row: WaitingCopies, card: String, language: String, printing: String, copies: Int) {
        val moved = minOf(copies, quantityInTray(row.card, row.language, row.printing) ?: 0)
        addToTray(card, language, printing, moved)
        addToTray(row.card, row.language, row.printing, -moved)
        deleteEmptyTrayRows()
    }

    /** Moves the whole tray to the owned Copies and returns it. While a row lacks its Printing, it does nothing. */
    @Transaction
    suspend fun addTrayToOwned(): List<WaitingCopies> {
        val waiting = readTray()
        if (waiting.any { it.printing.isEmpty() }) return emptyList()
        waiting.forEach { addToOwned(it.language, it.printing, it.quantity) }
        clearTray()
        return waiting
    }

    /** Moves [added] from the owned Copies back to the tray. */
    @Transaction
    suspend fun returnToTray(added: List<WaitingCopies>) {
        added.forEach {
            addToOwned(it.language, it.printing, -it.quantity)
            addToTray(it.card, it.language, it.printing, it.quantity)
        }
        deleteEmptyOwnedRows()
    }

    @Query("DELETE FROM tray")
    suspend fun clearTray()

    @Query("SELECT * FROM tray")
    suspend fun readTray(): List<WaitingCopies>

    @Query("SELECT quantity FROM tray WHERE card = :card AND language = :language AND printing = :printing")
    suspend fun quantityInTray(card: String, language: String, printing: String): Int?

    @Query(
        """
        INSERT INTO tray (card, language, printing, quantity) VALUES (:card, :language, :printing, :quantity)
        ON CONFLICT (card, language, printing) DO UPDATE SET quantity = quantity + excluded.quantity
        """
    )
    suspend fun addToTray(card: String, language: String, printing: String, quantity: Int)

    @Query(
        """
        INSERT INTO owned (language, printing, quantity) VALUES (:language, :printing, :quantity)
        ON CONFLICT (language, printing) DO UPDATE SET quantity = quantity + excluded.quantity
        """
    )
    suspend fun addToOwned(language: String, printing: String, quantity: Int)

    @Query("DELETE FROM tray WHERE quantity <= 0")
    suspend fun deleteEmptyTrayRows()

    @Query("DELETE FROM owned WHERE quantity <= 0")
    suspend fun deleteEmptyOwnedRows()
}

@Database(
    entities = [OwnedPrinting::class, WaitingCopies::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@ConstructedBy(MazzoDatabaseConstructor::class)
abstract class MazzoDatabase : RoomDatabase() {
    abstract fun copies(): CopiesDao
}

@Suppress("KotlinNoActualForExpect") // Room generates them.
expect object MazzoDatabaseConstructor : RoomDatabaseConstructor<MazzoDatabase> {
    override fun initialize(): MazzoDatabase
}

fun RoomDatabase.Builder<MazzoDatabase>.open(queryContext: CoroutineContext): MazzoDatabase =
    setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(queryContext).build()
