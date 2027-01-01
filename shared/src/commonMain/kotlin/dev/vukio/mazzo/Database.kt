package dev.vukio.mazzo

import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Delete
import androidx.room3.DeleteColumn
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

/** How many of a Printing the player has on the way, which are not Copies until they arrive. */
@Serializable
@Entity(tableName = "on_the_way", primaryKeys = ["language", "printing"])
data class PrintingOnTheWay(val language: String, val printing: String, val quantity: Int) {
    val identity get() = PrintingId(language, printing)
}

/** A Printing that the player keeps, with or without Copies. */
@Entity(tableName = "kept", primaryKeys = ["language", "printing"])
data class KeptPrinting(val language: String, val printing: String) {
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

/** The last version whose news the player saw, or the one that they installed first. It is of the phone, not of the account. A single row. */
@Entity(tableName = "seen_version")
data class SeenVersion(val version: String, @PrimaryKey val row: Int = 0)

/** A Notice that the player closed on this phone, for good. */
@Entity(tableName = "closed_notices")
data class ClosedNotice(@PrimaryKey val id: Long)

/** A Card of the Decks, without a [language], or an owned Printing that the player was told that Mazzo no longer has. */
@Entity(tableName = "closed_gone", primaryKeys = ["language", "id"])
data class ClosedGone(val language: String, val id: String)

/** Whether an Unreleased card has yet to be published, turned out to be another Card that the player has yet to see, or neither. */
enum class Expectation { Waiting, Turned, Done }

/** An Unreleased card as the phone last knew it, to compare with the official one. */
@Entity(tableName = "expected_cards")
data class ExpectedCard(
    @PrimaryKey val number: String,
    val name: String,
    /** Its [Card.printedText]. */
    val text: String,
    val hasTrigger: Boolean,
    val state: Expectation,
)

/** The last version whose line the player closed on this phone. A single row. */
@Entity(tableName = "closed_version")
data class ClosedVersion(val version: String, @PrimaryKey val row: Int = 0)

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
    /** Every push brings it back, so that the phone discards those for an account that left it. */
    @ColumnInfo(defaultValue = "") val signIn: String = Uuid.random().toString(),
    /** Whether the maintainer removed the name, until the player chooses another. */
    @ColumnInfo(defaultValue = "0") val isNameRemoved: Boolean = false,
    /** Why the player is Suspended, or null. */
    val suspension: String? = null,
    /** Whether the player signed in, or did something that notifications can follow, so that they are asked to allow them. */
    @ColumnInfo(defaultValue = "0") val expectsNotifications: Boolean = true,
) {
    /** Whether the player can have Friends and Trades. */
    val canHaveFriends get() = name != null && suspension == null
}

/**
 * Whether the Copies and Decks on the phone are part of the account. When [Joining], the server has not answered yet. When
 * [Deleted], the account is gone and the player has yet to say whether the phone keeps its Copies and Decks.
 */
enum class Stage { Apart, Joining, Joined, Deleted }

/** A change to an owned quantity, or to one on the way, that the server may not have counted yet. Its [id] lets it count only once. */
@Serializable
@Entity(tableName = "pending")
data class PendingChange(
    val id: String,
    val language: String,
    val printing: String,
    val change: Int,
    @Transient @PrimaryKey(autoGenerate = true) val position: Long = 0,
    /** Whether it is to what is on the way, which the server gets apart. */
    @Transient @ColumnInfo(defaultValue = "0") val isOnTheWay: Boolean = false,
    /** Whether [change] of those on the way arrived, which moves them to the Copies at once, as far as they are still there. */
    @ColumnInfo(defaultValue = "0") val isArrival: Boolean = false,
) {
    val identity get() = PrintingId(language, printing)
}

/** A change to a [deck], or its deletion, that the server may not have counted yet. Its [id] lets it count only once. */
@Entity(tableName = "pending_decks")
data class PendingDeck(@PrimaryKey val id: String, val deck: String)

/** The last mark on a Printing, which the server may not have counted yet. Its [id] lets it count only once. */
@Serializable
@Entity(tableName = "pending_marks", primaryKeys = ["language", "printing"])
data class PendingMark(val id: String, val language: String, val printing: String, val isKept: Boolean) {
    val identity get() = PrintingId(language, printing)
}

/** A Deck as stored. Its [id] is the same on every phone. */
@Entity(tableName = "decks")
data class SavedDeck(
    @PrimaryKey val id: String,
    val name: String,
    val format: Format = Format.Standard,
    /** Milliseconds since 1970, or null for those from before 1.2.0. */
    val created: Long? = null,
)

/** The order that the player last chose for their Decks. It is of the phone, so signing out leaves it. */
@Entity(tableName = "deck_order")
data class ChosenDeckOrder(val chosen: DeckOrder, @PrimaryKey val row: Int = 0)

/** How many Copies of a [card], by its number, a [deck] has in a [section]. */
@Entity(tableName = "deck_cards", primaryKeys = ["deck", "section", "card"])
data class SavedDeckCard(val deck: String, val section: Section, val card: String, val quantity: Int)

/**
 * What the player says about asking a [friend], or a member of a Community, for a [card] of a [deck]. It stays when they are
 * neither any more, in case that returns.
 */
@Entity(tableName = "deck_choices", primaryKeys = ["deck", "card", "friend"])
data class SavedDeckChoice(
    val deck: String,
    val card: String,
    val friend: String,
    /**
     * The first one is asked first, and all of them before anyone else, but the members only after every Friend. Null if the
     * player has not chosen this one.
     */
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
    /** When it was created. Not in the Decks from before 1.2.0, nor in those that 1.1.0 changed. */
    val created: Long? = null,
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
    @PrimaryKey override val player: String,
    override val name: String,
    /** The last version of their Collection that this phone has. */
    val version: Long,
    /** When it was downloaded, in milliseconds since 1970. */
    override val updated: Long,
    /** Whether they accepted the terms of use, without which they can answer no Trade. */
    @ColumnInfo(defaultValue = "1") val hasAcceptedTerms: Boolean = true,
) : Giver

/** How many Copies of a Printing a [friend] owns. */
@Entity(tableName = "friend_owned", primaryKeys = ["friend", "language", "printing"])
data class FriendCopies(val friend: String, val language: String, val printing: String, val quantity: Int)

/** A Printing that a [friend] keeps, with or without Copies. */
@Entity(tableName = "friend_kept", primaryKeys = ["friend", "language", "printing"])
data class FriendKept(val friend: String, val language: String, val printing: String) {
    val identity get() = PrintingId(language, printing)
}

/** A [card] that a [friend] owns and uses in a Deck, and how many Copies of it they can give without leaving any Deck short. */
@Entity(tableName = "friend_in_decks", primaryKeys = ["friend", "card"])
data class FriendCardInDecks(val friend: String, val card: String, val canGive: Int)

data class FriendWithCopies(
    @Embedded val friend: Friend,
    @Relation(parentColumns = ["player"], entityColumns = ["friend"]) val copies: List<FriendCopies>,
    @Relation(parentColumns = ["player"], entityColumns = ["friend"]) val kept: List<FriendKept>,
    @Relation(parentColumns = ["player"], entityColumns = ["friend"]) val inDecks: List<FriendCardInDecks>,
)

/** A Community of the player, or one that they asked to join, as last downloaded. */
@Entity(tableName = "communities")
data class SavedCommunity(
    @PrimaryKey val id: String,
    val name: String,
    /** Null until they accept the player. */
    val code: String?,
    /** Whether the player left or deleted it on this phone, until the server says how that went. */
    @ColumnInfo(defaultValue = "0") val isLeaving: Boolean = false,
)

/** What the player has not seen yet of a [community]: the [role] that they were given, or null if they are no longer in it. */
@Entity(tableName = "community_news")
data class CommunityNews(@PrimaryKey val community: String, val name: String, val role: CommunityRole?)

/** Someone in a [community] of the player, or who asks them to join it. */
@Entity(tableName = "community_players", primaryKeys = ["community", "player"])
data class SavedCommunityPlayer(
    val community: String,
    val player: String,
    val name: String,
    /** Null if they are not in it yet. */
    val role: CommunityRole?,
    /** The order in which the server gives them. */
    val position: Int,
)

data class SavedCommunityWithPlayers(
    @Embedded val community: SavedCommunity,
    @Relation(parentColumns = ["id"], entityColumns = ["community"]) val players: List<SavedCommunityPlayer>,
) {
    /** Those who wait for the player's answer. */
    val requests get() = players.filter { it.role == null }.sortedBy { it.position }.map { OtherPlayer(it.player, it.name) }

    /** Null if the player is not in it yet. */
    fun toCommunity(): Community? {
        val members = players.sortedBy { it.position }.mapNotNull { row -> row.role?.let { CommunityMember(row.player, row.name, it) } }
        return community.code?.let { Community(community.id, community.name, it, members, requests) }
    }
}

fun List<SavedCommunityWithPlayers>.toCommunities() = Communities(
    mapNotNull { it.toCommunity() },
    map { it.community }.filter { it.code == null }.map { AskedCommunity(it.id, it.name) },
)

/** A member of a Community of the player who is not a Friend and whose Spares they see, as last downloaded. */
@Entity(tableName = "members")
data class SavedMember(
    @PrimaryKey val player: String,
    /** The last version of their Spares that this phone has. */
    val version: Long,
    /** When it was downloaded, in milliseconds since 1970. */
    val updated: Long,
)

/** A Printing that a [member] offers. */
@Entity(tableName = "spares", primaryKeys = ["member", "language", "printing"])
data class SavedSpares(
    val member: String,
    val language: String,
    val printing: String,
    /** How many Copies of its Card they offer in total, of any Printing. The same in every Printing of the Card. */
    val offered: Int,
    /** How many of those can be of this Printing. */
    val most: Int,
) {
    val card get() = printing.substringBefore("_")
}

data class MemberWithSpares(
    @Embedded val member: SavedMember,
    @Relation(parentColumns = ["player"], entityColumns = ["member"]) val spares: List<SavedSpares>,
) {
    /** How many Copies they offer of all the Cards. */
    val offered get() = spares.distinctBy { it.card }.sumOf { it.offered }
}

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

/** A Trade as stored, seen by the player. While it is not sent, it is [TradeState.Pending] too. */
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
    @ColumnInfo(defaultValue = "Accepted") val state: TradeState,
    @ColumnInfo(name = "undone") val undo: Undo? = null,
    /** Whether the player has yet to see that the server rejected it or, if it was sent, its undo, which only older versions sent. */
    @ColumnInfo(defaultValue = "0") val isRejected: Boolean = false,
    /** Whether the Friend recorded it, answered it or did something about its undo, and the player has not opened the history since. */
    @ColumnInfo(defaultValue = "0") val isUnseen: Boolean = false,
    /** Whether it was unseen already when the Friend asked to undo it, and so stays unseen if that request goes away. */
    @ColumnInfo(defaultValue = "0") val wasUnseen: Boolean = false,
    /** Whether it was proposed before it happened, and not recorded afterwards. */
    @ColumnInfo(defaultValue = "0") val isProposed: Boolean = false,
    /** Whether it is the player's turn while it is pending. Afterwards, whether they accepted or declined it. */
    @ColumnInfo(defaultValue = "0") val isTurn: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isAgreed: Boolean = false,
    /** Which version of its Copies it has. */
    @ColumnInfo(defaultValue = "1") val version: Int = 1,
)

/** Copies that move in a [trade], of which the giver only had as many as [removed]. That is null until it is accepted. */
@Entity(tableName = "trade_copies", primaryKeys = ["trade", "isGiven", "language", "printing"])
data class SavedTradeCopies(
    val trade: String, val isGiven: Boolean, val language: String, val printing: String, val quantity: Int, val removed: Int?,
) {
    val identity get() = PrintingId(language, printing)
}

/** Copies that a [trade] moved in the version before, to mark what is different. */
@Entity(tableName = "previous_trade_copies", primaryKeys = ["trade", "isGiven", "language", "printing"])
data class PreviousTradeCopies(val trade: String, val isGiven: Boolean, val language: String, val printing: String, val quantity: Int) {
    val identity get() = PrintingId(language, printing)
}

data class SavedTradeWithCopies(
    @Embedded val trade: SavedTrade,
    @Relation(parentColumns = ["id"], entityColumns = ["trade"]) val copies: List<SavedTradeCopies>,
    @Relation(parentColumns = ["id"], entityColumns = ["trade"]) val previous: List<PreviousTradeCopies>,
)

/** What a sync sends. */
data class Outgoing(
    val account: Account,
    val changes: List<PendingChange>,
    val onTheWay: List<PendingChange>,
    val marks: List<PendingMark>,
    val decks: List<DeckVersion>,
    val trades: List<NewTrade>,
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

    @Query("SELECT * FROM expected_cards")
    suspend fun expected(): List<ExpectedCard>

    /** Those already there stay as they are. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun expect(cards: List<ExpectedCard>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(cards: List<ExpectedCard>)

    @Query("SELECT * FROM expected_cards WHERE state = 'Turned' ORDER BY number")
    fun turned(): Flow<List<ExpectedCard>>

    @Query("UPDATE expected_cards SET state = 'Done' WHERE number IN (:numbers)")
    suspend fun closeTurned(numbers: List<String>)
}

@Dao
interface VersionsDao {
    /** Null until a new install notes its own. */
    @Query("SELECT version FROM seen_version")
    fun seen(): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun noteFirst(version: SeenVersion)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun see(version: SeenVersion)

    @Query("SELECT id FROM closed_notices")
    fun closedNotices(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun close(notice: ClosedNotice)

    /** Null until the player closes one. */
    @Query("SELECT version FROM closed_version")
    fun closedVersion(): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun close(version: ClosedVersion)

    @Query("SELECT * FROM closed_gone")
    fun closedGone(): Flow<List<ClosedGone>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun close(gone: List<ClosedGone>)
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

    @Query("SELECT * FROM on_the_way")
    fun onTheWay(): Flow<List<PrintingOnTheWay>>

    /** Like [changeOwned], for what is on the way, which also stops at [MOST_ON_THE_WAY]. */
    @Transaction
    suspend fun changeOnTheWay(language: String, printing: String, change: Int) {
        val before = quantityOnTheWay(language, printing) ?: 0
        val after = (before + change).coerceIn(0, MOST_ON_THE_WAY)
        if (after == before) return
        setOnTheWay(PrintingOnTheWay(language, printing, after))
        if ((readAccount()?.stage ?: Stage.Apart) != Stage.Apart) {
            addPending(pending(language, printing, after - before, isOnTheWay = true))
        }
    }

    /** A row without Copies goes. */
    @Transaction
    suspend fun setOnTheWay(row: PrintingOnTheWay) = if (row.quantity > 0) saveOnTheWay(row) else deleteOnTheWay(row)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveOnTheWay(row: PrintingOnTheWay)

    @Delete
    suspend fun deleteOnTheWay(row: PrintingOnTheWay)

    @Query("SELECT * FROM on_the_way")
    suspend fun readOnTheWay(): List<PrintingOnTheWay>

    @Query("SELECT quantity FROM on_the_way WHERE language = :language AND printing = :printing")
    suspend fun quantityOnTheWay(language: String, printing: String): Int?

    @Query("DELETE FROM on_the_way")
    suspend fun clearOnTheWay()

    /** Moves as many as [copies] of those on the way to the Copies, as a single change. What does not fit stays. */
    @Transaction
    suspend fun arrive(language: String, printing: String, copies: Int) {
        val coming = quantityOnTheWay(language, printing) ?: 0
        val owned = quantityOwned(language, printing) ?: 0
        val moved = arriving(copies, coming, owned)
        if (moved == 0) return
        setOnTheWay(PrintingOnTheWay(language, printing, coming - moved))
        setOwned(OwnedPrinting(language, printing, owned + moved))
        if ((readAccount()?.stage ?: Stage.Apart) != Stage.Apart) {
            addPending(pending(language, printing, moved, isOnTheWay = true, isArrival = true))
        }
    }

    @Transaction
    suspend fun arriveAll() = readOnTheWay().forEach { arrive(it.language, it.printing, it.quantity) }

    /** Leaves one Copy of a Printing that has none, so that a second tap adds nothing. */
    @Transaction
    suspend fun returnLastCopy(language: String, printing: String) {
        if (quantityOwned(language, printing) == null) changeOwned(language, printing, 1)
    }

    @Query("SELECT language, printing AS id FROM kept")
    fun kept(): Flow<List<PrintingId>>

    /** Marks the [printings] as Kept, or no longer. Every mark by the player goes through here, so that it reaches their account. */
    @Transaction
    suspend fun keep(printings: Set<PrintingId>, isKept: Boolean) {
        // Apart from an account, joining it sends every mark.
        val isApart = (readAccount()?.stage ?: Stage.Apart) == Stage.Apart
        for ((language, printing) in printings) {
            setKept(KeptPrinting(language, printing), isKept)
            if (!isApart) addPendingMark(PendingMark(Uuid.random().toString(), language, printing, isKept))
        }
    }

    @Transaction
    suspend fun setKept(printing: KeptPrinting, isKept: Boolean) = if (isKept) saveKept(printing) else deleteKept(printing)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveKept(printing: KeptPrinting)

    @Delete
    suspend fun deleteKept(printing: KeptPrinting)

    @Query("SELECT * FROM kept")
    suspend fun readKept(): List<KeptPrinting>

    @Query("DELETE FROM kept")
    suspend fun clearKept()

    @Query("SELECT * FROM pending_marks")
    fun pendingMarks(): Flow<List<PendingMark>>

    @Query("SELECT * FROM pending_marks")
    suspend fun readPendingMarks(): List<PendingMark>

    /** In the place of the one before on that Printing, because the last one is enough. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addPendingMark(mark: PendingMark)

    @Query("DELETE FROM pending_marks WHERE id = :id")
    suspend fun deletePendingMark(id: String)

    @Query("DELETE FROM pending_marks")
    suspend fun clearPendingMarks()

    @Query("SELECT * FROM account")
    fun account(): Flow<Account?>

    /** Grows with each change by the player. Null when none is pending. */
    @Query("SELECT MAX(position) FROM pending")
    fun lastPending(): Flow<Long?>

    /**
     * Keeps [account] unless there was one, and returns the player whose account it is. The same player gets the new value of
     * the sign-in, because a phone restored from a backup has that of another phone.
     */
    @Transaction
    suspend fun signIn(account: Account): String {
        val before = readAccount()
        if (before == null) saveAccount(account)
        else if (before.player == account.player) saveAccount(before.copy(signIn = account.signIn, expectsNotifications = true))
        return before?.player ?: account.player
    }

    /** Choosing the first name is no reason to ask for notifications. */
    @Query(
        "UPDATE account SET name = :name, isNameRemoved = 0, " +
            "expectsNotifications = CASE WHEN name IS NULL THEN 0 ELSE expectsNotifications END"
    )
    suspend fun saveName(name: String)

    @Query("UPDATE account SET expectsNotifications = 1")
    suspend fun expectNotifications()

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

    /**
     * Moves the whole tray to the owned Copies, or to those [onTheWay], and returns it. While a row lacks its Printing, it
     * does nothing.
     */
    @Transaction
    suspend fun emptyTray(onTheWay: Boolean = false): List<WaitingCopies> {
        val waiting = readTray()
        if (waiting.any { it.printing.isEmpty() }) return emptyList()
        waiting.forEach {
            if (onTheWay) changeOnTheWay(it.language, it.printing, it.quantity)
            else changeOwned(it.language, it.printing, it.quantity)
        }
        clearTray()
        return waiting
    }

    /** Moves [added] from the owned Copies, or from those [onTheWay], back to the tray, as far as they are still there. */
    @Transaction
    suspend fun returnToTray(added: List<WaitingCopies>, onTheWay: Boolean = false) {
        added.forEach {
            val there = if (onTheWay) quantityOnTheWay(it.language, it.printing) else quantityOwned(it.language, it.printing)
            val taken = minOf(it.quantity, there ?: 0)
            if (onTheWay) changeOnTheWay(it.language, it.printing, -taken) else changeOwned(it.language, it.printing, -taken)
            addToTray(it.card, it.language, it.printing, taken)
        }
        deleteEmptyTrayRows()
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

    /** All those up to the [last] one. */
    @Query("DELETE FROM pending WHERE position <= :last")
    suspend fun deletePending(last: Long)
}

/** Every change by the player to a Deck ends in [markChanged], so that it reaches their account. */
@Dao
interface DecksDao {
    @Transaction
    @Query("SELECT * FROM decks ORDER BY name COLLATE NOCASE, id")
    fun decks(): Flow<List<SavedDeckWithCards>>

    /** Null until the player chooses one. */
    @Query("SELECT chosen FROM deck_order")
    fun order(): Flow<DeckOrder?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun chooseOrder(order: ChosenDeckOrder)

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

    /** Asks these [friends], in order, for a [card] before any other, and none of the [refused]. They take the place of those chosen before. */
    @Transaction
    suspend fun chooseFriends(deck: String, card: String, friends: List<String>, refused: List<String>) {
        clearPlaces(deck, card)
        saveChoices(friends.mapIndexed { place, friend -> SavedDeckChoice(deck, card, friend, place, isRefused = false) })
        refused.forEach { setRefused(deck, card, it, isRefused = true) }
        markChanged(deck)
    }

    /** Asks a [member] of a Community for these [cards], after those chosen before. */
    @Transaction
    suspend fun chooseMember(deck: String, member: String, cards: List<String>) {
        cards.forEach { addChoice(deck, it, member) }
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

    @Query("SELECT created FROM decks WHERE id = :deck")
    suspend fun created(deck: String): Long?

    @Insert
    suspend fun saveDeck(deck: SavedDeck)

    @Insert
    suspend fun saveCards(cards: List<SavedDeckCard>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveChoices(choices: List<SavedDeckChoice>)

    @Query(
        """
        INSERT OR REPLACE INTO deck_choices (deck, card, friend, place, isRefused)
        SELECT :deck, :card, :friend, COALESCE(MAX(place) + 1, 0), 0 FROM deck_choices WHERE deck = :deck AND card = :card
        """
    )
    suspend fun addChoice(deck: String, card: String, friend: String)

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

    @Query("SELECT language, printing AS id FROM friend_kept WHERE friend = :friend")
    fun keptBy(friend: String): Flow<List<PrintingId>>

    @Query("SELECT * FROM friend_in_decks WHERE friend = :friend")
    fun inDecksOf(friend: String): Flow<List<FriendCardInDecks>>

    /** Every Printing that some Friend owns. */
    @Query("SELECT DISTINCT language, printing AS id FROM friend_owned")
    fun friendPrintings(): Flow<List<PrintingId>>

    @Query("SELECT * FROM friends")
    suspend fun readFriends(): List<Friend>

    suspend fun friendVersions() = readFriends().associate { it.player to it.version }

    /** Applies what the server answered [now]. Whoever is not in [download] is no longer a Friend. */
    @Transaction
    suspend fun saveFriends(download: List<DownloadedFriend>, now: Long) {
        (readFriends().map { it.player } - download.map { it.player }.toSet()).forEach {
            deleteFriend(it)
            deleteOwnedBy(it)
            deleteKeptBy(it)
            deleteInDecksOf(it)
        }
        download.forEach { (player, name, version, owned, marks, hasAcceptedTerms, inDecks) ->
            saveFriend(Friend(player, name, version, now, hasAcceptedTerms))
            val (some, none) = owned.map { FriendCopies(player, it.language, it.printing, it.quantity) }.partition { it.quantity > 0 }
            saveFriendCopies(some)
            deleteFriendCopies(none)
            val (kept, others) = marks.partition { it.isKept }
            saveFriendKept(kept.map { FriendKept(player, it.language, it.printing) })
            deleteFriendKept(others.map { FriendKept(player, it.language, it.printing) })
            if (inDecks != null) {
                deleteInDecksOf(player)
                saveInDecks(inDecks.map { FriendCardInDecks(player, it.card, it.canGive) })
            }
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFriendKept(kept: List<FriendKept>)

    @Delete
    suspend fun deleteFriendKept(kept: List<FriendKept>)

    @Query("DELETE FROM friend_kept WHERE friend = :friend")
    suspend fun deleteKeptBy(friend: String)

    @Insert
    suspend fun saveInDecks(cards: List<FriendCardInDecks>)

    @Query("DELETE FROM friend_in_decks WHERE friend = :friend")
    suspend fun deleteInDecksOf(friend: String)
}

@Dao
interface CommunitiesDao {
    @Transaction
    @Query("SELECT * FROM communities ORDER BY name COLLATE NOCASE, id")
    fun communities(): Flow<List<SavedCommunityWithPlayers>>

    /** Leaves only what the server answered, and notes what [player] has to know of what changed. */
    @Transaction
    suspend fun saveCommunities(player: String, download: Communities) {
        val now = download.communities.associateBy { it.id }
        val news = readCommunities().mapNotNull { (saved, players) ->
            val role = now[saved.id]?.roleOf(player)
            val isTold = when (role) {
                null -> saved.code != null && !saved.isLeaving
                CommunityRole.Member -> false
                else -> role != players.find { it.player == player }?.role
            }
            if (isTold) CommunityNews(saved.id, now[saved.id]?.name ?: saved.name, role) else null
        }
        // What was not seen in time and is no longer so is not told.
        deleteNews(readNews().filter { now[it.community]?.roleOf(player) != it.role })
        addNews(news)
        clearCommunities()
        clearCommunityPlayers()
        addCommunities(
            download.communities.map { SavedCommunity(it.id, it.name, it.code) } +
                download.asked.map { SavedCommunity(it.id, it.name, code = null) },
        )
        addCommunityPlayers(
            download.communities.flatMap { (id, _, _, members, requests) ->
                members.mapIndexed { position, it -> SavedCommunityPlayer(id, it.player, it.name, it.role, position) } +
                    requests.mapIndexed { position, it -> SavedCommunityPlayer(id, it.player, it.name, role = null, position) }
            },
        )
    }

    /** Without telling the player anything. */
    @Transaction
    suspend fun forgetCommunities() {
        clearCommunities()
        clearCommunityPlayers()
        clearNews()
        saveSpares(emptyList(), now = 0)
    }

    @Query("UPDATE communities SET isLeaving = 1 WHERE id = :community")
    suspend fun markLeaving(community: String)

    @Query("SELECT * FROM community_news ORDER BY name COLLATE NOCASE, community")
    fun news(): Flow<List<CommunityNews>>

    @Query("SELECT * FROM community_news")
    suspend fun readNews(): List<CommunityNews>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addNews(news: List<CommunityNews>)

    @Delete
    suspend fun deleteNews(news: List<CommunityNews>)

    @Query("DELETE FROM community_news")
    suspend fun clearNews()

    @Transaction
    @Query("SELECT * FROM communities")
    suspend fun readCommunities(): List<SavedCommunityWithPlayers>

    @Insert
    suspend fun addCommunities(communities: List<SavedCommunity>)

    @Insert
    suspend fun addCommunityPlayers(players: List<SavedCommunityPlayer>)

    @Query("DELETE FROM communities")
    suspend fun clearCommunities()

    @Query("DELETE FROM community_players")
    suspend fun clearCommunityPlayers()

    @Transaction
    @Query("SELECT * FROM members")
    fun members(): Flow<List<MemberWithSpares>>

    @Transaction
    @Query("SELECT * FROM members WHERE player = :player")
    fun member(player: String): Flow<MemberWithSpares?>

    /** Every Printing that some member offers. */
    @Query("SELECT DISTINCT language, printing AS id FROM spares")
    fun offeredPrintings(): Flow<List<PrintingId>>

    @Query("SELECT * FROM members")
    suspend fun readMembers(): List<SavedMember>

    suspend fun memberVersions() = readMembers().associate { it.player to it.version }

    /** Applies what the server answered [now]. Of whoever is not in [download], the player no longer sees any Spares. */
    @Transaction
    suspend fun saveSpares(download: List<DownloadedMember>, now: Long) {
        (readMembers().map { it.player } - download.map { it.player }.toSet()).forEach {
            deleteMember(it)
            deleteSparesOf(it)
        }
        download.forEach { (player, version, spares) ->
            saveMember(SavedMember(player, version, now))
            if (spares != null) {
                deleteSparesOf(player)
                addSpares(spares.map { SavedSpares(player, it.language, it.printing, it.offered, it.most) })
            }
        }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMember(member: SavedMember)

    @Insert
    suspend fun addSpares(spares: List<SavedSpares>)

    @Query("DELETE FROM members WHERE player = :member")
    suspend fun deleteMember(member: String)

    @Query("DELETE FROM spares WHERE member = :member")
    suspend fun deleteSparesOf(member: String)
}

/** The history of Trades, with those not sent yet. */
@Dao
interface TradesDao : CopiesDao, FriendsDao {
    @Transaction
    @Query("SELECT * FROM trades ORDER BY date DESC, id")
    fun trades(): Flow<List<SavedTradeWithCopies>>

    @Query("SELECT COUNT(*) FROM trades WHERE isUnseen")
    fun unseenTrades(): Flow<Int>

    /** How many wait for the player's answer or have something new. */
    @Query("SELECT COUNT(*) FROM trades WHERE isUnseen OR (state = 'Pending' AND isTurn) OR undone = 'AskedByFriend'")
    fun tradesToCount(): Flow<Int>

    /** The ids of those that a sync has to send. */
    @Query("SELECT id FROM trades WHERE NOT isSent AND NOT isRejected")
    fun unsentTrades(): Flow<List<String>>

    @Query("UPDATE trades SET isUnseen = 0, wasUnseen = 0 WHERE isUnseen")
    suspend fun seeTrades()

    /** Every Printing in some Trade, or in its version before. */
    @Query("SELECT language, printing AS id FROM trade_copies UNION SELECT language, printing FROM previous_trade_copies")
    fun tradedPrintings(): Flow<List<PrintingId>>

    /**
     * Records a Trade with [friend] of the quantities [given] and [received]. Neither Collection changes until they
     * accept it.
     */
    @Transaction
    suspend fun record(friend: OtherPlayer, given: Map<PrintingId, Int>, received: Map<PrintingId, Int>, now: Long) {
        // It may have ended while the player filled in the Trade.
        if (readFriends().none { it.player == friend.player }) return
        val trade = SavedTrade(Uuid.random().toString(), friend.player, friend.name, isMine = true, now, isSent = false, TradeState.Pending)
        saveTrade(trade)
        saveTradeCopies(
            given.map { (id, quantity) -> SavedTradeCopies(trade.id, isGiven = true, id.language, id.id, quantity, removed = null) } +
                received.map { (id, quantity) -> SavedTradeCopies(trade.id, isGiven = false, id.language, id.id, quantity, removed = null) }
        )
    }

    /** Deletes a [trade] not sent yet. If the server has it, the next sync brings it back. */
    @Transaction
    suspend fun deleteUnsent(trade: String) {
        if (readTrades().none { it.trade.id == trade && !it.trade.isSent }) return
        removeTrade(trade)
    }

    /** The player has seen that [trade] or its undo was rejected. */
    @Transaction
    suspend fun closeRejection(trade: String) {
        val rejected = readTrades().find { it.trade.id == trade && it.trade.isRejected }?.trade ?: return
        if (rejected.isSent) saveTrade(rejected.copy(isRejected = false)) else removeTrade(trade)
    }

    /** From the phone, with its Copies. */
    @Transaction
    suspend fun removeTrade(trade: String) {
        deleteCopiesOf(trade)
        deletePreviousCopiesOf(trade)
        deleteTrade(trade)
    }

    @Transaction
    @Query("SELECT * FROM trades")
    suspend fun readTrades(): List<SavedTradeWithCopies>

    /** Replaces the one on the phone with what the server has. In the [isFirst] download nothing is new to the player. */
    @Transaction
    suspend fun saveDownloaded(trade: DownloadedTrade, isFirst: Boolean) {
        val before = readTrades().find { it.trade.id == trade.id }?.trade
        val isSame = before?.state == trade.state && before.undo == trade.undo &&
            before.version == trade.version && before.isAgreed == trade.isAgreed
        // An answer to the player, or what they had not seen before a request to undo it, which may have been withdrawn.
        val hasOlderNews = when {
            before?.state != trade.state -> !trade.isTurn
            before.undo == Undo.AskedByFriend -> before.wasUnseen
            else -> before.isUnseen
        }
        // What the Friend did. To do the rest, even on another phone, the player had to see it.
        val isNews = when (trade.undo) {
            Undo.AskedByFriend, Undo.Declined, Undo.ByPlayer -> true
            Undo.AskedByPlayer, Undo.ByFriend -> false
            // A new version passes the turn, and agreeing to it does not.
            null, Undo.Ended -> if (trade.state == TradeState.Pending) trade.isTurn != trade.isAgreed else hasOlderNews
        }
        saveTrade(
            SavedTrade(
                trade.id, trade.friend, trade.friendName, trade.isMine, trade.date, isSent = true, trade.state, trade.undo,
                isRejected = before?.isRejected == true,
                isUnseen = if (isSame) before.isUnseen else isNews && !isFirst,
                wasUnseen = if (isSame) before.wasUnseen else trade.undo == Undo.AskedByFriend && hasOlderNews && !isFirst,
                isProposed = trade.isProposed, isTurn = trade.isTurn, isAgreed = trade.isAgreed, version = trade.version,
            )
        )
        // Another version may lack some of those of before.
        deleteCopiesOf(trade.id)
        deletePreviousCopiesOf(trade.id)
        savePreviousCopies(trade.previous.map { PreviousTradeCopies(trade.id, it.isGiven, it.language, it.printing, it.quantity) })
        saveTradeCopies(trade.copies.map { SavedTradeCopies(trade.id, it.isGiven, it.language, it.printing, it.quantity, it.removed) })
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTrade(trade: SavedTrade)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTradeCopies(copies: List<SavedTradeCopies>)

    @Insert
    suspend fun savePreviousCopies(copies: List<PreviousTradeCopies>)

    /** The server rejected these [trades]. They stay for the player to see. */
    @Query("UPDATE trades SET isRejected = 1 WHERE id IN (:trades)")
    suspend fun markRejected(trades: List<String>)

    @Query("DELETE FROM trade_copies WHERE trade = :trade")
    suspend fun deleteCopiesOf(trade: String)

    @Query("DELETE FROM previous_trade_copies WHERE trade = :trade")
    suspend fun deletePreviousCopiesOf(trade: String)

    @Query("DELETE FROM trades WHERE id = :trade")
    suspend fun deleteTrade(trade: String)

    @Query("DELETE FROM trades")
    suspend fun clearTrades()

    @Query("DELETE FROM trade_copies")
    suspend fun clearTradeCopies()

    @Query("DELETE FROM previous_trade_copies")
    suspend fun clearPreviousTradeCopies()
}

/** What concerns the Copies, the Decks, the Friends and the Trades at once, because they sync and leave together. */
@Dao
interface SyncDao : CopiesDao, DecksDao, FriendsDao, TradesDao, CommunitiesDao {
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
        val (onTheWay, changes) = readPending().partition { it.isOnTheWay }
        return Outgoing(
            account,
            changes,
            onTheWay,
            readPendingMarks(),
            readPendingDecks().map { DeckVersion(it.id, it.deck, decks[it.deck]?.toContent()) },
            readTrades().filter { !it.trade.isSent && !it.trade.isRejected }.map { (trade, copies) ->
                val moved = copies.map { NewTradeCopies(it.isGiven, it.language, it.printing, it.quantity) }
                NewTrade(trade.id, trade.friend, trade.date, moved)
            },
        )
    }

    /** Applies what the server answered after counting [sent]. */
    @Transaction
    suspend fun finishSync(sent: Outgoing, download: Download) {
        val account = readAccount() ?: return
        if (download.refused) {
            deletePending(Long.MAX_VALUE)
            clearPendingMarks()
            clearPendingDecks()
            saveAccount(account.with(download).copy(stage = Stage.Apart))
            return
        }
        markRejected(download.rejected)
        (sent.changes + sent.onTheWay).maxOfOrNull { it.position }?.let { deletePending(it) }
        sent.marks.forEach { deletePendingMark(it.id) }
        sent.decks.forEach { deletePendingDeck(it.id) }
        applyDownloaded(download.owned, download.onTheWay)
        // The mark on the phone will reach the server later, so it wins.
        val changedMarks = readPendingMarks().map { it.identity }.toSet()
        download.kept.filter { it.identity !in changedMarks }.forEach { setKept(KeptPrinting(it.language, it.printing), it.isKept) }
        val changedDecks = readPendingDecks().map { it.deck }.toSet()
        download.decks.forEach { (deck, content) ->
            // The one on the phone will reach the server later, so it wins, but never over a deletion.
            if (content != null && deck in changedDecks) return@forEach
            // 1.1.0 sends a Deck back without its date. The server is not told, so as not to overwrite a newer change.
            val created = created(deck)
            removeFromPhone(deck)
            if (content == null) return@forEach
            saveDeck(SavedDeck(deck, content.name, content.format, content.created ?: created))
            saveCards(content.cards.map { SavedDeckCard(deck, it.section, it.card, it.quantity) })
            saveChoices(content.choices.map { SavedDeckChoice(deck, it.card, it.friend, it.place, it.isRefused) })
        }
        download.trades.forEach { saveDownloaded(it, isFirst = account.version < 0) }
        download.removed.forEach { removeTrade(it) }
        saveAccount(account.with(download).copy(version = download.version, stage = Stage.Joined))
    }

    /** Saves the quantities that the server sent, with what the player changed in the meantime, which it does not know. */
    @Transaction
    suspend fun applyDownloaded(owned: List<OwnedPrinting>, onTheWay: List<PrintingOnTheWay>) {
        val (pendingOnTheWay, pendingCopies) = readPending().partition { it.isOnTheWay }
        val copyChanges = pendingCopies.groupBy { it.identity }
        val comingChanges = pendingOnTheWay.groupBy { it.identity }
        val sentOwned = owned.associate { it.identity to it.quantity }
        val sentOnTheWay = onTheWay.associate { it.identity to it.quantity }
        for (id in sentOwned.keys + sentOnTheWay.keys) {
            val changes = copyChanges[id].orEmpty()
            val coming = comingChanges[id].orEmpty()
            val (arrivals, added) = coming.partition { it.isArrival }
            val arrived = arrivals.sumOf { it.change }
            val before = quantityOwned(id.language, id.id) ?: 0
            // What the server has: the row that it sent, or else the one on the phone without what is still pending.
            var copies = sentOwned[id] ?: (before - changes.sumOf { it.change } - arrived)
            var onWay = sentOnTheWay[id] ?: ((quantityOnTheWay(id.language, id.id) ?: 0) - added.sumOf { it.change } + arrived)
            // In the order of the server, which counts what is on the way first.
            for (change in coming) {
                if (change.isArrival) {
                    val moved = arriving(change.change, onWay, copies)
                    onWay -= moved
                    copies += moved
                } else {
                    onWay = (onWay + change.change).coerceIn(0, MOST_ON_THE_WAY)
                }
            }
            copies = changes.fold(copies) { sum, it -> maxOf(0, sum + it.change) }
            // Without a row from the server, none appears where there was nothing to change.
            if (id in sentOwned || copies != before) setOwned(OwnedPrinting(id.language, id.id, copies))
            setOnTheWay(PrintingOnTheWay(id.language, id.id, onWay))
        }
    }

    private fun Account.with(download: Download) =
        copy(name = download.name, isNameRemoved = download.isNameRemoved, suspension = download.suspension)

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

    /**
     * Forgets the account and all that is only of it, with what was not sent yet. The Copies, the Decks and the tray go too if
     * they had become part of it, and stay on the phone if not.
     */
    @Transaction
    suspend fun leaveAccount() {
        if (readAccount()?.stage == Stage.Joined) {
            clearData()
            clearTray()
        }
        forgetOthers()
        deleteAccount()
    }

    /** Removes what is only of the account or comes from other players, and leaves the Copies, the Decks and the tray. */
    @Transaction
    suspend fun forgetOthers() {
        deletePending(Long.MAX_VALUE)
        clearPendingMarks()
        clearPendingDecks()
        saveFriends(emptyList(), now = 0)
        forgetCommunities()
        clearTrades()
        clearTradeCopies()
        clearPreviousTradeCopies()
        clearRequests()
    }

    /** The account no longer exists. It stays noted until the player answers, also if Mazzo closes meanwhile. */
    @Transaction
    suspend fun markDeleted() {
        val account = readAccount() ?: return
        forgetOthers()
        saveAccount(account.copy(stage = Stage.Deleted))
    }

    @Transaction
    suspend fun clearData() {
        clearOwned()
        clearOnTheWay()
        clearKept()
        clearDecks()
        clearDeckCards()
        clearDeckChoices()
    }

    @Transaction
    suspend fun addAllToPending() {
        readOwned().forEach { addPending(pending(it.language, it.printing, it.quantity)) }
        readOnTheWay().forEach { addPending(pending(it.language, it.printing, it.quantity, isOnTheWay = true)) }
        readKept().forEach { addPendingMark(PendingMark(Uuid.random().toString(), it.language, it.printing, isKept = true)) }
        readDecks().forEach { addPendingDeck(PendingDeck(Uuid.random().toString(), it.deck.id)) }
    }
}

private fun SavedDeckWithCards.toContent() =
    DeckContent(
        deck.name,
        deck.format,
        cards.map { DeckContentCard(it.section, it.card, it.quantity) },
        choices.map { DeckContentChoice(it.card, it.friend, it.place, it.isRefused) },
        deck.created,
    )

/** As many of one Printing as the server keeps on the way. */
private const val MOST_ON_THE_WAY = 10_000

/** As many of one Printing as the server keeps as Copies. */
private const val MOST_OWNED = 10_000

/** How many of [copies] can arrive, with that many on the way and as Copies. */
private fun arriving(copies: Int, onTheWay: Int, owned: Int) = minOf(copies, onTheWay, MOST_OWNED - owned).coerceAtLeast(0)

private fun pending(language: String, printing: String, change: Int, isOnTheWay: Boolean = false, isArrival: Boolean = false) =
    PendingChange(Uuid.random().toString(), language, printing, change, isOnTheWay = isOnTheWay, isArrival = isArrival)

@Database(
    entities = [
        OwnedPrinting::class, WaitingCopies::class, DownloadedCatalogue::class, Account::class, PendingChange::class,
        SavedDeck::class, SavedDeckCard::class, SavedDeckChoice::class, PendingDeck::class, Friend::class,
        FriendCopies::class, SavedTrade::class, SavedTradeCopies::class, SavedRequest::class, SeenVersion::class,
        ClosedNotice::class, ClosedVersion::class, KeptPrinting::class, PendingMark::class, FriendKept::class,
        PreviousTradeCopies::class, FriendCardInDecks::class, SavedCommunity::class, SavedCommunityPlayer::class,
        SavedMember::class, SavedSpares::class,
        CommunityNews::class, ClosedGone::class, PrintingOnTheWay::class,
        ExpectedCard::class, ChosenDeckOrder::class,
    ],
    version = 31,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6, spec = SendDecks::class),
        AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13, spec = AcceptTrades::class), AutoMigration(from = 13, to = 14, spec = ForgetTradeChanges::class),
        AutoMigration(from = 14, to = 15, spec = AddSignIn::class), AutoMigration(from = 15, to = 16, spec = NoteOldVersion::class),
        AutoMigration(from = 16, to = 17, spec = DownloadAgain::class),
        AutoMigration(from = 17, to = 18), AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20, spec = TakeTurns::class),
        AutoMigration(from = 20, to = 21), AutoMigration(from = 21, to = 22),
        AutoMigration(from = 22, to = 23), AutoMigration(from = 23, to = 24),
        AutoMigration(from = 24, to = 25), AutoMigration(from = 25, to = 26),
        AutoMigration(from = 26, to = 27, spec = DownloadAgain::class), AutoMigration(from = 27, to = 28),
        AutoMigration(from = 28, to = 29), AutoMigration(from = 29, to = 30),
        AutoMigration(from = 30, to = 31),
    ],
)
@ConstructedBy(MazzoDatabaseConstructor::class)
abstract class MazzoDatabase : RoomDatabase() {
    abstract fun copies(): CopiesDao
    abstract fun catalogue(): CatalogueDao
    abstract fun decks(): DecksDao
    abstract fun friends(): FriendsDao
    abstract fun trades(): TradesDao
    abstract fun communities(): CommunitiesDao
    abstract fun sync(): SyncDao
    abstract fun versions(): VersionsDao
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

/**
 * Every Trade that was sent had been applied. Those not sent, and the undos not sent, had changed the Collection on the phone,
 * so this reverses them: the Trades wait to be accepted, as new ones do, and the undos have to be asked for. Room updates in
 * a single transaction, so it happens whole and once.
 */
@DeleteColumn(tableName = "trades", columnName = "heldBy")
@DeleteColumn(tableName = "trades", columnName = "toldApart")
internal class AcceptTrades : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) {
        reverseTrades(connection)
        connection.execSQL("DELETE FROM pending WHERE trade IS NOT NULL")
        connection.execSQL("UPDATE trades SET state = 'Pending' WHERE NOT isSent")
        connection.execSQL("UPDATE trade_copies SET removed = NULL WHERE trade IN (SELECT id FROM trades WHERE NOT isSent)")
        connection.execSQL("UPDATE trades SET undone = NULL WHERE undone = 'NotSent'")
        // Downloads everything, because the older version skipped the pending Trades. As the first time, so nothing counts as new.
        connection.execSQL("UPDATE account SET version = -1")
    }

    private suspend fun reverseTrades(connection: SQLiteConnection) {
        val changes = mutableMapOf<PrintingId, MutableList<Pair<Int, Boolean>>>()
        // A Trade took away only as many as there were, but its change has all that it gives.
        connection.prepare(
            """
            SELECT pending.language, pending.printing, COALESCE(-removed, change), pending.trade IS NOT NULL
            FROM pending LEFT JOIN trade_copies AS moved ON moved.trade = pending.trade AND NOT isUndo AND isGiven AND change < 0
                AND moved.language = pending.language AND moved.printing = pending.printing
            ORDER BY position
            """
        ).use {
            while (it.step()) {
                changes.getOrPut(PrintingId(it.getText(0), it.getText(1))) { mutableListOf() } += it.getInt(2) to it.getBoolean(3)
            }
        }
        for ((id, all) in changes.filterValues { all -> all.any { (_, isOfTrade) -> isOfTrade } }) {
            val owned = connection.prepare("SELECT quantity FROM owned WHERE language = ? AND printing = ?").use {
                it.bindText(1, id.language)
                it.bindText(2, id.id)
                if (it.step()) it.getInt(0) else 0
            }
            // Adding a quantity back is not enough, because a later change may have depended on it.
            val quantity = all.filter { (_, isOfTrade) -> !isOfTrade }
                .fold(owned - all.sumOf { (change) -> change }) { copies, (change) -> maxOf(0, copies + change) }
            connection.prepare("INSERT OR REPLACE INTO owned (language, printing, quantity) VALUES (?, ?, ?)").use {
                it.bindText(1, id.language)
                it.bindText(2, id.id)
                it.bindInt(3, quantity)
                it.step()
            }
        }
        connection.execSQL("DELETE FROM owned WHERE quantity <= 0")
    }
}

/** What they were for ended with [AcceptTrades], which still needs them. */
@DeleteColumn(tableName = "pending", columnName = "trade")
@DeleteColumn(tableName = "pending", columnName = "isUndo")
internal class ForgetTradeChanges : AutoMigrationSpec

/** The account that a phone already had gets its own value too. */
internal class AddSignIn : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL("UPDATE account SET signIn = lower(hex(randomblob(16)))")
    }
}

/** The versions before this one noted nothing, and only their data tells an update from a first install. */
internal class NoteOldVersion : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL("INSERT INTO seen_version (version, `row`) VALUES ('1.0', 0)")
    }
}

/**
 * Downloads everything again, because an older version left out what it could not read: 1.0.x the Trades that wait, and 1.1.0
 * what is on the way. As the first time, so nothing counts as new.
 */
internal class DownloadAgain : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL("UPDATE account SET version = -1")
        connection.execSQL("UPDATE friends SET version = 0")
    }
}

/** Until now every Trade waited for who did not record it. */
internal class TakeTurns : AutoMigrationSpec {
    override suspend fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL("UPDATE trades SET isTurn = NOT isMine")
    }
}

@Suppress("KotlinNoActualForExpect") // Room generates them.
expect object MazzoDatabaseConstructor : RoomDatabaseConstructor<MazzoDatabase> {
    override fun initialize(): MazzoDatabase
}

fun RoomDatabase.Builder<MazzoDatabase>.open(queryContext: CoroutineContext): MazzoDatabase =
    setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(queryContext).build()
