package com.vukio.mazzo

/** How far a text that the player brought is from being a new Deck. */
sealed interface DeckImport {
    /** It has Cards that Mazzo does not know, so a newer Catalogue may have them. */
    data object LookingForCards : DeckImport

    /** The player has the [text] in a box, to correct it. There is a [reason] if it could not be read. */
    data class Editing(val text: String, val reason: Reason? = null) : DeckImport

    enum class Reason {
        /** The text has none. */
        NoDeck,

        /** The text has a link to a Deck, which is damaged or of a version that Mazzo does not know. */
        UnreadableLink,
    }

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
        /** As it was brought, to edit it. */
        val text: String = "",
        /** The lines that have a card number and were not read. */
        val unread: List<String> = emptyList(),
    ) : DeckImport {
        /** How far Main is from finished, such as `32/50`. */
        val counter = "${main.values.sum()}/${Section.Main.size}"
    }
}

/** Far above any Deck. The rest is not read. */
internal const val LONGEST_TEXT = 16_384

private const val QUANTITY = "([1-9][0-9]{0,2})"
private const val NUMBER = "([a-z]+[0-9]*-[0-9]{3})(?![a-z0-9-])"

/**
 * Such as `4xOP01-016`, `4x OP01-016`, `4 OP01-016_p1 Nami` or `- 4x OP01-016`. What follows the number does not matter.
 */
private val listLine = Regex("""\s*(?:-\s*)?$QUANTITY(?:\s*x)?\s*$NUMBER""", RegexOption.IGNORE_CASE)

/** Such as `OP01-016 x4`. */
private val reversedLine = Regex("""\s*(?:-\s*)?$NUMBER(?:_[a-z0-9]+)?\s+x$QUANTITY(?![a-z0-9])""", RegexOption.IGNORE_CASE)

private val cardNumber = Regex("""(?<![a-z-])$NUMBER""", RegexOption.IGNORE_CASE)

/** The number and the quantity of a [line] of a list, or null if it is not one. */
private fun readLine(line: String): Pair<String, Int>? {
    listLine.matchAt(line, 0)?.destructured?.let { (quantity, number) -> return number.uppercase() to quantity.toInt() }
    return reversedLine.matchAt(line, 0)?.destructured?.let { (number, quantity) -> number.uppercase() to quantity.toInt() }
}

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
        val (number, quantity) = readLine(line) ?: continue
        quantities[number] = (quantities[number] ?: 0) + quantity
    }
    return quantities
}

/** The lines of [text] that have a card number and are not read, if it is its lines that are read. */
internal fun unreadLines(text: String): List<String> {
    if (deckCodesIn(text).isNotEmpty()) return emptyList()
    return text.lineSequence().filter { cardNumber.containsMatchIn(it) && readLine(it) == null }.map(String::trim).toList()
}
