package com.vukio.mazzo

/** How far a text that the player brought is from being a new Deck. */
sealed interface DeckImport {
    /** It has Cards that Mazzo does not know, so a newer Catalogue may have them. */
    data object LookingForCards : DeckImport

    /** The text has none. */
    data object NoDeck : DeckImport

    /** The text has a link to a Deck, which is damaged or of a version that Mazzo does not know. */
    data object UnreadableLink : DeckImport

    /** What the Deck will have, once the player says so, and what is left out. */
    data class Ready(
        val leader: Card?,
        /** That of the [leader], if it has one. */
        val picture: CardPrinting?,
        /** Quantities by number. */
        internal val main: Map<String, Int>,
        /** The quantities, by number, of the Cards that Mazzo does not know. */
        val unknown: Map<String, Int>,
        /** Those after the first, which is the only one that stays. */
        val otherLeaders: List<Card>,
    ) : DeckImport {
        /** How far Main is from finished, such as `32/50`. */
        val counter = "${main.values.sum()}/${Section.Main.size}"
    }
}

/** Far above any Deck. The rest is not read. */
private const val LONGEST_TEXT = 16_384

/** Such as `4xOP01-016`, `4x OP01-016` or `4 OP01-016_p1 Nami`. What follows the number does not matter. */
private val listLine = Regex("""\s*([1-9][0-9]{0,2})(?:\s*x)?\s*([a-z]+[0-9]*-[0-9]{3})(?![a-z0-9-])""", RegexOption.IGNORE_CASE)

/**
 * The quantities, by number and in order, of the Cards in the link that [text] has or, without one, in its lines or in the
 * code that it is. Null if the link cannot be read.
 */
internal fun readDeck(text: String): Map<String, Int>? {
    if (text.length > LONGEST_TEXT) return emptyMap()
    val codes = deckCodesIn(text)
    if (codes.isNotEmpty()) return codes.singleOrNull()?.let(::readDeckCode)
    return readDeckList(text).ifEmpty { readDeckCode(text.trim()).orEmpty() }
}

/** The quantities, by number and in order, of the Cards in the lines of [text] that have one. */
private fun readDeckList(text: String): Map<String, Int> {
    val quantities = mutableMapOf<String, Int>()
    for (line in text.lineSequence()) {
        val (quantity, number) = listLine.matchAt(line, 0)?.destructured ?: continue
        quantities[number.uppercase()] = (quantities[number.uppercase()] ?: 0) + quantity.toInt()
    }
    return quantities
}
