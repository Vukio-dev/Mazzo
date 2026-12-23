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
    /** The Printings that can be added to the Collection, the original first. */
    val printings: List<Printing>,
    /** What is wrong with it in the Deck or, if it has no Copies there, what would be with one. */
    val problems: List<DeckProblem>,
) {
    val missing = (quantity - owned).coerceAtLeast(0)
}

data class Deck(
    val id: String,
    val name: String,
    val format: Format,
    /** By number. */
    private val cards: List<DeckCard>,
    /** What stops it from being Legal, except for what it still lacks. A banned pair counts once. */
    val problems: List<DeckProblem>,
    /** What rules about to start will add to [problems]. */
    val notices: List<Notice>,
    /** The text of a Leader with its own deck rule, which Mazzo does not check. */
    val leaderRule: String?,
) {
    /** Null until the player chooses one. */
    val leader = cards.find { it.section == Section.Leader && it.quantity > 0 }

    /** The [leader], and any other that the player just took out. */
    val leaderRows = cards.filter { it.section == Section.Leader }
    val main = cards.filter { it.section == Section.Main }

    val isEmpty = cards.all { it.quantity == 0 }

    /** Copies that the player lacks, Leader included. */
    val missing = cards.sumOf { it.missing }

    /** The Cards that the player lacks Copies of, the Leader first. */
    val toBuy = (leaderRows + main).filter { it.missing > 0 }

    /** What buying the Copies in [toBuy] costs with these [prices], by number, or null if none of its Cards has one. */
    fun buyTotal(prices: Map<String, Int?>): BuyTotal? {
        val costs = toBuy.mapNotNull { row -> prices[row.card.number]?.let { it * row.missing } }
        return if (costs.isEmpty()) null else BuyTotal(costs.sum(), toBuy.size - costs.size)
    }

    /** [toBuy] to send in any chat, with lines such as `2x Nico Robin (OP01-017)`. */
    val shoppingText get() = toBuy.joinToString("\n") { "${it.missing}x ${it.card.name} (${it.card.number})" }

    /** How far Main is from finished, such as `32/50`. */
    val counter = "${main.sumOf { it.quantity }}/${Section.Main.size}"
}

/** The [cents] of euro that a shopping list costs, without its Cards that have no price. */
data class BuyTotal(val cents: Int, val cardsWithoutPrice: Int)

/** The screen of a Deck. */
data class OpenDeck(val id: String) : Screen
