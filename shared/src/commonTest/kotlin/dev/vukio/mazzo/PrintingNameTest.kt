package dev.vukio.mazzo

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PrintingNameTest {
    @Test
    fun theSuffixOfTheIdSaysWhichVersionItIs() = named(
        listOf("OP10-016" to "ROYAL BLOOD", "OP10-016_p1" to "ROYAL BLOOD", "OP10-016_r1" to "ROYAL BLOOD", "OP10-016_x1" to "ROYAL BLOOD"),
        "OP10-016", "OP10-016 · Alternate Art", "OP10-016 · Reprint", "OP10-016 x1",
    )

    @Test
    fun thoseThatWouldReadTheSameAddTheProduct() = named(
        listOf("OP10-016_p1" to "ROYAL BLOOD", "OP10-016_p2" to "HEROINES"),
        "OP10-016 · Alternate Art · ROYAL BLOOD", "OP10-016 · Alternate Art · HEROINES",
    )

    @Test
    fun thoseOfTheSameProductAlsoAddTheNumberOfTheSuffix() = named(
        listOf("OP10-016_p1" to "HEROINES", "OP10-016_p3" to "ROYAL BLOOD", "OP10-016_p4" to "ROYAL BLOOD"),
        "OP10-016 · Alternate Art · HEROINES", "OP10-016 · Alternate Art 3 · ROYAL BLOOD", "OP10-016 · Alternate Art 4 · ROYAL BLOOD",
    )

    /** Beside its Product, a row does not say it twice. */
    @Test
    fun besideTheDetailsTheNameLeavesTheProductOut() = named(
        listOf("OP10-016_p1" to "HEROINES", "OP10-016_p3" to "ROYAL BLOOD", "OP10-016_p4" to "ROYAL BLOOD"),
        "OP10-016 · Alternate Art", "OP10-016 · Alternate Art 3", "OP10-016 · Alternate Art 4",
        withProduct = false,
    )

    /** Checks the [names] of the Printings of one Card, given as ids with their products. */
    private fun named(printings: List<Pair<String, String>>, vararg names: String, withProduct: Boolean = true) = runTest {
        val database = testDatabase()
        val added = printings.joinToString("") { (id, product) ->
            """{"language": "en", "id": "$id", "card": "OP10-016", "product": "$product", "rarity": "Rare", "picture": "", "retired": false},"""
        }
        val start = "\"printings\": ["
        val original = """"id": "OP10-016", "card": "OP10-016""""
        // The original of the test Catalogue goes, so that only those given are there.
        val catalogue = testCatalogue.lines().filterNot { original in it }.joinToString("\n").replace(start, start + added)
        val mazzo = mazzo(database, parseCatalogue(catalogue))

        assertEquals(names.toList(), mazzo.search("OP10-016").map { it.printing.nameWith("Alternate Art", "Reprint", withProduct) })
        database.close()
    }
}
