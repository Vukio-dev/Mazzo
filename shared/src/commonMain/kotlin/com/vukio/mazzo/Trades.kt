package com.vukio.mazzo

import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.serialization.Serializable

/** Recording a Trade with the Friend with that [friend] id. It hides the bar. */
data class OpenTrade(val friend: String) : Screen

/** Copies of one Printing that move in a Trade. */
data class TradedCopies(
    val card: Card,
    val printing: Printing,
    val quantity: Int,
    /** How many of the [quantity] or more the giver's Collection had, as far as this phone knows. */
    val inCollection: Int,
) {
    /** The receiver gets them all anyway. */
    val isShort = quantity > inCollection
}

/** A Trade while the player fills it in. Seen by the player, so they are who gives what is [given]. */
data class TradeDraft(val friend: Friend, val given: List<TradedCopies>, val received: List<TradedCopies>) {
    val canBeRecorded = given.isNotEmpty() || received.isNotEmpty()
}

/** A Trade in the history, as the player sees it. */
data class Trade(
    val id: String,
    /** The id of the Friend, who may not be one any more. */
    val friend: String,
    val friendName: String,
    /** When it was recorded, in milliseconds since 1970. */
    val date: Long,
    /** Whether the player recorded it, and not the Friend. */
    val isMine: Boolean,
    /** Until then the Friend knows nothing of it and the player can delete it. */
    val isSent: Boolean,
    val state: TradeState,
    val given: List<TradedCopies>,
    val received: List<TradedCopies>,
    /** Null unless someone asked to undo it, or undid it. */
    val undo: Undo?,
    /** Whether the player can ask to undo it. Only with a Friend, and not while a request waits or once undone. */
    val canBeUndone: Boolean,
) {
    /** Whether it is the player who has to accept or decline it. */
    val waitsForPlayer = state == TradeState.Pending && !isMine

    /** Whether it waits for an answer of either of the two, also to undo it. */
    val isPending = state == TradeState.Pending || undo == Undo.AskedByPlayer || undo == Undo.AskedByFriend

    fun allows(action: TradeAction) = isSent && when (action) {
        TradeAction.Accept, TradeAction.Decline -> waitsForPlayer
        TradeAction.Cancel -> state == TradeState.Pending && isMine
        TradeAction.Delete -> state == TradeState.Declined
        TradeAction.AskUndo -> canBeUndone
        TradeAction.WithdrawUndo -> undo == Undo.AskedByPlayer
        TradeAction.AcceptUndo, TradeAction.DeclineUndo -> undo == Undo.AskedByFriend
        TradeAction.DeleteUndone -> undo == Undo.ByPlayer || undo == Undo.ByFriend
    }

    /** Whether this and the [other] may be a single Trade that was recorded twice. */
    fun mayBeTheSameAs(other: Trade): Boolean =
        id != other.id && friend == other.friend && state != TradeState.Declined && undo != Undo.ByPlayer && undo != Undo.ByFriend &&
            (date - other.date).milliseconds.absoluteValue < 3.days &&
            (given.sharesPrintingWith(other.given) || received.sharesPrintingWith(other.received))

    private fun List<TradedCopies>.sharesPrintingWith(other: List<TradedCopies>) =
        any { copies -> other.any { it.printing.identity == copies.printing.identity } }
}

/** What the player can do with a Trade that both have, which needs a connection. */
enum class TradeAction { Accept, Decline, Cancel, Delete, AskUndo, WithdrawUndo, AcceptUndo, DeclineUndo, DeleteUndone }

/** Only an [Accepted] Trade has changed the Collections, and it stays so when undone. A [Declined] one is only its recorder's. */
enum class TradeState { Pending, Accepted, Declined }

/** How a [TradeAction] went. With [Changed] the Trade was not as the player saw it any more, so it did nothing. */
enum class AnswerResult { Done, Changed, Failed }

/**
 * How the undo of an accepted Trade is, which keeps counting until it is [ByPlayer] or [ByFriend], whoever of them asked for
 * it. With [Declined] the Friend declined what the player asked.
 */
enum class Undo { AskedByPlayer, AskedByFriend, Declined, ByPlayer, ByFriend }

/** What the player has put in a Trade so far: how many Copies of each Printing, by whether they give it. */
internal data class TradeEntries(val friend: String, val quantities: Map<Pair<Boolean, PrintingId>, Int> = emptyMap()) {
    fun change(isGiven: Boolean, printing: Printing, change: Int): TradeEntries {
        val key = isGiven to printing.identity
        val quantity = (quantities[key] ?: 0) + change
        return copy(quantities = if (quantity > 0) quantities + (key to quantity) else quantities - key)
    }

    fun of(isGiven: Boolean) = quantities.filterKeys { it.first == isGiven }.mapKeys { it.key.second }
}

/** A Trade recorded on this phone as it travels to the server. */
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
)

/** The giver only had as many as [removed], which is null until the Trade is accepted. */
@Serializable
data class DownloadedTradeCopies(
    val isGiven: Boolean, val language: String, val printing: String, val quantity: Int, val removed: Int?,
)
