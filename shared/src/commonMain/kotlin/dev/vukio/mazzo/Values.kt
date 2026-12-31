package dev.vukio.mazzo

import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the daily job publishes about what cards sell for, in cents of euro. */
@Serializable
internal class Values(
    /** That of the sales, such as `2026-12-26`. */
    private val day: String,
    /** The Value of each Printing that has its own, by its id. */
    private val printings: Map<String, Int>,
    /** The cheapest Value of each Card, by its number. */
    private val cards: Map<String, Int>,
) {
    private val start = Instant.parse("${day}T00:00:00Z")

    /** Whether it still says something on the day of [now]. Prices last as long. */
    fun isRecent(now: Instant) = now - start < 31.days

    private fun of(card: Card, copies: PrintingCopies): CopyValue {
        // Cardmarket may sell it already, but it has no Value until it is released.
        if (card.isUnreleased) return CopyValue(null, isOwn = false)
        val own = printings[copies.printing.id]
        return CopyValue(own ?: cards[copies.printing.cardNumber], isOwn = own != null)
    }

    /** What the Copies in [collection] that [browsing] asks for sell for, or null if none of them has a figure. */
    fun of(collection: List<OwnedCard>, browsing: Browsing): CollectionValue? {
        // The Kept ones are not to sell, so with both filters there are no Spares.
        val areSpares = browsing.playset == PlaysetFilter.Exceeded && !browsing.isKept
        // Each Value with how many Copies count at it.
        val counted = collection.flatMap { row ->
            if (areSpares) cheapestSpares(row)
            // One that the player just stopped keeping still shows.
            else row.copiesByPrinting.filter { it.isKept || !browsing.isKept }.map { of(row.card, it) to it.quantity }
        }
        if (counted.none { (value, copies) -> value.cents != null && copies > 0 }) return null
        return CollectionValue(
            cents = counted.sumOf { (value, copies) -> (value.cents ?: 0).toLong() * copies },
            estimated = counted.sumOf { (value, copies) -> if (value.cents != null && !value.isOwn) copies else 0 },
            unknown = counted.sumOf { (value, copies) -> if (value.cents == null) copies else 0 },
            areSpares,
            (start + 12.hours).toEpochMilliseconds(),
        )
    }

    /**
     * [rows] by the most valuable of the Printings shown that their owner has, those without a Value last. Those that tie
     * stay as they were. A Printing in [corrected] counts if it had Copies, so that no row moves while the player corrects it.
     */
    fun sort(rows: List<OwnedCard>, order: Order, corrected: Map<PrintingId, Int>): List<OwnedCard> {
        val values = rows.associate { row ->
            row.card.number to row.copiesByPrinting
                .filter { (corrected[it.printing.identity] ?: it.quantity) > 0 }
                .mapNotNull { of(row.card, it).cents }
                .maxOrNull()
        }
        val direction = if (order == Order.MostValuable) reverseOrder<Int>() else naturalOrder()
        return rows.sortedWith(compareBy(nullsLast(direction)) { values[it.card.number] })
    }

    private fun cheapestSpares(row: OwnedCard): List<Pair<CopyValue, Int>> {
        var left = row.sparesToGive
        return row.copiesByPrinting.filter { !it.isKept }.map { of(row.card, it) to it.quantity }
            // Of two that cost the same, the one that is known for sure.
            .sortedWith(compareBy({ it.first.cents }, { !it.first.isOwn }))
            .map { (value, copies) -> value to minOf(copies, left).also { left -= it } }
    }
}

/** Without [this] file, or in another order, [rows] stay as they are. */
internal fun Values?.sorted(rows: List<OwnedCard>, order: Order, corrected: Map<PrintingId, Int> = emptyMap()) =
    if (this == null || !order.isByValue) rows else sort(rows, order, corrected)

/** What a Copy sells for, or null if there is no figure even for its Card. */
private class CopyValue(val cents: Int?, val isOwn: Boolean)

/** What the player's Copies that show in the Collection roughly sell for. */
data class CollectionValue(
    val cents: Long,
    /** Copies that count at the cheapest Value of their Card, because their Printing has none of its own. */
    val estimated: Int,
    /** Copies that add nothing, because not even their Card has a Value. */
    val unknown: Int,
    /** Whether only the Spares that can be given away count. */
    val areSpares: Boolean,
    /** The day of the figures in milliseconds since 1970, at noon so that it is the same day almost everywhere. */
    val time: Long,
) {
    /** Whether they may well sell for more. */
    val isAtLeast get() = estimated + unknown > 0
}

private val json = Json { ignoreUnknownKeys = true }

internal fun parseValues(text: String): Values = json.decodeFromString(text)
