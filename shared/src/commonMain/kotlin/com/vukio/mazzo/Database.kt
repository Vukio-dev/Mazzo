package com.vukio.mazzo

import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Delete
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Relation
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Transaction
import androidx.room3.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** How many Copies of a Printing the player owns. */
@Serializable
@Entity(tableName = "owned", primaryKeys = ["language", "printing"])
data class OwnedPrinting(val language: String, val printing: String, val quantity: Int) {
    val identity get() = PrintingId(language, printing)
}

/** Copies in the tray. [printing] and its [language] are empty until the player chooses a Printing of the [card]. */
@Entity(tableName = "tray", primaryKeys = ["card", "language", "printing"])
data class WaitingCopies(val card: String, val language: String, val printing: String, val quantity: Int) {
    /** Null until the player chooses the Printing. */
    val identity get() = if (printing.isEmpty()) null else PrintingId(language, printing)
}

/** The last Catalogue downloaded, if any was newer, and the day of the last check, counted from 1970. A single row. */
@Entity(tableName = "downloaded")
data class DownloadedCatalogue(@PrimaryKey val id: Int, val checkedOn: Long, val file: String?)

/** The account that this phone signed in to, which stays when the session expires. A single row. */
@Entity(tableName = "account")
data class Account(
    /** Mazzo's own id. */
    val player: String,
    /** To suggest a display name. */
    val googleName: String?,
    /** What other players see, or null until the player chooses it. */
    val name: String? = null,
    /** The last version of the account's Collection, Decks and Trades that this phone has. Negative until the first download. */
    val version: Long = -1,
    val stage: Stage = Stage.Apart,
    @PrimaryKey val row: Int = 0,
)

/** Whether the Copies and Decks on the phone are part of the account. When [Joining], the server has not answered yet. */
enum class Stage { Apart, Joining, Joined }

/** A change to an owned quantity that the server may not have counted yet. Its [id] lets it count only once. */
@Serializable
@Entity(tableName = "pending")
data class PendingChange(
    val id: String,
    val language: String,
    val printing: String,
    val change: Int,
    @Transient @PrimaryKey(autoGenerate = true) val position: Long = 0,
    /** The Trade that it is part of, if any. */
    val trade: String? = null,
    /** Whether it undoes the [trade]. The server knows how many Copies that moves, so [change] is only what it did here. */
    @ColumnInfo(defaultValue = "0") val isUndo: Boolean = false,
) {
    val identity get() = PrintingId(language, printing)
}

/** A change to a [deck], or its deletion, that the server may not have counted yet. Its [id] lets it count only once. */
@Entity(tableName = "pending_decks")
data class PendingDeck(@PrimaryKey val id: String, val deck: String)

/** A Deck as stored. Its [id] is the same on every phone. */
@Entity(tableName = "decks")
data class SavedDeck(@PrimaryKey val id: String, val name: String, val format: Format = Format.Standard)

/** How many Copies of a [card], by its number, a [deck] has in a [section]. */
@Entity(tableName = "deck_cards", primaryKeys = ["deck", "section", "card"])
data class SavedDeckCard(val deck: String, val section: Section, val card: String, val quantity: Int)

/** What the player says about asking a [friend] for a [card] of a [deck]. It stays when the friendship ends, in case it returns. */
@Entity(tableName = "deck_choices", primaryKeys = ["deck", "card", "friend"])
data class SavedDeckChoice(
    val deck: String,
    val card: String,
    val friend: String,
    /** The first one is asked first, and all of them before anyone else. Null if the player has not chosen this one. */
    val place: Int?,
    /** Whether the player prefers to buy what this Friend would cover. */
    val isRefused: Boolean,
)

data class SavedDeckWithCards(
    @Embedded val deck: SavedDeck,
    @Relation(parentColumns = ["id"], entityColumns = ["deck"]) val cards: List<SavedDeckCard>,
    @Relation(parentColumns = ["id"], entityColumns = ["deck"]) val choices: List<SavedDeckChoice>,
)

/** A whole Deck as it travels to the server and back. */
@Serializable
data class DeckContent(
    val name: String,
    val format: Format,
    val cards: List<DeckContentCard>,
    /** Not in the Decks saved before there were any. */
    val choices: List<DeckContentChoice> = emptyList(),
)

@Serializable
data class DeckContentCard(val section: Section, val card: String, val quantity: Int)

@Serializable
data class DeckContentChoice(val card: String, val friend: String, val place: Int?, val isRefused: Boolean)

/** What a [deck] is after a change, or null if it was deleted. The [id] of the change lets it count only once. */
@Serializable
data class DeckVersion(val id: String, val deck: String, val content: DeckContent?)

/** A Friend as last downloaded. The [player] is Mazzo's own id. */
@Entity(tableName = "friends")
data class Friend(
    @PrimaryKey val player: String,
    val name: String,
    /** The last version of their Collection that this phone has. */
    val version: Long,
    /** When it was downloaded, in milliseconds since 1970. */
    val updated: Long,
)

/** How many Copies of a Printing a [friend] owns. */
@Entity(tableName = "friend_owned", primaryKeys = ["friend", "language", "printing"])
data class FriendCopies(val friend: String, val language: String, val printing: String, val quantity: Int)

data class FriendWithCopies(
    @Embedded val friend: Friend,
    @Relation(parentColumns = ["player"], entityColumns = ["friend"]) val copies: List<FriendCopies>,
)

/** A request between the player and another [player], as the server last said. */
@Entity(tableName = "requests")
data class SavedRequest(
    @PrimaryKey val player: String,
    val state: RequestState,
    /** Whether it is new to the player. Never for a [RequestState.Sent] one. */
    val isUnseen: Boolean,
)

/** An [Accepted] one was [Sent] before. Those that the player accepts are not kept. */
enum class RequestState { Received, Sent, Accepted }

/** A Trade as stored, seen by the player. */
@Entity(tableName = "trades")
data class SavedTrade(
    @PrimaryKey val id: String,
    val friend: String,
    /** As it was then, because the history outlives the friendship. */
    val friendName: String,
    val isMine: Boolean,
    /** In milliseconds since 1970. */
    val date: Long,
    val isSent: Boolean,
    val undone: Undone? = null,
    /** Whether the player has yet to see that the server rejected it or, if it was sent, its undo. */
    @ColumnInfo(defaultValue = "0") val isRejected: Boolean = false,
    /** The Trade of the Friend that it may be the same as, until the player says. The server has not applied it. */
    val heldBy: String? = null,
    /** The ids, with a space after each, of the Trades of the Friend that the player said are not this one. */
    @ColumnInfo(defaultValue = "") val toldApart: String = "",
    /** Whether the Friend recorded it or undid it and the player has not opened the history since. */
    @ColumnInfo(defaultValue = "0") val isUnseen: Boolean = false,
)

/** Copies that move in a [trade], of which the giver only had as many as [removed]. */
@Entity(tableName = "trade_copies", primaryKeys = ["trade", "isGiven", "language", "printing"])
data class SavedTradeCopies(
    val trade: String, val isGiven: Boolean, val language: String, val printing: String, val quantity: Int, val removed: Int,
) {
    val identity get() = PrintingId(language, printing)
}

data class SavedTradeWithCopies(
    @Embedded val trade: SavedTrade,
    @Relation(parentColumns = ["id"], entityColumns = ["trade"]) val copies: List<SavedTradeCopies>,
)

/** What a sync sends. */
data class Outgoing(
    val account: Account, val changes: List<PendingChange>, val decks: List<DeckVersion>, val trades: List<NewTrade>,
)

@Dao
interface CatalogueDao {
    @Query("SELECT file FROM downloaded")
    suspend fun file(): String?

    @Query("SELECT checkedOn FROM downloaded")
    suspend fun checkedOn(): Long?

    /** Without a [file], the one from before stays. */
    @Query(
        """
        INSERT INTO downloaded (id, checkedOn, file) VALUES (0, :checkedOn, :file)
        ON CONFLICT (id) DO UPDATE SET checkedOn = excluded.checkedOn, file = COALESCE(excluded.file, file)
        """
    )
    suspend fun save(checkedOn: Long, file: String?)
}

/** The Copies the player owns and the ones waiting in the tray. */
@Dao
interface CopiesDao {
    @Query("SELECT * FROM owned")
    fun owned(): Flow<List<OwnedPrinting>>

    /**
     * Adds [change] Copies, or takes away as many as there are if negative. Every change by the player goes through here,
     * so that it reaches their account.
     */
    @Transaction
    suspend fun changeOwned(language: String, printing: String, change: Int) {
        val before = quantityOwned(language, printing) ?: 0
        val after = maxOf(0, before + change)
        if (after == before) return
        setOwned(OwnedPrinting(language, printing, after))
        // Apart from an account, joining it sends every Copy.
        if ((readAccount()?.stage ?: Stage.Apart) != Stage.Apart) addPending(pending(language, printing, after - before))
    }

    /** Leaves one Copy of a Printing that has none, so that a second tap adds nothing. */
    @Transaction
    suspend fun returnLastCopy(language: String, printing: String) {
        if (quantityOwned(language, printing) == null) changeOwned(language, printing, 1)
    }

    @Query("SELECT * FROM account")
    fun account(): Flow<Account?>

    /** Grows with each change by the player. Null when none is pending. */
    @Query("SELECT MAX(position) FROM pending")
    fun lastPending(): Flow<Long?>

    /** Keeps [account] unless there was one, and returns the player whose account it is. */
    @Transaction
    suspend fun signIn(account: Account): String {
        val before = readAccount()
        if (before == null) saveAccount(account)
        return before?.player ?: account.player
    }

    @Query("UPDATE account SET name = :name")
    suspend fun saveName(name: String)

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
        waiting.forEach { changeOwned(it.language, it.printing, it.quantity) }
        clearTray()
        return waiting
    }

    /** Moves [added] from the owned Copies back to the tray. */
    @Transaction
    suspend fun returnToTray(added: List<WaitingCopies>) {
        added.forEach {
            changeOwned(it.language, it.printing, -it.quantity)
            addToTray(it.card, it.language, it.printing, it.quantity)
        }
    }

    /** Empties the tray and returns what it had. */
    @Transaction
    suspend fun discardTray(): List<WaitingCopies> = readTray().also { clearTray() }

    @Transaction
    suspend fun putBackInTray(discarded: List<WaitingCopies>) =
        discarded.forEach { addToTray(it.card, it.language, it.printing, it.quantity) }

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

    @Query("DELETE FROM tray WHERE quantity <= 0")
    suspend fun deleteEmptyTrayRows()

    /** A row without Copies goes. */
    @Transaction
    suspend fun setOwned(row: OwnedPrinting) = if (row.quantity > 0) saveOwned(row) else deleteOwned(row)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveOwned(row: OwnedPrinting)

    @Delete
    suspend fun deleteOwned(row: OwnedPrinting)

    @Query("SELECT * FROM owned")
    suspend fun readOwned(): List<OwnedPrinting>

    @Query("SELECT quantity FROM owned WHERE language = :language AND printing = :printing")
    suspend fun quantityOwned(language: String, printing: String): Int?

    @Query("DELETE FROM owned")
    suspend fun clearOwned()

    @Query("DELETE FROM account")
    suspend fun deleteAccount()

    @Query("SELECT * FROM account")
    suspend fun readAccount(): Account?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAccount(account: Account)

    @Query("SELECT * FROM pending ORDER BY position")
    suspend fun readPending(): List<PendingChange>

    @Insert
    suspend fun addPending(change: PendingChange)

    /** All those up to the [last] one, except what the Trades in [held] move and the later edits of it, as the server does. */
    @Query(
        """
        DELETE FROM pending WHERE position <= :last AND (trade IS NULL OR trade NOT IN (:held)) AND NOT (
            trade IS NULL AND EXISTS (
                SELECT 1 FROM pending AS moved WHERE moved.trade IN (:held) AND moved.position < pending.position
                    AND moved.language = pending.language AND moved.printing = pending.printing
            )
        )
        """
    )
    suspend fun deletePending(last: Long, held: List<String>)
}

/** Every change by the player to a Deck ends in [markChanged], so that it reaches their account. */
@Dao
interface DecksDao {
    @Transaction
    @Query("SELECT * FROM decks ORDER BY name COLLATE NOCASE, id")
    fun decks(): Flow<List<SavedDeckWithCards>>

    @Transaction
    suspend fun create(deck: SavedDeck, cards: List<SavedDeckCard> = emptyList()) {
        saveDeck(deck)
        saveCards(cards)
        markChanged(deck.id)
    }

    @Transaction
    suspend fun rename(deck: String, name: String) {
        setName(deck, name)
        markChanged(deck)
    }

    @Transaction
    suspend fun changeFormat(deck: String, format: Format) {
        setFormat(deck, format)
        markChanged(deck)
    }

    @Transaction
    suspend fun delete(deck: String) {
        removeFromPhone(deck)
        markChanged(deck)
    }

    /** Adds [change] Copies, or takes them away if negative. A Card without Copies goes. */
    @Transaction
    suspend fun changeCard(deck: String, section: Section, card: String, change: Int) {
        addToCard(deck, section, card, change)
        deleteEmptyCards()
        markChanged(deck)
    }

    /** Puts one Copy of [card] in the place of all that [section] had. */
    @Transaction
    suspend fun replaceSection(deck: String, section: Section, card: String) {
        clear(deck, section)
        addToCard(deck, section, card, 1)
        markChanged(deck)
    }

    /** Asks these [friends], in order, for a [card] before any other. They take the place of those chosen before. */
    @Transaction
    suspend fun chooseFriends(deck: String, card: String, friends: List<String>) {
        clearPlaces(deck, card)
        saveChoices(friends.mapIndexed { place, friend -> SavedDeckChoice(deck, card, friend, place, isRefused = false) })
        markChanged(deck)
    }

    /** Stops counting on a [friend] for a [card], or counts on them again as before. */
    @Transaction
    suspend fun refuseFriend(deck: String, card: String, friend: String, isRefused: Boolean) {
        setRefused(deck, card, friend, isRefused)
        markChanged(deck)
    }

    /** Apart from an account it does nothing, because joining it sends every Deck. */
    @Transaction
    suspend fun markChanged(deck: String) {
        replacePending(deck)
        addPendingUnlessApart(deck, Uuid.random().toString())
    }

    /** A Deck travels whole, so its last change is enough. Except while joining: the server knows a retry by the first ones. */
    @Query("DELETE FROM pending_decks WHERE deck = :deck AND NOT EXISTS (SELECT 1 FROM account WHERE stage = 'Joining')")
    suspend fun replacePending(deck: String)

    @Query("INSERT INTO pending_decks (deck, id) SELECT :deck, :change FROM account WHERE stage != 'Apart'")
    suspend fun addPendingUnlessApart(deck: String, change: String)

    @Query("SELECT * FROM pending_decks")
    fun pendingDecks(): Flow<List<PendingDeck>>

    @Query("SELECT * FROM pending_decks")
    suspend fun readPendingDecks(): List<PendingDeck>

    @Insert
    suspend fun addPendingDeck(pending: PendingDeck)

    @Query("DELETE FROM pending_decks WHERE id = :change")
    suspend fun deletePendingDeck(change: String)

    @Query("DELETE FROM pending_decks")
    suspend fun clearPendingDecks()

    @Transaction
    @Query("SELECT * FROM decks")
    suspend fun readDecks(): List<SavedDeckWithCards>

    @Insert
    suspend fun saveDeck(deck: SavedDeck)

    @Insert
    suspend fun saveCards(cards: List<SavedDeckCard>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveChoices(choices: List<SavedDeckChoice>)

    @Query("UPDATE deck_choices SET place = NULL WHERE deck = :deck AND card = :card")
    suspend fun clearPlaces(deck: String, card: String)

    @Query(
        """
        INSERT INTO deck_choices (deck, card, friend, place, isRefused) VALUES (:deck, :card, :friend, NULL, :isRefused)
        ON CONFLICT (deck, card, friend) DO UPDATE SET isRefused = excluded.isRefused
        """
    )
    suspend fun setRefused(deck: String, card: String, friend: String, isRefused: Boolean)

    @Query("UPDATE decks SET name = :name WHERE id = :deck")
    suspend fun setName(deck: String, name: String)

    @Query("UPDATE decks SET format = :format WHERE id = :deck")
    suspend fun setFormat(deck: String, format: Format)

    /** Only from the phone. When the player deletes it, [delete] tells the account too. */
    @Transaction
    suspend fun removeFromPhone(deck: String) {
        Section.entries.forEach { clear(deck, it) }
        deleteChoices(deck)
        deleteDeck(deck)
    }

    @Query("DELETE FROM decks")
    suspend fun clearDecks()

    @Query("DELETE FROM deck_cards")
    suspend fun clearDeckCards()

    @Query("DELETE FROM deck_choices")
    suspend fun clearDeckChoices()

    @Query("DELETE FROM deck_choices WHERE deck = :deck")
    suspend fun deleteChoices(deck: String)

    @Query("DELETE FROM decks WHERE id = :deck")
    suspend fun deleteDeck(deck: String)

    @Query("DELETE FROM deck_cards WHERE deck = :deck AND section = :section")
    suspend fun clear(deck: String, section: Section)

    @Query(
        """
        INSERT INTO deck_cards (deck, section, card, quantity) VALUES (:deck, :section, :card, :quantity)
        ON CONFLICT (deck, section, card) DO UPDATE SET quantity = quantity + excluded.quantity
        """
    )
    suspend fun addToCard(deck: String, section: Section, card: String, quantity: Int)

    @Query("DELETE FROM deck_cards WHERE quantity <= 0")
    suspend fun deleteEmptyCards()
}

/** The Friends and their Collections, which only the server changes. */
@Dao
interface FriendsDao {
    @Query("SELECT * FROM friends ORDER BY name COLLATE NOCASE, player")
    fun friends(): Flow<List<Friend>>

    @Transaction
    @Query("SELECT * FROM friends ORDER BY name COLLATE NOCASE, player")
    fun friendsWithCopies(): Flow<List<FriendWithCopies>>

    @Query("SELECT language, printing, quantity FROM friend_owned WHERE friend = :friend")
    fun ownedBy(friend: String): Flow<List<OwnedPrinting>>

    /** Every Printing that some Friend owns. */
    @Query("SELECT DISTINCT language, printing AS id FROM friend_owned")
    fun friendPrintings(): Flow<List<PrintingId>>

    @Query("SELECT quantity FROM friend_owned WHERE friend = :friend AND language = :language AND printing = :printing")
    suspend fun quantityOwnedBy(friend: String, language: String, printing: String): Int?

    @Query("SELECT * FROM friends")
    suspend fun readFriends(): List<Friend>

    suspend fun friendVersions() = readFriends().associate { it.player to it.version }

    /** Applies what the server answered [now]. Whoever is not in [download] is no longer a Friend. */
    @Transaction
    suspend fun saveFriends(download: List<DownloadedFriend>, now: Long) {
        (readFriends().map { it.player } - download.map { it.player }.toSet()).forEach {
            deleteFriend(it)
            deleteOwnedBy(it)
        }
        download.forEach { (player, name, version, owned) ->
            saveFriend(Friend(player, name, version, now))
            val (some, none) = owned.map { FriendCopies(player, it.language, it.printing, it.quantity) }.partition { it.quantity > 0 }
            saveFriendCopies(some)
            deleteFriendCopies(none)
        }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFriend(friend: Friend)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFriendCopies(copies: List<FriendCopies>)

    @Delete
    suspend fun deleteFriendCopies(copies: List<FriendCopies>)

    @Query("DELETE FROM friends WHERE player = :friend")
    suspend fun deleteFriend(friend: String)

    @Query("DELETE FROM friend_owned WHERE friend = :friend")
    suspend fun deleteOwnedBy(friend: String)
}

/** The history of Trades. Those not sent yet also wait among the pending changes. */
@Dao
interface TradesDao : CopiesDao, FriendsDao {
    @Transaction
    @Query("SELECT * FROM trades ORDER BY date DESC, id")
    fun trades(): Flow<List<SavedTradeWithCopies>>

    @Query("SELECT COUNT(*) FROM trades WHERE isUnseen")
    fun unseenTrades(): Flow<Int>

    @Query("UPDATE trades SET isUnseen = 0 WHERE isUnseen")
    suspend fun seeTrades()

    /** Every Printing in some Trade. */
    @Query("SELECT DISTINCT language, printing AS id FROM trade_copies")
    fun tradedPrintings(): Flow<List<PrintingId>>

    /**
     * Records a Trade with [friend] of the quantities [given] and [received], and changes the player's Collection. The
     * Friend's changes once the server applies it.
     */
    @Transaction
    suspend fun record(friend: Friend, given: Map<PrintingId, Int>, received: Map<PrintingId, Int>, now: Long) {
        // It may have ended while the player filled in the Trade.
        if (readFriends().none { it.player == friend.player }) return
        val trade = SavedTrade(Uuid.random().toString(), friend.player, friend.name, isMine = true, now, isSent = false)
        saveTrade(trade)
        saveTradeCopies(
            given.map { (id, quantity) -> move(trade.id, id, -quantity, had = quantityOwned(id.language, id.id)) } +
                received.map { (id, quantity) -> move(trade.id, id, quantity, had = quantityOwnedBy(friend.player, id.language, id.id)) }
        )
    }

    /** Moves the Copies on the player's side of a [trade], whose giver [had] that many. */
    @Transaction
    suspend fun move(trade: String, id: PrintingId, change: Int, had: Int?): SavedTradeCopies {
        // Only on the phone, unlike [changeOwned].
        setOwned(OwnedPrinting(id.language, id.id, maxOf(0, (quantityOwned(id.language, id.id) ?: 0) + change)))
        // All of them, even if the player had fewer, because the Friend gets them all.
        addPending(pending(id.language, id.id, change).copy(trade = trade))
        val quantity = abs(change)
        return SavedTradeCopies(trade, isGiven = change < 0, id.language, id.id, quantity, removed = minOf(quantity, had ?: 0))
    }

    /** Undoes a [trade] of a current Friend, once, and changes the player's Collection. */
    @Transaction
    suspend fun undo(trade: String) {
        val (saved, copies) = readTrades().find { it.trade.id == trade } ?: return
        if (!saved.isSent || saved.undone != null || readFriends().none { it.player == saved.friend }) return
        // At once for a Printing that moved in both directions, as the server does.
        for ((id, moved) in copies.groupBy { it.identity }) {
            val before = quantityOwned(id.language, id.id) ?: 0
            val after = maxOf(0, before + moved.sumOf { if (it.isGiven) it.removed else -it.quantity })
            setOwned(OwnedPrinting(id.language, id.id, after))
            // Even if nothing changes here, because something may there.
            addPending(pending(id.language, id.id, after - before).copy(trade = trade, isUndo = true))
        }
        saveTrade(saved.copy(undone = Undone.NotSent, isRejected = false))
    }

    /** Deletes a [trade] not sent yet, and leaves the Collection as if it had never been recorded. */
    @Transaction
    suspend fun deleteUnsent(trade: String) {
        if (readTrades().none { it.trade.id == trade && !it.trade.isSent }) return
        reverse(listOf(trade))
        removeTrade(trade)
        // The next sync downloads everything, in case the server has it or what was sent did not fit there.
        forgetVersion()
    }

    /** The server rejected these [trades] or, if they were sent, their undos. Reverses them and leaves them for the player to see. */
    @Transaction
    suspend fun reject(trades: List<String>) {
        reverse(trades)
        markRejected(trades)
    }

    /** The player has seen that [trade] or its undo was rejected. */
    @Transaction
    suspend fun closeRejection(trade: String) {
        val rejected = readTrades().find { it.trade.id == trade && it.trade.isRejected }?.trade ?: return
        if (rejected.isSent) saveTrade(rejected.copy(isRejected = false)) else removeTrade(trade)
    }

    /** The player said that a held [trade] is not the same as the [other]. The next sync sends it again. */
    @Query("UPDATE trades SET heldBy = NULL, toldApart = toldApart || :other || ' ' WHERE id = :trade AND heldBy = :other")
    suspend fun tellApart(trade: String, other: String)

    /** Unless the player told them apart while the server answered. */
    @Query("UPDATE trades SET heldBy = :other WHERE id = :trade AND instr(toldApart, :other) = 0")
    suspend fun hold(trade: String, other: String)

    /** From the phone, with its Copies. */
    @Transaction
    suspend fun removeTrade(trade: String) {
        deleteCopiesOf(trade)
        deleteTrade(trade)
    }

    /** Leaves the Collection as if the pending changes of the [trades], or of their undos, had never been made. */
    @Transaction
    suspend fun reverse(trades: List<String>) {
        val removed = readTrades().filter { !it.trade.isSent }.flatMap { it.copies }.filter { it.isGiven }
            .associate { (it.trade to it.identity) to it.removed }
        val pending = readPending().groupBy { it.identity }
        for ((id, changes) in pending.filterValues { all -> all.any { it.trade in trades } }) {
            // Adding a quantity back is not enough, because a later change may have depended on it.
            val changed = changes.sumOf { change -> removed[change.trade to id]?.takeIf { change.change < 0 }?.let { -it } ?: change.change }
            val before = (quantityOwned(id.language, id.id) ?: 0) - changed
            replay(id, before, changes.filter { it.trade !in trades })
        }
        trades.forEach { deletePendingOf(it) }
    }

    /** Leaves the Copies that there are after the pending [changes] to a Printing that had the [quantity]. */
    @Transaction
    suspend fun replay(id: PrintingId, quantity: Int, changes: List<PendingChange>) {
        val after = changes.fold(quantity) { copies, (_, language, printing, change, position, trade, isUndo) ->
            val after = maxOf(0, copies + change)
            // So that [reverse] knows what each one really changed.
            if (isUndo) saveChange(position, after - copies)
            else if (trade != null && change < 0) saveRemoved(trade, language, printing, copies - after)
            after
        }
        setOwned(OwnedPrinting(id.language, id.id, after))
    }

    @Query("UPDATE trade_copies SET removed = :removed WHERE trade = :trade AND isGiven AND language = :language AND printing = :printing")
    suspend fun saveRemoved(trade: String, language: String, printing: String, removed: Int)

    @Query("UPDATE pending SET change = :change WHERE position = :position")
    suspend fun saveChange(position: Long, change: Int)

    /** The next sync downloads everything, but not as the first one, so new Trades are still new to the player. */
    @Query("UPDATE account SET version = 0")
    suspend fun forgetVersion()

    @Transaction
    @Query("SELECT * FROM trades")
    suspend fun readTrades(): List<SavedTradeWithCopies>

    /** Replaces the one on the phone with what the server applied. In the [isFirst] download nothing is new to the player. */
    @Transaction
    suspend fun saveDownloaded(trade: DownloadedTrade, isFirst: Boolean) {
        val undone = when (trade.isUndoneByMe) {
            true -> Undone.ByPlayer
            false -> Undone.ByFriend
            null -> Undone.NotSent.takeIf { readPending().any { it.isUndo && it.trade == trade.id } }
        }
        val before = readTrades().find { it.trade.id == trade.id }?.trade
        val isRejected = before?.isRejected == true
        val isNew = if (undone == Undone.ByFriend) before?.undone != Undone.ByFriend else before == null && !trade.isMine
        // To undo it, even on another phone, the player had to see it.
        val isUnseen = undone != Undone.ByPlayer && (before?.isUnseen == true || isNew && !isFirst)
        saveTrade(
            SavedTrade(
                trade.id, trade.friend, trade.friendName, trade.isMine, trade.date, isSent = true, undone, isRejected, isUnseen = isUnseen,
            )
        )
        saveTradeCopies(trade.copies.map { SavedTradeCopies(trade.id, it.isGiven, it.language, it.printing, it.quantity, it.removed) })
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTrade(trade: SavedTrade)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTradeCopies(copies: List<SavedTradeCopies>)

    @Query("UPDATE trades SET isRejected = 1, undone = NULL WHERE id IN (:trades)")
    suspend fun markRejected(trades: List<String>)

    @Query("DELETE FROM pending WHERE trade = :trade")
    suspend fun deletePendingOf(trade: String)

    @Query("DELETE FROM trade_copies WHERE trade = :trade")
    suspend fun deleteCopiesOf(trade: String)

    @Query("DELETE FROM trades WHERE id = :trade")
    suspend fun deleteTrade(trade: String)

    @Query("DELETE FROM trades")
    suspend fun clearTrades()

    @Query("DELETE FROM trade_copies")
    suspend fun clearTradeCopies()
}

/** What concerns the Copies, the Decks, the Friends and the Trades at once, because they sync and leave together. */
@Dao
interface SyncDao : CopiesDao, DecksDao, FriendsDao, TradesDao {
    @Query("SELECT * FROM requests")
    fun requests(): Flow<List<SavedRequest>>

    /** Keeps the requests in [answer], unless [player] signed out meanwhile. */
    @Transaction
    suspend fun saveRequests(player: String, answer: Friends) {
        if (readAccount()?.player != player) return
        val before = readRequests().associateBy { it.player }
        val received = answer.received.map {
            before[it.player]?.takeIf { it.state == RequestState.Received } ?: SavedRequest(it.player, RequestState.Received, isUnseen = true)
        }
        val sent = answer.sent.map { SavedRequest(it.player, RequestState.Sent, isUnseen = false) }
        val accepted = answer.friends.mapNotNull {
            val request = before[it.player]
            if (request?.state == RequestState.Sent) request.copy(state = RequestState.Accepted, isUnseen = true)
            else request?.takeIf { it.state == RequestState.Accepted }
        }
        clearRequests()
        addRequests(received + sent + accepted)
    }

    @Query("UPDATE requests SET isUnseen = 0 WHERE isUnseen")
    suspend fun seeRequests()

    @Query("SELECT * FROM requests")
    suspend fun readRequests(): List<SavedRequest>

    @Insert
    suspend fun addRequests(requests: List<SavedRequest>)

    @Query("DELETE FROM requests")
    suspend fun clearRequests()

    /** Null without an account. A phone that is not part of it yet sends all its Copies and Decks. */
    @Transaction
    suspend fun startSync(): Outgoing? {
        val account = readAccount() ?: return null
        if (account.stage != Stage.Apart) return outgoing(account)
        addAllToPending()
        val joining = account.copy(stage = Stage.Joining)
        saveAccount(joining)
        return outgoing(joining)
    }

    @Transaction
    suspend fun outgoing(account: Account): Outgoing {
        val decks = readDecks().associateBy { it.deck.id }
        return Outgoing(
            account,
            readPending(),
            readPendingDecks().map { DeckVersion(it.id, it.deck, decks[it.deck]?.toContent()) },
            readTrades().map { it.trade }.filter { !it.isSent && !it.isRejected }.map {
                NewTrade(it.id, it.friend, it.date, it.toldApart.split(' ').filter(String::isNotEmpty))
            },
        )
    }

    /** Applies what the server answered after counting [sent]. */
    @Transaction
    suspend fun finishSync(sent: Outgoing, download: Download) {
        val account = readAccount() ?: return
        if (download.refused) {
            deletePending(Long.MAX_VALUE, held = emptyList())
            clearPendingDecks()
            saveAccount(account.copy(name = download.name, stage = Stage.Apart))
            return
        }
        // Before the quantities of the server, which has none of what they changed on the phone.
        reject(download.rejected)
        sent.changes.lastOrNull()?.let { deletePending(it.position, held = download.held.map(HeldTrade::trade)) }
        download.held.forEach { hold(it.trade, it.other) }
        sent.decks.forEach { deletePendingDeck(it.id) }
        // An undo made in the meantime of a Trade already undone changes nothing there, and what the first one did comes below.
        download.trades.filter { it.isUndoneByMe != null }.forEach { deletePendingOf(it.id) }
        // Those the player made in the meantime, which the server does not know.
        val pending = readPending().groupBy { it.identity }
        download.owned.forEach { row ->
            replay(row.identity, row.quantity, pending[row.identity].orEmpty())
        }
        val changedDecks = readPendingDecks().map { it.deck }.toSet()
        download.decks.forEach { (deck, content) ->
            // The one on the phone will reach the server later, so it wins, but never over a deletion.
            if (content != null && deck in changedDecks) return@forEach
            removeFromPhone(deck)
            if (content == null) return@forEach
            saveDeck(SavedDeck(deck, content.name, content.format))
            saveCards(content.cards.map { SavedDeckCard(deck, it.section, it.card, it.quantity) })
            saveChoices(content.choices.map { SavedDeckChoice(deck, it.card, it.friend, it.place, it.isRefused) })
        }
        download.trades.forEach { saveDownloaded(it, isFirst = account.version < 0) }
        saveAccount(account.copy(name = download.name, version = download.version, stage = Stage.Joined))
    }

    /**
     * Makes the phone part of an account that refused its Copies and Decks, after adding them to it if [isAdding] or else
     * deleting them. False if there is none.
     */
    @Transaction
    suspend fun join(isAdding: Boolean): Boolean {
        val account = readAccount()
        if (account?.stage != Stage.Apart) return false
        // Pending changes have an id, so adding them counts once however many times they are sent.
        if (isAdding) addAllToPending() else clearData()
        saveAccount(account.copy(stage = Stage.Joined))
        return true
    }

    /** Forgets an account that refused the data on the phone, which stays. False if there is none. */
    @Transaction
    suspend fun leaveRefused(): Boolean {
        if (readAccount()?.stage != Stage.Apart) return false
        clearRequests()
        deleteAccount()
        return true
    }

    /** Removes from the phone everything that belongs to the player, with the tray and what was not sent yet. */
    @Transaction
    suspend fun signOut() {
        clearData()
        clearTray()
        deletePending(Long.MAX_VALUE, held = emptyList())
        clearPendingDecks()
        saveFriends(emptyList(), now = 0)
        clearTrades()
        clearTradeCopies()
        clearRequests()
        deleteAccount()
    }

    @Transaction
    suspend fun clearData() {
        clearOwned()
        clearDecks()
        clearDeckCards()
        clearDeckChoices()
    }

    @Transaction
    suspend fun addAllToPending() {
        readOwned().forEach { addPending(pending(it.language, it.printing, it.quantity)) }
        readDecks().forEach { addPendingDeck(PendingDeck(Uuid.random().toString(), it.deck.id)) }
    }
}

private fun SavedDeckWithCards.toContent() =
    DeckContent(
        deck.name,
        deck.format,
        cards.map { DeckContentCard(it.section, it.card, it.quantity) },
        choices.map { DeckContentChoice(it.card, it.friend, it.place, it.isRefused) },
    )

private fun pending(language: String, printing: String, change: Int) =
    PendingChange(Uuid.random().toString(), language, printing, change)

@Database(
    entities = [
        OwnedPrinting::class, WaitingCopies::class, DownloadedCatalogue::class, Account::class, PendingChange::class,
        SavedDeck::class, SavedDeckCard::class, SavedDeckChoice::class, PendingDeck::class, Friend::class,
        FriendCopies::class, SavedTrade::class, SavedTradeCopies::class, SavedRequest::class,
    ],
    version = 12,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6, spec = SendDecks::class),
        AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12),
    ],
)
@ConstructedBy(MazzoDatabaseConstructor::class)
abstract class MazzoDatabase : RoomDatabase() {
    abstract fun copies(): CopiesDao
    abstract fun catalogue(): CatalogueDao
    abstract fun decks(): DecksDao
    abstract fun friends(): FriendsDao
    abstract fun trades(): TradesDao
    abstract fun sync(): SyncDao
}

/** Sends the Decks of a phone that was part of an account before they synced, and downloads those of other phones. */
internal class SendDecks : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            INSERT INTO pending_decks (deck, id) SELECT decks.id, lower(hex(randomblob(16)))
            FROM decks, account WHERE stage != 'Apart'
            """
        )
        connection.execSQL("UPDATE account SET version = 0")
    }
}

@Suppress("KotlinNoActualForExpect") // Room generates them.
expect object MazzoDatabaseConstructor : RoomDatabaseConstructor<MazzoDatabase> {
    override fun initialize(): MazzoDatabase
}

fun RoomDatabase.Builder<MazzoDatabase>.open(queryContext: CoroutineContext): MazzoDatabase =
    setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(queryContext).build()
