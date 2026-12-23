package com.vukio.mazzo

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

@Dao
interface OwnedDao {
    @Query("SELECT * FROM owned")
    fun all(): Flow<List<OwnedPrinting>>

    /** Adds to what the player already owns: all of [copies] or, if something fails, none. */
    @Transaction
    suspend fun add(copies: List<OwnedPrinting>) =
        copies.forEach { add(it.language, it.printing, it.quantity) }

    @Query(
        """
        INSERT INTO owned (language, printing, quantity) VALUES (:language, :printing, :quantity)
        ON CONFLICT (language, printing) DO UPDATE SET quantity = quantity + excluded.quantity
        """
    )
    suspend fun add(language: String, printing: String, quantity: Int)
}

@Database(entities = [OwnedPrinting::class], version = 1)
@ConstructedBy(MazzoDatabaseConstructor::class)
abstract class MazzoDatabase : RoomDatabase() {
    abstract fun owned(): OwnedDao
}

@Suppress("KotlinNoActualForExpect") // Room generates them.
expect object MazzoDatabaseConstructor : RoomDatabaseConstructor<MazzoDatabase> {
    override fun initialize(): MazzoDatabase
}

fun RoomDatabase.Builder<MazzoDatabase>.open(queryContext: CoroutineContext): MazzoDatabase =
    setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(queryContext).build()
