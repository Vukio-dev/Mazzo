package com.vukio.mazzo

/** Who can give Cards for a Deck: a [Friend] or a [Member]. */
interface Giver {
    /** Mazzo's own id. */
    val player: String
    val name: String

    /** When what they have or offer was downloaded, in milliseconds since 1970. */
    val updated: Long
}

/** A member of the [communities] that they share with the player, by name, who is not a Friend. */
data class Member(
    override val player: String, override val name: String, override val updated: Long, val communities: List<String>,
) : Giver

/** How many [copies] of a Card a [member] offers in total. */
data class Offer(val member: Member, val copies: Int)

/**
 * Copies of a Card that a Deck counts on a [friend] for, who can be a member of a Community, and whether giving them
 * [leavesDeckShort], one of the Friend's own.
 */
data class AskedCopies(
    val giver: Giver,
    val copies: List<PrintingCopies>,
    val leavesDeckShort: Boolean,
    /** How asking the Friend for the Card stands, for whatever Deck, or null if it was not proposed. */
    val askingState: AskingState?,
    /** What is left to ask for, because no pending proposal has it. Of other Printings than those, which cannot be asked for twice. */
    val toPropose: List<PrintingCopies>,
) {
    val quantity = copies.sumOf { it.quantity }
}

/** How the proposed Trades where a Friend gives a Card stand. It is [Agreed] if any of them is. */
enum class AskingState { Proposed, Agreed, Declined }

/** Copies to propose a Trade for, where the [giver] gives them. */
data class TradeToPropose(val giver: Giver, val copies: List<PrintingCopies>)

/** Where the Copies of a Card that are neither owned nor on the way can come from. The rest is to buy. */
internal class Sources(
    val asked: List<AskedCopies> = emptyList(),
    /** Those who have more Copies than they are asked for. */
    val others: List<Friend> = emptyList(),
    /** The members who offer more Copies than they are asked for. */
    val offers: List<Offer> = emptyList(),
)

/** What there is to build Decks with, by the number of each Card. */
internal class Holdings(
    val owned: Map<String, Int>,
    val onTheWay: Map<String, List<PrintingCopies>>,
    val friends: List<GiverCards<Friend>>,
    val members: List<GiverCards<Member>>,
) {
    fun copiesOnTheWay(card: String) = onTheWay[card].orEmpty().sumOf { it.quantity }
}

internal class GiverCards<T : Giver>(
    val giver: T,
    /** Of a member, the most that can be of each Printing. */
    val copies: Map<String, List<PrintingCopies>>,
    /** How many Copies they can give without leaving any of their Decks short. Only of the Cards in one, and never of a member. */
    private val canGive: Map<String, Int>,
    /** How many Copies of each Card a member offers in total, or null for a Friend. */
    private val offered: Map<String, Int>?,
    /** Those with the player, the last one first. */
    private val trades: List<Trade>,
) {
    val player get() = giver.player

    fun quantity(card: String) = if (offered != null) offered[card] ?: 0 else copies[card].orEmpty().sumOf { it.quantity }

    /** As [quantity], and at least what a pending proposal has, which stays though a member stops offering it. */
    fun quantityOrProposed(card: String) = maxOf(quantity(card), proposed(card).sumOf { it.quantity })

    private fun pending(card: String) =
        trades.filter { trade -> trade.isProposed && trade.state == TradeState.Pending && trade.received.any { it.card.number == card } }

    private fun proposed(card: String) = pending(card).flatMap { it.received }.filter { it.card.number == card }

    /** As many as [quantity] Copies of the [card] to count on them for. */
    fun asked(card: String, quantity: Int): AskedCopies {
        val pending = pending(card)
        val proposed = proposed(card)
        val had = copies[card].orEmpty().associate { it.printing to it.quantity }
        // Of a member there may be more in a pending proposal than they still offer.
        val printings = had + proposed.groupBy { it.printing }
            .mapValues { (printing, all) -> maxOf(had[printing] ?: 0, all.sumOf { it.quantity }) }
        val withCard = trades.filter { trade -> trade.received.any { it.card.number == card } }
        val left = (quantity - proposed.sumOf { it.quantity }).coerceAtLeast(0)
        return AskedCopies(
            giver,
            takeCopies(quantity, printings),
            leavesDeckShort = canGive[card].let { it != null && quantity > it },
            askingState = when {
                pending.any { it.isAgreed } -> AskingState.Agreed
                pending.isNotEmpty() -> AskingState.Proposed
                // What was declined says nothing any more once a later Trade had the Card.
                withCard.firstOrNull()?.let { it.isProposed && it.state == TradeState.Declined } == true -> AskingState.Declined
                else -> null
            },
            toPropose = takeCopies(left, printings - proposed.map { it.printing }.toSet()),
        )
    }

    private fun takeCopies(quantity: Int, printings: Map<Printing, Int>) = take(quantity, printings).map { PrintingCopies(it.key, it.value) }
}

/**
 * The [copies] of a Card that a Deck lacks, how many each Friend has, by player, and who the player has [chosen], the first
 * one first.
 */
private class Need(val copies: Int, val available: Map<String, Int>, val chosen: List<String>) {
    private val covered = minOf(copies, available.values.sum())

    /** What each of the [chosen] ones gives, in their order. */
    val fromChosen = take(copies, chosen.associateWith { available[it] ?: 0 })

    /** Whether [players] have as many as all the Friends together would cover. */
    fun isCoveredBy(players: Set<String>) = players.sumOf { available[it] ?: 0 } >= covered
}

/**
 * The sources of the [missing] Copies, by the number of their Card. After the [choices] of the player, they ask
 * as few [friends] as possible for them all. The [members] cover only what is left after the Friends, and only once chosen.
 */
internal fun sources(
    missing: Map<String, Int>, friends: List<GiverCards<Friend>>, members: List<GiverCards<Member>>, choices: List<SavedDeckChoice>,
): Map<String, Sources> {
    val needs = missing.mapValues { (card, copies) ->
        val ofCard = choices.filter { it.card == card }
        val refused = ofCard.filter { it.isRefused }.map { it.friend }.toSet()
        val available = friends.filter { it.player !in refused }.associate { it.player to it.quantity(card) }.filterValues { it > 0 }
        Need(copies, available, ofCard.filter { it.place != null }.sortedBy { it.place }.map { it.friend })
    }
    val players = friends.map { it.player }
    val membersById = members.associateBy { it.player }
    val fewest = fewest(players, needs.values)
    // In the order of the friends, for those who have as many.
    val group = players.filter { it in fewest }
    return needs.mapValues { (card, need) ->
        // After the chosen ones, whoever has the most, so that no more of them than needed are asked for the same Card.
        val order = need.chosen + group.sortedByDescending { need.available[it] ?: 0 }
        val asked = take(need.copies, order.associateWith { need.available[it] ?: 0 })
        val chosenMembers = choices.filter { it.card == card && it.place != null && !it.isRefused }.sortedBy { it.place }
            .mapNotNull { membersById[it.friend] }
        val ofMembers = take(need.copies - asked.values.sum(), chosenMembers.associateWith { it.quantityOrProposed(card) })
        Sources(
            asked.map { (player, quantity) -> friends.first { it.player == player }.asked(card, quantity) } +
                ofMembers.map { (member, quantity) -> member.asked(card, quantity) },
            friends.filter { it.quantity(card) > (asked[it.player] ?: 0) }.map { it.giver },
            members.filter { it.quantity(card) > (ofMembers[it] ?: 0) }.map { Offer(it.giver, it.quantity(card)) },
        )
    }
}

/** With more Friends than these to choose from, trying every group would take too long. */
private const val MOST_TO_COMPARE = 12

/**
 * The smallest group of [players] that has the chosen ones and covers as much of the [needs] as all of them would. If several
 * tie, the first ones.
 */
private fun fewest(players: List<String>, needs: Collection<Need>): Set<String> {
    fun covers(group: Set<String>) = needs.all { it.isCoveredBy(group) }
    var pool = players.filter { player -> needs.any { player in it.available } }.toSet()
    val sure = needs.flatMap { it.fromChosen.keys }.toMutableSet()
    for (player in pool.sortedBy { player -> needs.sumOf { minOf(it.copies, it.available[player] ?: 0) } }) {
        if (player in sure) continue
        if (!covers(pool - player)) {
            sure += player
        } else if ((pool - sure).size > MOST_TO_COMPARE) {
            // shortcut: those with the least leave until few are left, which may miss the smallest group. Search better if
            // anyone has that many Friends.
            pool = pool - player
        }
    }
    val open = (pool - sure).toList()
    // Each number is a group: its bits say who is in it.
    return (0 until (1 shl open.size)).sortedBy { it.countOneBits() }.asSequence()
        .map { bits -> sure + open.filterIndexed { i, _ -> (bits shr i) and 1 == 1 } }
        .first(::covers)
}

/** As many as [copies] of those [available], in their order. Who gives none is left out. */
private fun <T> take(copies: Int, available: Map<T, Int>): Map<T, Int> {
    var rest = copies
    return available.mapValues { minOf(rest, it.value).also { taken -> rest -= taken } }.filterValues { it > 0 }
}
