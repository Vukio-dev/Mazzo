package com.vukio.mazzo

/** In English in every language. */
enum class Format { Standard, Extra }

/** The Sections of One Piece, with the Copies that a finished Deck has in each. */
enum class Section(val size: Int) { Leader(1), Main(50) }

/** A Card in a Deck. It has no Copies there if the player just took the last one or if the search found it. */
data class DeckCard(
    val card: Card,
    val section: Section,
    val quantity: Int,
    /** Copies that the player owns, of any Printing. */
    val owned: Int,
    /** The names of the other Decks with this Card, if the player owns too few Copies for all of them together. */
    val alsoIn: List<String>,
    /** The original, or null for a Card without Printings. */
    val picture: CardPrinting?,
) {
    val missing = (quantity - owned).coerceAtLeast(0)
}

data class Deck(
    val id: String,
    val name: String,
    val format: Format,
    /** By number. */
    private val cards: List<DeckCard>,
) {
    /** Null until the player chooses one. */
    val leader = cards.find { it.section == Section.Leader && it.quantity > 0 }

    /** The [leader], and any other that the player just took out. */
    val leaderRows = cards.filter { it.section == Section.Leader }
    val main = cards.filter { it.section == Section.Main }

    val isEmpty = cards.all { it.quantity == 0 }

    /** Copies that the player lacks, Leader included. */
    val missing = cards.sumOf { it.missing }

    /** How far Main is from finished, such as `32/50`. */
    val counter = "${main.sumOf { it.quantity }}/${Section.Main.size}"
}

/** The screen of a Deck. */
data class OpenDeck(val id: String) : Screen
