package com.vukio.mazzo

import kotlinx.serialization.Serializable

/** What the official list of products says of one. */
@Serializable
data class Product(
    /** What its name has in brackets, such as `OP-01`. */
    val code: String,
    /** As the list writes it, or empty in a file from before it had it. */
    val name: String = "",
    /** The day that it came out, such as `2022-12-02`, which sorts as text. */
    val released: String,
    /** Where its picture is on the internet, or null if the list has none. */
    val picture: String?,
)

/** `Romance Dawn` where the list writes `BOOSTER PACK -ROMANCE DAWN- [OP-01]`. */
internal val Product.setName get(): String {
    // `STARTER DECK ONE PIECE FILM edition【ST-05】` has neither dashes nor the usual brackets.
    val title = namedProduct.matchEntire(name)?.groupValues?.get(1)
        ?: name.substringBefore('【').substringBefore('[').removePrefix("STARTER DECK ").trim()
    return calmed(title)
}

private val inBrackets = Regex("\\[([^\\[\\]]+)]$")

/** `OP-01` in `BOOSTER PACK -ROMANCE DAWN- [OP-01]`, or null for what is not sold by that name, such as promotion cards. */
internal fun productCode(product: String) = inBrackets.find(product)?.groupValues?.get(1)

private fun isA(kind: String, product: String) =
    productCode(product) != null && product.substringBefore(" -").contains(kind, ignoreCase = true)

internal val Printing.isInBooster get() = isA("BOOSTER", product)

/** Ultra decks are starter decks too. */
internal val Printing.isInStarterDeck get() = isA("DECK", product)

/** Whether a booster brings it as any other card, and not as one of its special versions, which are hard to get. */
internal val Printing.isOrdinary
    get() = id.substringAfter("_", "").let { it.isEmpty() || it.startsWith("r") } && rarity != "Special" && rarity != "TreasureRare"

/** A Card left to buy, in the [printing] that a product brings. */
data class ProductCard(val row: DeckCard, val printing: Printing)

/** A booster or a starter deck with some of the Cards left to buy for a Deck. */
data class ProductToBuy(
    /** As the source writes it. */
    private val product: String,
    /** Its day, such as `2022-12-02`, or null if it is not known. */
    val released: String?,
    /** Where its picture is on the internet, or null if it has none. */
    val picture: String?,
    val cards: List<ProductCard>,
) {
    val code = productCode(product).orEmpty()
    val name = productName(product).removeSuffix(" [$code]")
    val isStarterDeck = isA("DECK", product)

    /** How many are left to buy of its [cards]. Never how many it brings, which nobody can tell. */
    val copies = cards.sumOf { it.row.toBuy }

    /** How many of its [cards] are Super Rare or rarer. */
    val rareCards = cards.count { it.printing.rarity == "SuperRare" || it.printing.rarity == "SecretRare" }

    /** What all the Copies left to buy of its [cards] cost one by one. */
    fun cost(prices: Map<String, Int?>) = buyTotal(cards.associate { it.row.card.number to it.row.toBuy }, prices)
}

/** Those that tie in everything go by code. */
internal val bestFirst = compareByDescending<ProductToBuy> { it.cards.size }.thenByDescending { it.copies }
    .thenByDescending { it.released.orEmpty() }.thenBy { it.code }

/** The ones to show until the player asks for all. */
fun List<ProductToBuy>.best() = take(3)

/** A Card left to buy that no product brings, except as a special version in the boosters with the codes of [specialIn]. */
data class CardInNoProduct(val row: DeckCard, val specialIn: List<String>)

/** What can bring the Cards left to buy for a Deck, the best first. */
data class ProductsToBuy(val starterDecks: List<ProductToBuy>, val boosters: List<ProductToBuy>, val inNone: List<CardInNoProduct>)

/** The page over [OpenBuy] with the boosters and starter decks that can bring what is left to buy for a [deck]. */
data class OpenBoosters(val deck: String) : Screen
