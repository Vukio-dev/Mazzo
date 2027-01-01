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

    /** What one Copy sells for. */
    fun of(card: Card, copies: PrintingCopies): CopyValue {
        // Cardmarket may sell it already, but it has no Value until it is released.
        if (card.isUnreleased) return CopyValue(null, isOwn = false)
        val own = printings[copies.printing.id]
        return CopyValue(own ?: cards[copies.printing.cardNumber], isOwn = own != null)
    }

    /** What the Copies in [collection] that [browsing] asks for sell for, or null if none of them has a figure. */
    fun of(collection: List<OwnedCard>, browsing: Browsing): CollectionValue? {
        val counted = collection.flatMap { counted(it, browsing) }
        if (counted.none { (value, copies) -> value.cents != null && copies > 0 }) return null
        return CollectionValue(
            cents = counted.sumOf { (value, copies) -> (value.cents ?: 0).toLong() * copies },
            estimated = counted.sumOf { (value, copies) -> if (value.cents != null && !value.isOwn) copies else 0 },
            unknown = counted.sumOf { (value, copies) -> if (value.cents == null) copies else 0 },
            browsing.areSpares,
            (start + 12.hours).toEpochMilliseconds(),
        )
    }

    /** What the Copies of [row] that count for [browsing] sell for together, or null if none counts. */
    fun ofRow(row: OwnedCard, browsing: Browsing): RowValue? {
        if (counted(row, browsing).all { (_, copies) -> copies == 0 }) return null
        val sum = of(listOf(row), browsing)
        return RowValue(sum?.cents, sum?.isAtLeast == true)
    }

    /** Each Value in [row] with how many Copies count at it for [browsing]. */
    private fun counted(row: OwnedCard, browsing: Browsing) =
        if (browsing.areSpares) cheapestSpares(row)
        // One that the player just stopped keeping still shows.
        else row.copiesByPrinting.filter { it.isKept || !browsing.isKept }.map { of(row.card, it) to it.quantity }

    /**
     * [rows] by what the Copies that count for [browsing] sell for together, those without a figure last. Those that tie
     * stay as they were. The quantities are those from before the player corrected them, as [corrected] has them, so that
     * no row moves meanwhile.
     */
    fun sort(rows: List<OwnedCard>, browsing: Browsing, corrected: Map<PrintingId, Int>): List<OwnedCard> {
        val values = rows.associate { row -> row.card.number to of(listOf(row.before(corrected, browsing)), browsing)?.cents }
        val direction = if (browsing.order == Order.MostValuable) reverseOrder<Long>() else naturalOrder()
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
internal fun Values?.sorted(rows: List<OwnedCard>, browsing: Browsing, corrected: Map<PrintingId, Int>) =
    if (this == null || !browsing.order.isByValue) rows else sort(rows, browsing, corrected)

// The Kept ones are not to sell, so with both filters there are no Spares.
private val Browsing.areSpares get() = playset == PlaysetFilter.Exceeded && !isKept

/** With the [corrected] quantities back. With the Kept filter, one that the player just stopped keeping is Kept again. */
private fun OwnedCard.before(corrected: Map<PrintingId, Int>, browsing: Browsing) = withCopies(
    copiesByPrinting.map {
        it.copy(quantity = corrected[it.printing.identity] ?: it.quantity, isKept = it.isKept || browsing.isKept)
    },
)

/** What a Copy sells for, or null if there is no figure even for its Card. */
internal class CopyValue(val cents: Int?, val isOwn: Boolean)

/** What the Copies of a row sell for together, or null [cents] if none of them has a figure. */
internal data class RowValue(val cents: Long?, val isAtLeast: Boolean)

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
