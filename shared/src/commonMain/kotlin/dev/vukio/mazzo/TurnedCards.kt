package dev.vukio.mazzo

import kotlinx.coroutines.flow.first

/**
 * From this likeness up, the official text is that of the Unreleased card, corrected. Between the typos, 0.951 at the
 * lowest, and two Cards of another name and Traits, 0.829 at the highest. Measured on 3004 official cards with the errors
 * of docs/research put into them, because no Unreleased card had been published yet: docs/unreleased-cards.md.
 */
private const val SAME_CARD = 0.85

/**
 * Keeps what [inUse], or an [older] Catalogue, says of its Unreleased cards, and marks those that [inUse] has published as
 * another Card, if the player has them.
 */
internal suspend fun MazzoDatabase.noteUnreleased(inUse: Catalogue, older: Catalogue? = null) {
    val dao = catalogue()
    older?.let { dao.expect(it.unreleasedCards.map(::expected)) }
    val all = dao.expected().associateBy { it.number }
    // Published now, or gone from Mazzo, which "Some cards are no longer in Mazzo" tells.
    val over = all.values.filter { it.state == Expectation.Waiting && inUse.card(it.number)?.isUnreleased != true }
    val turned = turned(over, inUse)
    val waiting = inUse.unreleasedCards.filter { all[it.number]?.let { old -> old.state == Expectation.Waiting } != false }
    dao.save(
        over.map { it.copy(state = if (it.number in turned) Expectation.Turned else Expectation.Done) } + waiting.map(::expected),
    )
}

/** The numbers of those [expected] that [inUse] has as another Card and that are in the Collection, on the way or in a Deck. */
private suspend fun MazzoDatabase.turned(expected: List<ExpectedCard>, inUse: Catalogue): Set<String> {
    val published = expected.mapNotNull { old -> inUse.card(old.number)?.let { old to it } }
    if (published.isEmpty()) return emptySet()
    // A Trigger that the old text lacked is not compared, the most common error of an unofficial one.
    val comparer = inUse.comparer(published.filterNot { it.first.hasTrigger }.map { it.first.number }.toSet())
    val others = published.filter { (old, card) ->
        val new = if (old.hasTrigger) card else card.copy(trigger = null)
        // A text too short to measure can still be the same.
        old.text != new.printedText && comparer.likeness(old.text, new) < SAME_CARD
    }.map { it.first.number }.toSet()
    if (others.isEmpty()) return others
    val held = copies().owned().first().filter { it.quantity > 0 }.map { it.printing } +
        copies().onTheWay().first().map { it.printing } +
        decks().decks().first().flatMap { it.cards }.filter { it.quantity > 0 }.map { it.card }
    return others intersect held.map { it.substringBefore("_") }.toSet()
}

private fun expected(card: Card) = ExpectedCard(card.number, card.name, card.printedText, card.trigger != null, Expectation.Waiting)
