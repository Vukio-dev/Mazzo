package dev.vukio.mazzo

/** The player saying of which Printing the Copies in the tray are, one row after another. The tray changes when it ends. */
data class Choosing(
    val rows: List<ChoosingRow>,
    /** Where the whole tray goes after the last row, or null if it stays. */
    val adding: Emptying?,
    val position: Int = 0,
) {
    val current get() = rows[position]
    val isLast get() = position == rows.lastIndex

    fun withCurrent(row: ChoosingRow) = copy(rows = rows.mapIndexed { index, old -> if (index == position) row else old })
}

/** A row of the tray and how many of its Copies have been [given] to each Printing so far. */
data class ChoosingRow(val row: TrayRow, val given: Map<Printing, Int> = emptyMap()) {
    /** A single Copy needs no more than a tap, and another tap corrects it. */
    val isSingle get() = row.quantity == 1
    val left get() = row.quantity - given.values.sum()

    /** Copies that already had a Printing keep it if they are not given another. */
    val canGoOn get() = given.isNotEmpty() && (left == 0 || row.printing != null)

    /** How many Copies are of [printing] as things stand. */
    fun copiesOf(printing: Printing) = (given[printing] ?: 0) + if (printing == row.printing) left else 0

    fun give(printing: Printing, copies: Int): ChoosingRow {
        if (isSingle) return copy(given = mapOf(printing to 1))
        val moved = copies.coerceAtMost(left)
        return if (moved > 0) copy(given = given + (printing to (given[printing] ?: 0) + moved)) else this
    }
}
