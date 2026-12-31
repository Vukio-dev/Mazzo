package com.vukio.mazzo

import kotlin.math.ln

/**
 * Tells which Card the camera sees by comparing all the text it read with what every Card prints. The number only
 * decides between Cards that the text cannot separate, or for a Card that prints almost no text.
 */
internal class Recogniser(private val cards: List<Card>) {
    /** The Cards that print each fragment, by position in [cards]. */
    private val cardsWith = mutableMapOf<String, MutableList<Int>>()
    private val totalWeights: List<Double>
    private val hasLittleText: List<Boolean>
    private val positions = cards.indices.associateBy { likeDigits(cards[it].number) }

    init {
        val printed = cards.map { fragments(it.printedText) }
        printed.forEachIndexed { card, fragments -> fragments.forEach { cardsWith.getOrPut(it, ::mutableListOf) += card } }
        totalWeights = printed.map { it.sumOf(::weight) }
        hasLittleText = printed.map { it.size < 20 }
    }

    fun recognise(text: String): Card? {
        val scores = scores(text.replace(numberLike, ""))
        fun score(card: Int) = scores[card] ?: 0.0

        // These limits come from the test with real cards in issue #17.
        val best = scores.keys.maxByOrNull(::score)
        val second = scores.filterKeys { it != best }.values.maxOrNull() ?: 0.0
        val card = if (best != null && text.length >= 80 && score(best) >= 0.5 && score(best) - second >= 0.1) best
        else numbersIn(text).filter { hasLittleText[it] || score(it) >= 0.3 }.maxByOrNull(::score)
        return card?.let(cards::get)
    }

    /** By position, how alike [text] is to each Card that shares something with it: from 0, nothing, to 1, the same text. */
    private fun scores(text: String): Map<Int, Double> {
        val read = fragments(text).filter { it in cardsWith }
        val readWeight = read.sumOf(::weight)
        val sharedWeights = mutableMapOf<Int, Double>()
        for (fragment in read) {
            val weight = weight(fragment)
            for (card in cardsWith.getValue(fragment)) sharedWeights[card] = (sharedWeights[card] ?: 0.0) + weight
        }
        return sharedWeights.mapValues { (card, shared) -> 2 * shared / (totalWeights[card] + readWeight) }
    }

    /** How alike [text] is to what [card] prints, from 0 to 1. */
    fun likeness(text: String, card: Card) = scores(text)[positions[likeDigits(card.number)]] ?: 0.0

    /** The rarer a fragment is among the Cards, the more it says. */
    private fun weight(fragment: String) = ln(cards.size.toDouble() / cardsWith.getValue(fragment).size)

    private fun numbersIn(text: String) = text.lines()
        .flatMap { line -> number.findAll(likeDigits(line)) }
        .mapNotNull { positions[it.value.replace(space, "")] }
        .distinct()
}

/** Every four letters or digits in a row, with those that the camera confuses made equal. */
private fun fragments(text: String): Set<String> = text.lowercase()
    .map {
        when (it) {
            '0' -> 'o'
            '1' -> 'i'
            '5' -> 's'
            '8' -> 'b'
            else -> it
        }
    }
    .filter { it in 'a'..'z' || it in '0'..'9' }
    .joinToString("").windowed(4).toSet()

/** [text] with every letter that the camera confuses with a digit written as that digit. */
private fun likeDigits(text: String) = text.uppercase().map {
    when (it) {
        'O', 'Q', 'D' -> '0'
        'I', 'L', '|' -> '1'
        'Z' -> '2'
        'S' -> '5'
        'B' -> '8'
        '–', '—', '_', '~' -> '-'
        else -> it
    }
}.joinToString("")

/** A One Piece card number after [likeDigits]: OP, ST, EB, PRB and the promos' P. */
private val number = Regex("(?:(?:0P|5T|E8|PR8)\\s?\\d\\s?\\d|(?<![A-Z0-9])P)\\s?-\\s?\\d\\s?\\d\\s?\\d")
private val numberLike = Regex("\\S+-\\S*\\d{2,3}\\S*")
private val space = Regex("\\s")

/** Counts each Card once while it stays in view. Times are in milliseconds. */
internal class Appearances {
    private val recognisedOnce = mutableMapOf<String, Long>()

    /** The numbers of the Cards already counted, with the last time each one was recognised. */
    private val counted = mutableMapOf<String, Long>()
    private var lastReading = 0L

    /** Whether the [card] recognised at [time], if any, counts now. */
    fun count(card: Card?, time: Long): Boolean {
        // While the camera is closed nobody knows whether a card left, so that time does not count as out of view.
        val pause = time - lastReading
        if (pause > 1_000) counted.keys.forEach { counted[it] = counted.getValue(it) + pause }
        lastReading = time
        if (card == null) return false
        // By number, because a newer Catalogue may change the rest of the Card while it is in view.
        val number = card.number
        val lastSeen = counted[number]
        if (lastSeen != null && time - lastSeen <= 1_000) {
            counted[number] = time
            return false
        }
        val before = recognisedOnce.put(number, time)
        if (before == null || time - before > 1_500) return false
        recognisedOnce.remove(number)
        counted[number] = time
        return true
    }
}

/** Notices a card that stays in view without being recognised. Times are in milliseconds. */
internal class Unreadable {
    private var since: Long? = null
    private var lastText = 0L

    /** Whether to tell the player, after reading [text] at [time] and recognising [card] in it, if any. */
    fun check(card: Card?, text: String, time: Long): Boolean {
        // Less text than this is not a card.
        val hasText = text.length >= 15
        if (card != null || time - lastText > 1_000) since = null
        if (hasText) {
            lastText = time
            if (card == null && since == null) since = time
        }
        return since?.let { lastText - it >= 2_000 } ?: false
    }
}
