package com.vukio.mazzo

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
    val given: List<TradedCopies>,
    val received: List<TradedCopies>,
    /** Null unless someone undid it. */
    val undone: Undone?,
    /** Only by a Friend, and once. */
    val canBeUndone: Boolean,
    /** The id of the Trade of the Friend that it may be the same as, or null. It is not applied until the player says. */
    val heldBy: String?,
)

/** A Trade of the player and the one of their Friend that may be the same. */
data class PossibleDuplicate(val mine: Trade, val other: Trade)

/** Who undid a Trade. With [NotSent] it was the player, and the Friend knows nothing of it yet. */
enum class Undone { NotSent, ByPlayer, ByFriend }

/** What the player has put in a Trade so far: how many Copies of each Printing, by whether they give it. */
internal data class TradeEntries(val friend: String, val quantities: Map<Pair<Boolean, PrintingId>, Int> = emptyMap()) {
    fun change(isGiven: Boolean, printing: Printing, change: Int): TradeEntries {
        val key = isGiven to printing.identity
        val quantity = (quantities[key] ?: 0) + change
        return copy(quantities = if (quantity > 0) quantities + (key to quantity) else quantities - key)
    }

    fun of(isGiven: Boolean) = quantities.filterKeys { it.first == isGiven }.mapKeys { it.key.second }
}

/** A Trade recorded on this phone as it travels to the server. What it moves travels among the changes, in their order. */
@Serializable
data class NewTrade(
    val id: String,
    val friend: String,
    val date: Long,
    /** The ids of the Trades of the Friend that the player said are not this one. */
    val toldApart: List<String>,
)

/** A [trade] that the server did not apply, because it may be the same as the [other], which the Friend recorded. */
@Serializable
data class HeldTrade(val trade: String, val other: String)

/** A Trade as the server applied it, seen by the player who downloads it. */
@Serializable
data class DownloadedTrade(
    val id: String,
    val friend: String,
    val friendName: String,
    val isMine: Boolean,
    /** Null if nobody undid it. */
    val isUndoneByMe: Boolean?,
    val date: Long,
    val copies: List<DownloadedTradeCopies>,
)

/** The giver only had as many as [removed]. */
@Serializable
data class DownloadedTradeCopies(
    val isGiven: Boolean, val language: String, val printing: String, val quantity: Int, val removed: Int,
)
