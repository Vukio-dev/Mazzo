package com.vukio.mazzo

/** Copies of a Card that a Deck counts on a [friend] for, and whether giving them [leavesDeckShort], one of the Friend's own. */
data class AskedCopies(val friend: Friend, val copies: List<PrintingCopies>, val leavesDeckShort: Boolean = false) {
    val quantity = copies.sumOf { it.quantity }
}

/** Where the Copies of a Card that the player lacks for a Deck can come from. The rest is to buy. */
internal class Sources(
    val asked: List<AskedCopies> = emptyList(),
    /** Those who have more Copies than they are asked for. */
    val others: List<Friend> = emptyList(),
)

/** What there is to build Decks with, by the number of each Card. */
internal class Holdings(val owned: Map<String, Int>, val friends: List<FriendCards>)

internal class FriendCards(
    val friend: Friend,
    val copies: Map<String, List<PrintingCopies>>,
    /** How many Copies they can give without leaving any of their Decks short. Only of the Cards in one. */
    val canGive: Map<String, Int>,
) {
    val player get() = friend.player

    fun quantity(card: String) = copies[card].orEmpty().sumOf { it.quantity }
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
 * as few [friends] as possible for them all.
 */
internal fun sources(missing: Map<String, Int>, friends: List<FriendCards>, choices: List<SavedDeckChoice>): Map<String, Sources> {
    val needs = missing.mapValues { (card, copies) ->
        val ofCard = choices.filter { it.card == card }
        val refused = ofCard.filter { it.isRefused }.map { it.friend }.toSet()
        val available = friends.filter { it.player !in refused }.associate { it.player to it.quantity(card) }.filterValues { it > 0 }
        Need(copies, available, ofCard.filter { it.place != null }.sortedBy { it.place }.map { it.friend })
    }
    val players = friends.map { it.player }
    val fewest = fewest(players, needs.values)
    // In the order of the friends, for those who have as many.
    val group = players.filter { it in fewest }
    return needs.mapValues { (card, need) ->
        // After the chosen ones, whoever has the most, so that no more of them than needed are asked for the same Card.
        val order = need.chosen + group.sortedByDescending { need.available[it] ?: 0 }
        val asked = take(need.copies, order.associateWith { need.available[it] ?: 0 })
        Sources(
            asked.map { (player, quantity) ->
                val friend = friends.first { it.player == player }
                val printings = friend.copies.getValue(card).associate { it.printing to it.quantity }
                AskedCopies(
                    friend.friend,
                    take(quantity, printings).map { PrintingCopies(it.key, it.value) },
                    leavesDeckShort = friend.canGive[card].let { it != null && quantity > it },
                )
            },
            friends.filter { it.quantity(card) > (asked[it.player] ?: 0) }.map { it.friend },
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
