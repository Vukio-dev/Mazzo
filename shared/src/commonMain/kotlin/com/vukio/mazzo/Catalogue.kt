package com.vukio.mazzo

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Card(
    val number: String,
    val name: String,
    /** Null for a Card that a Deck may contain without limit. */
    @SerialName("copyLimit") val playset: Int?,
)

@Serializable
data class Printing(
    val language: String,
    val id: String,
    @SerialName("card") val cardNumber: String,
    /** What it was sold in. */
    val product: String,
    val rarity: String,
    /** No longer in the official card list. */
    @SerialName("retired") val isRetired: Boolean,
)

/** A Printing together with its Card. */
data class CardPrinting(val card: Card, val printing: Printing)

/** A Card of the Collection, with how many of its Printings and how many Copies the player owns. */
data class OwnedCard(val card: Card, val printings: Int, val copies: Int) {
    /** Against the Playset, such as `3/4`, or alone if the Card has none. */
    val total = if (card.playset == null) "$copies" else "$copies/${card.playset}"
}

@Serializable
class Catalogue(private val cards: List<Card>, private val printings: List<Printing>) {
    private val cardPrintings by lazy {
        val cardsByNumber = cards.associateBy { it.number }
        printings.map { CardPrinting(cardsByNumber.getValue(it.cardNumber), it) }
    }

    private val searchKeys by lazy { cards.associate { it.number to SearchKeys(it) } }

    /** Every word of [query] has to match the Card's name, Set or number. */
    fun search(query: String): List<CardPrinting> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        return cardPrintings.filter { (card, printing) ->
            !printing.isRetired && words.all(searchKeys.getValue(card.number)::match)
        }
    }

    /** One row per Card, by number. */
    fun ownedCards(owned: List<OwnedPrinting>): List<OwnedCard> {
        val quantities = owned.associate { (it.language to it.printing) to it.quantity }
        // shortcut: a Printing that the Catalogue lacks is kept but not shown, until the Catalogue updates on the phone.
        return cardPrintings
            .filter { (_, printing) -> (printing.language to printing.id) in quantities }
            .groupBy({ it.card }, { (_, printing) -> quantities.getValue(printing.language to printing.id) })
            .map { (card, copies) -> OwnedCard(card, printings = copies.size, copies = copies.sum()) }
            .sortedBy { it.card.number }
    }
}

private val json = Json { ignoreUnknownKeys = true }

fun parseCatalogue(text: String): Catalogue = json.decodeFromString(text)

/** What a player may type to find a Card. `OP01-016` is found by `op`, `op01`, `op1`, `016`, `16`, `op01016` and `op1016`. */
private class SearchKeys(card: Card) {
    // `T-Bone` is found by `bone` and by `tbone`.
    private val nameWords = words(card.name) + words(card.name.replace("-", ""))
    private val numberParts = card.number.lowercase().split("-").let { (set, position) ->
        setOf(set.trimEnd { it.isDigit() }, withoutPadding(set), withoutPadding(position), withoutPadding(set + position))
    }

    fun match(word: String) = withoutPadding(word) in numberParts || nameWords.any { it.startsWith(word) }
}

/** What separates a Set's letters from its digits in `OP-01` and, when the position follows, in `OP 01 016`. */
private val gapInSet = Regex("(?<=[a-z])(-(?=[0-9])|[ -]+(?=[0-9]+[ -]+[0-9]))")
private val apostrophe = Regex("['’]")
private val padding = Regex("(?<![0-9])0+(?=[0-9])")

/** Lowercase words, with no accents. A Set is one word, however it is written. */
private fun words(text: String) =
    text.lowercase().replace(apostrophe, "").replace('è', 'e').replace('é', 'e').replace(gapInSet, "")
        .map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
        .split(' ').filter { it.isNotEmpty() }

private fun withoutPadding(text: String) = text.replace(padding, "")
