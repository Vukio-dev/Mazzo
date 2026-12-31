package com.vukio.mazzo

import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid
import kotlinx.serialization.Serializable

/** Recording or proposing a Trade with the Friend, or the member of a Community, with that [friend] id. It hides the bar. */
data class OpenTrade(val friend: String) : Screen

/** Copies of one Printing that move in a Trade. */
data class TradedCopies(
    val card: Card,
    val printing: Printing,
    val quantity: Int,
    /** How many of the [quantity] or more the giver's Collection had, as far as this phone knows. */
    val inCollection: Int,
    /** How many of them the version before had, or null if there is none to compare with. */
    val before: Int? = null,
    /** How many Copies of the Printing the player will have after a Trade that waits, or null if it says nothing. */
    val willHave: Int? = null,
    /** How many of the Printing are on the way to the player, only of one that they receive. */
    val onTheWay: Int = 0,
    /** How many the player has, only if they give more than that. */
    val onlyHas: Int? = null,
) {
    /** The receiver gets them all anyway. */
    val isShort = quantity > inCollection

    val isChanged get() = before != null && before != quantity
}

/** The pictures that fit of one side, and how many Copies are in those that do not. */
data class TradePictures(val shown: List<TradedCopies>, val left: Int)

/**
 * In [places] places: first what the player lacks, then what changed, then the rest. If they do not all fit, the last place is
 * for how many Copies are left.
 */
fun List<TradedCopies>.pictures(places: Int): TradePictures {
    val sorted = sortedBy { if (it.onlyHas != null) 0 else if (it.isChanged) 1 else 2 }
    if (size <= places) return TradePictures(sorted, 0)
    val shown = sorted.take(maxOf(places - 1, 0))
    return TradePictures(shown, sorted.drop(shown.size).sumOf { it.quantity })
}

/** What the player has and has on the way, by Printing. */
data class MyCopies(val owned: Map<PrintingId, Int>, val onTheWay: Map<PrintingId, Int>) {
    /** The [side] with what it means for the player, who gives the [given] Copies and receives the [received] ones. */
    fun mark(side: List<TradedCopies>, isGiven: Boolean, given: Map<PrintingId, Int>, received: Map<PrintingId, Int>) = side.map {
        if (it.quantity == 0) return@map it
        val printing = it.printing.identity
        val has = owned[printing] ?: 0
        it.copy(
            willHave = maxOf(has - (given[printing] ?: 0) + (received[printing] ?: 0), 0),
            onTheWay = if (isGiven) 0 else onTheWay[printing] ?: 0,
            onlyHas = has.takeIf { _ -> isGiven && has < it.quantity },
        )
    }
}

/** How many Printings the version that waits has new, with another quantity and taken out. */
data class TradeChanges(val new: Int, val otherQuantity: Int, val takenOut: Int)

/**
 * A Trade while the player fills it in, to propose it, to record it or to change it. Seen by the player, so they are who gives
 * what is [given].
 */
data class TradeDraft(
    /** Or a member of a Community, to whom the player can only propose. */
    val other: OtherPlayer,
    val isProposed: Boolean,
    val given: List<TradedCopies>,
    val received: List<TradedCopies>,
    /** How many Copies the Friend can give without leaving any of their Decks short, by number. Only of the Cards in one. */
    private val canGive: Map<String, Int>,
    /** How many Copies of each Card a member offers in total, by number, or null for a Friend. */
    private val offered: Map<String, Int>?,
    /** The Trade that it changes, or null if it is another one. */
    val changing: Trade? = null,
) {
    /** Whether leaving it loses something: cards were chosen, or those of the one that it changes are not the same. */
    val isWorthAsking = quantities(given, received) != changing?.quantities().orEmpty()

    /** A change has to have something different. */
    val canBeSent =
        given.size + received.size > 0 && given.all { allows(it, isGiven = true) } && received.all { allows(it, isGiven = false) } &&
            quantities(given, received) != changing?.quantities()

    /**
     * How many of the Printing of these [copies] a proposal can have: those that their giver has, or the Friend had left. The
     * Printings of a Card share what a member offers of it.
     */
    fun most(copies: TradedCopies, isGiven: Boolean): Int {
        val canBeAsked = if (isGiven || offered == null) copies.inCollection else {
            val ofOthers = received.filter { it.card == copies.card && it.printing != copies.printing }.sumOf { it.quantity }
            minOf(copies.inCollection, (offered[copies.card.number] ?: 0) - ofOthers)
        }
        return maxOf(canBeAsked, copies.before ?: 0)
    }

    /** Whether there can be as many of these [copies]. */
    fun allows(copies: TradedCopies, isGiven: Boolean) = !isProposed || copies.quantity <= most(copies, isGiven)

    /** Whether there can be one more of these [copies]. */
    fun canAdd(copies: TradedCopies, isGiven: Boolean) = allows(copies.copy(quantity = copies.quantity + 1), isGiven)

    /** Whether the player knows that the giver has fewer of these [copies]. Of a member, they only know what they offer. */
    fun isShort(copies: TradedCopies, isGiven: Boolean) =
        if (isGiven || offered == null) copies.isShort else !allows(copies, isGiven)

    /** Whether a member offers what the player receives, and so nobody knows how many Copies they have. */
    val isWithMember = offered != null

    /** Whether the Friend uses in a Deck some of the [copies] asked for, counted with the other Printings of their Card. */
    fun leavesDeckShort(copies: TradedCopies): Boolean {
        val most = canGive[copies.card.number] ?: return false
        return isProposed && copies.quantity > 0 && received.filter { it.card == copies.card }.sumOf { it.quantity } > most
    }
}

/** A Trade in the history, as the player sees it. */
data class Trade(
    val id: String,
    /** The id of the Friend, who may not be one any more, or of a member of a Community. */
    val friend: String,
    val friendName: String,
    /** The names of the Communities that the two share now, if they are not Friends. */
    val communities: List<String>,
    /** When it was recorded, or when a proposed one was accepted or, until then, proposed. In milliseconds since 1970. */
    val date: Long,
    /** Whether the player recorded or proposed it, and not the Friend. */
    val isMine: Boolean,
    /** Whether it was proposed before it happened, and not recorded afterwards. */
    val isProposed: Boolean,
    /** Which version of its Copies this is. An answer to another one does nothing. */
    val version: Int,
    /** Whether it is the player's turn while it is pending. Afterwards, whether they accepted or declined it. */
    val isTurn: Boolean,
    /** Whether whoever has the turn said that it suits them, and the cards are still to be handed over. Only while it is pending. */
    val isAgreed: Boolean,
    /** Whether the Friend cannot answer, because their version of Mazzo cannot. */
    val friendHasToUpdate: Boolean,
    /** Until then the Friend knows nothing of it and the player can delete it. */
    val isSent: Boolean,
    val state: TradeState,
    val given: List<TradedCopies>,
    val received: List<TradedCopies>,
    /** The Printings of the version before that are not there any more, with none of them. Only while it is pending. */
    val noLongerGiven: List<TradedCopies>,
    val noLongerReceived: List<TradedCopies>,
    /** Null unless someone asked to undo it, or undid it. */
    val undo: Undo?,
    /** Whether the player can ask to undo it. Only with a Friend or a member, and not while a request waits or once undone. */
    val canBeUndone: Boolean,
) {
    val changes
        get() = (given + received).filter { it.isChanged }.let { changed ->
            TradeChanges(changed.count { it.before == 0 }, changed.count { it.before != 0 }, noLongerGiven.size + noLongerReceived.size)
        }

    /** Whether it is the player who has to accept, change or decline it. */
    val waitsForPlayer = state == TradeState.Pending && isTurn

    /** Whether it waits for an answer of either of the two, also to undo it. */
    val isPending = state == TradeState.Pending || undo == Undo.AskedByPlayer || undo == Undo.AskedByFriend

    /** Where it goes among those that wait, or null if it does not. */
    val pendingGroup = when {
        !isPending -> null
        isAgreed -> PendingGroup.Agreed
        waitsForPlayer || undo == Undo.AskedByFriend -> PendingGroup.PlayersTurn
        else -> PendingGroup.FriendsTurn
    }

    fun allows(action: TradeAction) = isSent && when (action) {
        TradeAction.Accept, TradeAction.Decline -> waitsForPlayer
        // The cards of a recorded one have changed hands.
        TradeAction.Agree -> waitsForPlayer && isProposed && !isAgreed
        TradeAction.Cancel -> state == TradeState.Pending && !isTurn
        TradeAction.Delete -> state == TradeState.Declined
        TradeAction.AskUndo -> canBeUndone
        TradeAction.WithdrawUndo -> undo == Undo.AskedByPlayer
        TradeAction.AcceptUndo, TradeAction.DeclineUndo -> undo == Undo.AskedByFriend
        TradeAction.DeleteUndone -> undo == Undo.ByPlayer || undo == Undo.ByFriend
    }

    /** How many Copies of each Printing it has, by whether the player gives it. */
    internal fun quantities() = quantities(given, received)

    /** Whether this and the [other] may be a single Trade that both players recorded or proposed, as of [now]. */
    fun mayBeTheSameAs(other: Trade, now: Long): Boolean =
        id != other.id && friend == other.friend && state != TradeState.Declined && undo != Undo.ByPlayer && undo != Undo.ByFriend &&
            (dateAsOf(now) - other.dateAsOf(now)).milliseconds.absoluteValue < 3.days &&
            (given.sharesPrintingWith(other.given) || received.sharesPrintingWith(other.received))

    /** A proposed one takes the date of the day when it is accepted, however old it is. */
    private fun dateAsOf(now: Long) = if (isProposed && state == TradeState.Pending) now else date

    private fun List<TradedCopies>.sharesPrintingWith(other: List<TradedCopies>) =
        any { copies -> other.any { it.printing.identity == copies.printing.identity } }
}

private fun quantities(given: List<TradedCopies>, received: List<TradedCopies>): Map<Pair<Boolean, PrintingId>, Int> =
    (given.map { true to it } + received.map { false to it }).associate { (isGiven, it) -> (isGiven to it.printing.identity) to it.quantity }

/** The parts of the Trades that wait for an answer, in the order in which they show. In [Agreed] it can be the turn of either player. */
enum class PendingGroup { PlayersTurn, Agreed, FriendsTurn }

/** What the player can do with a Trade that both have, which needs a connection. To [Agree] is to say "Sounds good". */
enum class TradeAction {
    Accept, Agree, Decline, Cancel, Delete, AskUndo, WithdrawUndo, AcceptUndo, DeclineUndo, DeleteUndone;

    /** Whether the player has to know first what [Mazzo.checkTrade] finds. */
    val needsCheck get() = this == Accept || this == Agree
}

/**
 * Only an [Accepted] Trade has changed the Collections, and it stays so when undone. A [Declined] one is only of who did not
 * decline it.
 */
enum class TradeState { Pending, Accepted, Declined }

/**
 * How a [TradeAction] went. With [Changed] the Trade was not as the player saw it any more, so it did nothing. [Cancelled] is
 * that the one to accept is gone.
 */
enum class AnswerResult { Done, Changed, Cancelled, Failed }

/** What [Mazzo.checkTrade] found. The [problems] are only there if it is [AnswerResult.Done], and stop the player from nothing. */
data class TradeCheck(val result: AnswerResult, val problems: List<CopiesProblem> = emptyList())

/** What is wrong by now with some [copies] in a Trade, which the player gives if [isGiven]. */
data class CopiesProblem(
    val copies: TradedCopies,
    val isGiven: Boolean,
    /** Whether the giver has fewer. */
    val lacksCopies: Boolean,
    /** Whether the giver keeps them now, and did not when this version was written. */
    val isKept: Boolean,
)

/**
 * How the undo of an accepted Trade is, which keeps counting until it is [ByPlayer] or [ByFriend], whoever of them asked for
 * it. With [Declined] the Friend declined what the player asked. With [Ended] the two stopped being Friends, or sharing a
 * Community, after accepting the Trade, and only being Friends again lets them undo it.
 */
enum class Undo { AskedByPlayer, AskedByFriend, Declined, Ended, ByPlayer, ByFriend }

/** How sending a proposal, or a change of a Trade, went. The server says all but [Failed], which is when it did not answer. */
@Serializable
enum class ProposeResult {
    Done,

    /** They are not Friends any more, nor share a Community. */
    NotRelated,

    /** 5 proposals of the player to the same one are pending. */
    TooMany,

    /** Another pending one already asks for one of the same Printings. */
    AlreadyAsked,

    /** The Friend lacks some of the Copies asked for or keeps them, or a member does not offer them. */
    Unavailable,

    /** The Trade to change is not as the player saw it any more. */
    Changed,
    Failed,
}

/** The first of [tradesToPropose] to fill in, with the rest after it, or null without any. */
internal fun entriesOf(tradesToPropose: List<TradeToPropose>): TradeEntries? = tradesToPropose.firstOrNull()?.let { (giver, copies) ->
    val quantities = copies.associate { (false to it.printing.identity) to it.quantity }
    TradeEntries(giver.player, isProposed = true, quantities, next = tradesToPropose.drop(1))
}

/** What the player has put in a Trade so far: how many Copies of each Printing, by whether they give it. */
internal data class TradeEntries(
    val friend: String,
    val isProposed: Boolean,
    val quantities: Map<Pair<Boolean, PrintingId>, Int> = emptyMap(),
    /** Another one after each change, so that only the same proposal counts as a retry of one that may have arrived. */
    val id: String = Uuid.random().toString(),
    /** The Trade that they change, as the player saw it, or null if it is another one. */
    val changing: Trade? = null,
    /** What to propose to others once this is sent. */
    val next: List<TradeToPropose> = emptyList(),
) {
    fun change(isGiven: Boolean, printing: Printing, change: Int): TradeEntries {
        val key = isGiven to printing.identity
        val quantity = (quantities[key] ?: 0) + change
        return copy(quantities = if (quantity > 0) quantities + (key to quantity) else quantities - key, id = Uuid.random().toString())
    }

    fun of(isGiven: Boolean) = quantities.filterKeys { it.first == isGiven }.mapKeys { it.key.second }

    /** What the version to change has, or null if there is none. */
    fun before(isGiven: Boolean) = changing?.quantities()?.filterKeys { it.first == isGiven }?.mapKeys { it.key.second }

    fun toNewTrade(now: Long) = NewTrade(id, friend, now, copies())

    fun copies() = quantities.map { (key, quantity) -> NewTradeCopies(key.first, key.second.language, key.second.id, quantity) }
}

/** A Trade recorded or proposed on this phone as it travels to the server. */
@Serializable
data class NewTrade(val id: String, val friend: String, val date: Long, val copies: List<NewTradeCopies>)

@Serializable
data class NewTradeCopies(val isGiven: Boolean, val language: String, val printing: String, val quantity: Int)

/** A Trade as the server has it, seen by the player who downloads it. */
@Serializable
data class DownloadedTrade(
    val id: String,
    val friend: String,
    val friendName: String,
    val isMine: Boolean,
    val state: TradeState,
    val undo: Undo?,
    val date: Long,
    val copies: List<DownloadedTradeCopies>,
    val isProposed: Boolean,
    val isTurn: Boolean,
    val isAgreed: Boolean,
    val version: Int,
    /** The Copies of the version before, or none. */
    val previous: List<NewTradeCopies>,
)

/** A Printing in a Trade with something wrong by now, as [CopiesProblem] says. */
@Serializable
data class DownloadedProblem(
    val isGiven: Boolean, val language: String, val printing: String, val lacksCopies: Boolean, val isKept: Boolean,
)

/** The giver only had as many as [removed], which is null until the Trade is accepted. */
@Serializable
data class DownloadedTradeCopies(
    val isGiven: Boolean, val language: String, val printing: String, val quantity: Int, val removed: Int?,
)
