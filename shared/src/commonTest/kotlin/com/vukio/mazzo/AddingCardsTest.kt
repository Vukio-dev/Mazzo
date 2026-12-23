package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Adding cards by hand, at the app seam: a real in-memory database and a small fixed Catalogue. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddingCardsTest {
    @Test
    fun searchTakesANameANumberOrBothLooselyWritten() = mazzoTest { mazzo ->
        val found = mapOf(
            "op1 16" to listOf("OP01-016", "OP01-016_p1"),
            "OP01-016" to listOf("OP01-016", "OP01-016_p1"),
            "op01016" to listOf("OP01-016", "OP01-016_p1"),
            "OP-01 016" to listOf("OP01-016", "OP01-016_p1"),
            "016" to listOf("OP01-016", "OP01-016_p1", "OP10-016"),
            "zoro op01" to listOf("OP01-001", "OP01-025"),
            " ZORO " to listOf("OP01-001", "OP01-025", "P-001"),
            "luffy" to listOf("OP10-016"),
            "p-001" to listOf("P-001"),
            "p1" to listOf("P-001"),
            "op 1 16" to listOf("OP01-016", "OP01-016_p1"),
            "op 01-016" to listOf("OP01-016", "OP01-016_p1"),
            "op1016" to listOf("OP01-016", "OP01-016_p1"),
            "kinemon" to listOf("OP01-040"),
            "kin'emon" to listOf("OP01-040"),
            "tbone" to listOf("OP02-108"),
            "t-bone" to listOf("OP02-108"),
            "bell-mere" to listOf("OP03-053"),
            "mr.1" to listOf("OP01-075"),
            "sanji" to emptyList(),
            " - " to emptyList(),
            "" to emptyList(),
        )

        for ((query, ids) in found) {
            assertEquals(ids, mazzo.search(query).map { it.printing.id }, "Searching \"$query\"")
        }
    }

    @Test
    fun theTraysCardsAreNotOwnedUntilThePlayerAddsThem() = mazzoTest { mazzo ->
        mazzo.startAdding()
        mazzo.putInTray("OP01-016", "OP01-016", "OP01-016_p1")

        assertEquals(mapOf("OP01-016" to 2, "OP01-016_p1" to 1), trayById(mazzo))
        assertEquals(emptyList(), collection(mazzo))

        mazzo.addTray()

        assertEquals(listOf("Nami OP01-016: 2 versions, 3/4"), collection(mazzo))
        assertEquals(emptyMap(), trayById(mazzo))
        assertFalse(mazzo.navigation.value.isAdding)
    }

    @Test
    fun aDiscardedTrayAddsNothing() = mazzoTest { mazzo ->
        mazzo.putInTray("OP01-016")

        mazzo.discardTray()
        mazzo.addTray()

        assertEquals(emptyMap(), trayById(mazzo))
        assertEquals(emptyList(), collection(mazzo))
    }

    @Test
    fun theCollectionHasOneRowPerCardByNumberWithItsTotalAgainstItsPlayset() = mazzoTest { mazzo ->
        mazzo.putInTray("P-001", "OP01-075", "OP01-075", "OP01-001")
        mazzo.addTray()
        mazzo.putInTray("P-001")
        mazzo.addTray()

        assertEquals(
            listOf(
                "Roronoa Zoro OP01-001: 1 versions, 1/1",
                "Mr.1(Daz.Bonez) OP01-075: 1 versions, 2",
                "Roronoa Zoro P-001: 1 versions, 2/4",
            ),
            collection(mazzo),
        )
    }

    @Test
    fun theCollectionIsStillThereAfterClosingTheApp() = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database)
        mazzo.putInTray("OP01-016")
        mazzo.addTray()
        runCurrent()

        assertEquals(listOf("Nami OP01-016: 1 versions, 1/4"), collection(mazzo(database)))
        database.close()
    }

    /** Finds each version as a player would, and taps it. */
    private suspend fun Mazzo.putInTray(vararg ids: String) = ids.forEach { id ->
        putInTray(search(id.substringBefore("_")).single { it.printing.id == id })
    }

    private fun TestScope.trayById(mazzo: Mazzo): Map<String, Int> {
        runCurrent()
        return mazzo.tray.value.associate { it.printing!!.id to it.quantity }
    }

    /** The rows as the screen shows them. */
    private fun TestScope.collection(mazzo: Mazzo): List<String>? {
        runCurrent()
        return mazzo.collection.value?.map {
            "${it.card.name} ${it.card.number}: ${it.printings} versions, ${it.total}"
        }
    }
}
