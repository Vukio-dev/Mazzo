package com.vukio.mazzo

import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/** The rules that change over time, kept by hand. Each applies from a day such as `2026-04-01`, which sorts as text. */
@Serializable
class Rules(
    /** The last one to start replaces those before. */
    val standardBlocks: List<StandardBlocks> = emptyList(),
    val blockExceptions: List<BlockException> = emptyList(),
    val banned: List<CardsRule> = emptyList(),
    /** Those with at most one Copy in a Deck. */
    val restricted: List<CardsRule> = emptyList(),
    /** Two Cards each, which cannot share a Deck. */
    val bannedPairs: List<CardsRule> = emptyList(),
    /** Those whose text limits the Deck, which is not checked. */
    val leadersWithOwnRule: Set<String> = emptySet(),
)

@Serializable
class StandardBlocks(val from: String, val blocks: Set<Int>)

/** Cards that count as of [block] too, however they were printed, or that Standard always allows if it is null. */
@Serializable
class BlockException(val from: String, val block: Int?, val cards: Set<String>)

@Serializable
class CardsRule(val from: String, val cards: Set<String>)

enum class Reason {
    TooManyCards,
    Colour,
    CopyLimit,
    Banned,
    Restricted,
    BannedPair,

    /** Rotated out of Standard, or not in it yet. */
    Block,

    /** An Unreleased card, about which no block says anything. */
    Unreleased,

    /** Mazzo no longer has the Card, so it cannot say anything else about it. */
    Gone,
}

/** Something that stops a Deck from being Legal. */
data class DeckProblem(
    val reason: Reason,
    /** Null if it is about the whole Deck. */
    val card: Card? = null,
    /** The other Card of a banned pair. */
    val with: Card? = null,
) {
    /** Whether it is the second one about the same banned pair. */
    val isRepeated get() = card != null && with != null && card.number > with.number
}

/** A [problem] that a Deck will have from a day on, if it does not change. */
data class ComingProblem(val problem: DeckProblem, val from: String)

/** Checks Decks against the [rules]. [blocks] has those of every Printing of each Card, null for one without. */
class DeckChecker(private val rules: Rules, private val blocks: Map<String, List<Int?>>) {
    /** The problems on the day of [now] of a Deck with these [quantities]. A banned pair is there once for each Card. */
    fun problems(quantities: Map<Card, Int>, format: Format, now: Instant) = problems(quantities, format, day(now))

    /** The problems that rules starting in the next 30 days will add. */
    fun notices(quantities: Map<Card, Int>, format: Format, now: Instant): List<ComingProblem> {
        val today = day(now)
        val last = day(now + 30.days)
        val current = problems(quantities, format, today)
        return startDays.filter { it > today && it <= last }
            .flatMap { day -> (problems(quantities, format, day) - current.toSet()).map { ComingProblem(it, day) } }
            .distinctBy { it.problem }
    }

    /** What is wrong with [quantity] Copies of [card] next to the Cards [inDeck]. */
    fun problems(card: Card, quantity: Int, inDeck: Set<Card>, format: Format, now: Instant) =
        problems(card, quantity, inDeck, format, day(now))

    fun hasOwnRule(leader: Card) = leader.number in rules.leadersWithOwnRule

    private val startDays = with(rules) {
        standardBlocks.map { it.from } + (banned + restricted + bannedPairs).map { it.from }
    }.distinct().sorted()

    // shortcut: the day in UTC, a few hours off the player's own. Use the phone's time zone if that bothers anyone.
    private fun day(time: Instant) = time.toString().substringBefore("T")

    private fun problems(quantities: Map<Card, Int>, format: Format, day: String): List<DeckProblem> {
        val main = quantities.entries.sumOf { (card, quantity) -> if (card.section == Section.Main) quantity else 0 }
        val ofDeck = if (main > Section.Main.size) listOf(DeckProblem(Reason.TooManyCards)) else emptyList()
        return ofDeck + quantities.flatMap { (card, quantity) -> problems(card, quantity, quantities.keys, format, day) }
    }

    private fun problems(card: Card, quantity: Int, inDeck: Set<Card>, format: Format, day: String): List<DeckProblem> {
        if (card.isGone) return listOf(DeckProblem(Reason.Gone, card))
        // A Leader takes the place of the one before.
        val others = inDeck.filter { !it.isGone && (card.section != Section.Leader || it.section != Section.Leader) }
        val leader = others.find { it.section == Section.Leader }
        fun List<CardsRule>.about(card: Card) = filter { it.from <= day && card.number in it.cards }
        return buildList {
            if (leader != null && !leader.colours.containsAll(card.colours)) add(DeckProblem(Reason.Colour, card))
            if (card.playset != null && quantity > card.playset) add(DeckProblem(Reason.CopyLimit, card))
            if (rules.banned.about(card).isNotEmpty()) add(DeckProblem(Reason.Banned, card))
            if (quantity > 1 && rules.restricted.about(card).isNotEmpty()) add(DeckProblem(Reason.Restricted, card))
            val partners = rules.bannedPairs.about(card).flatMap { it.cards }.toSet() - card.number
            others.filter { it.number in partners }.forEach { add(DeckProblem(Reason.BannedPair, card, with = it)) }
            if (card.isUnreleased) add(DeckProblem(Reason.Unreleased, card))
            else if (format == Format.Standard && !isInStandard(card, day)) add(DeckProblem(Reason.Block, card))
        }
    }

    private fun isInStandard(card: Card, day: String): Boolean {
        val allowed = rules.standardBlocks.filter { it.from <= day }.maxByOrNull { it.from }?.blocks ?: return true
        val exceptions = rules.blockExceptions.filter { it.from <= day && card.number in it.cards }.map { it.block }
        return (blocks[card.number].orEmpty() + exceptions).any { it == null || it in allowed }
    }
}
