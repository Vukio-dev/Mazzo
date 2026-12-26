package com.vukio.mazzo

import kotlin.time.Instant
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
    /** The [date] in milliseconds since 1970, at noon so that it is the same day almost everywhere. */
    val time = Instant.parse("${date}T12:00:00Z").toEpochMilliseconds()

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
    /** Copies that the player lacks and their Friends have. */
    val fromFriends: Int,
    /** Copies that neither the player nor their Friends have. */
    val toBuy: Int,
) {
    val lacking = fromFriends + toBuy
}

/** Lacking more Copies than these, no Deck is close. */
private const val MOST_TO_BE_CLOSE = 25

/** What the screen of Tournament Decks shows. */
sealed interface TournamentDecks {
    data object Loading : TournamentDecks

    /** There is no connection, or no file that can be read. */
    data object Unreachable : TournamentDecks

    /** There is no list, or none is Legal today. */
    data object None : TournamentDecks

    /** The lists of each of the [leaders], the closest first in both. */
    data class Ready(val source: TournamentSource, val leaders: List<List<TournamentResult>>) : TournamentDecks {
        /** Whether not even the best one is close. */
        val isFar = leaders.first().first().lacking > MOST_TO_BE_CLOSE
    }
}

/** The screen with the Tournament Decks that the player is closest to. */
data object OpenTournamentDecks : Screen

/** The screen with the whole list of a [deck] from [source]. */
data class OpenTournamentDeck(val deck: TournamentDeck, val source: TournamentSource) : Screen
