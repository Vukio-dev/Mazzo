package com.vukio.mazzo

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Who published the Tournament Decks, to give credit with a [link]. */
@Serializable
data class TournamentSource(val name: String, val link: String)

/** The list that someone played in an [event]. */
@Serializable
data class TournamentDeck(
    /** By number, like the [cards]. */
    val leader: String,
    /** The Copies of each Card in Main. */
    val cards: Map<String, Int>,
    val event: String,
    /** As the source writes it, such as `1st`. */
    val placing: String,
    /** The day of the [event], such as `2026-12-20`, which sorts as text. */
    val date: String,
) {
    val time = dayTime(date)

    /** What a Deck of the player with these Cards is on the phone. */
    internal fun toSave(id: String, name: String) = SavedDeckWithCards(
        SavedDeck(id, name),
        cards.map { (number, copies) -> SavedDeckCard(id, Section.Main, number, copies) } + SavedDeckCard(id, Section.Leader, leader, 1),
        choices = emptyList(),
    )
}

/** What the daily job publishes. Without a source, there is no file yet. */
@Serializable
internal data class TournamentFile(val source: TournamentSource?, val decks: List<TournamentDeck>) {
    constructor() : this(null, emptyList())
}

private val json = Json { ignoreUnknownKeys = true }

internal fun parseTournamentDecks(text: String): TournamentFile = json.decodeFromString(text)

/** How close the player is to a [deck]. */
data class TournamentResult(
    val deck: TournamentDeck,
    val leader: Card,
    /** That of the [leader], if it has one. */
    val picture: CardPrinting?,
    /** Copies that the player lacks and are on the way. */
    val onTheWay: Int,
    /** Copies that the player lacks, not on the way, and their Friends have. */
    val fromFriends: Int,
    /** Copies that neither the player nor their Friends have, and are not on the way. */
    val toBuy: Int,
    /** That of the Copies [toBuy], or null if none of their Cards has a price. */
    val cost: BuyTotal?,
) {
    val lacking = onTheWay + fromFriends + toBuy

    /** Whether some Card to buy has no price, so that [cost] is less than what it takes. */
    internal val lacksPrices = toBuy > 0 && cost?.cardsWithoutPrice != 0

    /** What orders by [cost]. Those with an unknown one go last. */
    internal val centsToFinish = if (toBuy == 0) 0 else cost?.cents ?: Int.MAX_VALUE
}

/** What makes a Tournament Deck go first. The ties of each one go on with the others, and end with the most recent. */
enum class TournamentOrder(internal val comparator: Comparator<TournamentResult>) {
    FewestLacking(
        compareBy<TournamentResult>({ it.lacking }, { it.toBuy }, { it.centsToFinish }).thenByDescending { it.deck.date },
    ),
    Cheapest(
        compareBy<TournamentResult>(
            { it.lacksPrices }, { it.centsToFinish }, { it.cost?.cardsWithoutPrice ?: 0 }, { it.lacking }, { it.toBuy },
        )
            .thenByDescending { it.deck.date },
    ),
}

/** Which Tournament Decks to show and in what order. */
data class TournamentBrowsing(
    /** Those of the Leader. Without any, every Leader is there. */
    val colours: Set<String> = emptySet(),
    /** Null until the player chooses one. */
    val order: TournamentOrder? = null,
)

/** Lacking more Copies than these, no Deck is close. */
private const val MOST_TO_BE_CLOSE = 25

/** What the screen of Tournament Decks shows. */
sealed interface TournamentDecks {
    data object Loading : TournamentDecks

    /** There is no connection, or no file that can be read. */
    data object Unreachable : TournamentDecks

    /** There is no list, or none is Legal today. */
    data object None : TournamentDecks

    /** The lists of each of the [leaders], in the same [order] in both. No Leader is there if none has the chosen colours. */
    data class Ready(
        val source: TournamentSource,
        val leaders: List<List<TournamentResult>>,
        val order: TournamentOrder,
        /** In cents of euro and by number. Empty if they could not be downloaded, and then no list has a cost. */
        val prices: Map<String, Int>,
        val isCollectionEmpty: Boolean,
    ) : TournamentDecks {
        /** Whether not even the one lacking the fewest is close. */
        val isFar = leaders.isNotEmpty() && leaders.flatten().minOf { it.lacking } > MOST_TO_BE_CLOSE
    }
}

/** The screen with the Tournament Decks that the player is closest to. */
data object OpenTournamentDecks : Screen

/** The screen with the whole list of a [deck] from [source], and what it costs with these [prices]. */
data class OpenTournamentDeck(val deck: TournamentDeck, val source: TournamentSource, val prices: Map<String, Int>) : Screen
