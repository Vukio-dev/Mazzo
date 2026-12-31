package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Checking a pile in the tray, adding it and undoing it, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrayTest {
    @Test
    fun aCardWithOnePrintingNeedsNoChoice() = mazzoTest { mazzo ->
        mazzo.putCardInTray("OP01-025")

        assertEquals(listOf("OP01-025 x1, 1/4"), tray(mazzo))
    }

    @Test
    fun aCardWithSeveralPrintingsOffersThemWithTheOriginalFirstAndNoRetiredOnes() = mazzoTest { mazzo ->
        mazzo.putCardInTray("OP01-016")

        assertEquals(listOf("OP01-016 ? x1, 1/4"), tray(mazzo))
        assertEquals(listOf("OP01-016", "OP01-016_p1"), mazzo.tray.value.single().printings.map { it.id })
    }

    @Test
    fun addingTheTrayFirstAsksForEachMissingPrintingInOrder() = twoUndecidedTest { mazzo ->
        mazzo.startAdding()
        fillWithTwoUndecided(mazzo)

        mazzo.addTray()

        assertEquals(listOf("OP10-016", "OP01-016"), mazzo.choosing.value!!.rows.map { it.row.card.number })
        assertEquals(emptyList(), collection(mazzo))
        assertTrue(mazzo.navigation.value.isAdding)

        // One Copy needs one tap.
        mazzo.give(0)
        assertEquals(1, mazzo.choosing.value!!.position)

        // Several can be split, and never go on alone.
        mazzo.give(0, copies = 3)
        assertFalse(mazzo.choosing.value!!.current.canGoOn)
        mazzo.nextRow(mazzo.choosing.value!!.current)
        mazzo.give(1, copies = 1)
        assertEquals(1, mazzo.choosing.value!!.position)
        assertEquals(emptyList(), collection(mazzo))

        mazzo.nextRow(mazzo.choosing.value!!.current)

        assertEquals(listOf("OP01-016 4/4", "OP01-025 1/4", "OP10-016 1/4"), collection(mazzo))
        assertNull(mazzo.choosing.value)
        assertFalse(mazzo.navigation.value.isAdding)

        mazzo.undoEmptying()
        assertEquals(
            setOf("OP10-016 x1, 1/4", "OP01-016 x3, 4/4", "OP01-016_p1 x1, 4/4", "OP01-025 x1, 1/4"),
            tray(mazzo).toSet(),
        )
    }

    @Test
    fun leavingHalfwayKeepsTheFinishedRowsAndAddsNothing() = twoUndecidedTest { mazzo ->
        mazzo.startAdding()
        fillWithTwoUndecided(mazzo)
        mazzo.addTray()
        mazzo.give(0)
        mazzo.give(1, copies = 1)

        mazzo.stopChoosing()

        assertEquals(listOf("OP10-016 x1, 1/4", "OP01-016 ? x4, 4/4", "OP01-025 x1, 1/4"), tray(mazzo))
        assertEquals(emptyList(), collection(mazzo))
        assertTrue(mazzo.navigation.value.isAdding)

        // Next time only the others are left.
        mazzo.addTray()
        assertEquals(listOf("OP01-016"), mazzo.choosing.value!!.rows.map { it.row.card.number })
    }

    @Test
    fun goingBackShowsWhatWasChosenAndLetsItBeCorrected() = twoUndecidedTest { mazzo ->
        fillWithTwoUndecided(mazzo)
        mazzo.addTray()
        val first = mazzo.choosing.value!!.current
        mazzo.previousRow(first)
        assertEquals(first, mazzo.choosing.value!!.current)

        mazzo.give(0)
        mazzo.give(1, copies = 1)
        val halfway = mazzo.choosing.value!!.current
        mazzo.previousRow(halfway)
        assertEquals(listOf(1), mazzo.choosing.value!!.current.given.values.toList())

        // Just looking changes nothing, and neither does a late tap meant for another row.
        mazzo.nextRow(mazzo.choosing.value!!.current)
        mazzo.choose(first, first.row.printings.first(), 1)
        assertEquals(halfway, mazzo.choosing.value!!.current)

        mazzo.startAgain(halfway)
        assertEquals(4, mazzo.choosing.value!!.current.left)
        mazzo.give(1, copies = 4)
        mazzo.nextRow(mazzo.choosing.value!!.current)

        assertEquals(listOf("OP01-016 4/4", "OP01-025 1/4", "OP10-016 1/4"), collection(mazzo))
    }

    @Test
    fun theCopiesOfOneRowCanBeSplitAmongPrintings() = mazzoTest { mazzo ->
        repeat(3) { mazzo.putCardInTray("OP01-016") }
        mazzo.startChoosing(row(mazzo, "OP01-016"))

        mazzo.give(1, copies = 1)
        // Asking for more Copies than are left gives only those.
        mazzo.give(0, copies = 3)
        assertEquals(listOf("OP01-016 ? x3, 3/4"), tray(mazzo))
        mazzo.nextRow(mazzo.choosing.value!!.current)
        assertNull(mazzo.choosing.value)
        assertEquals(listOf("OP01-016 x2, 3/4", "OP01-016_p1 x1, 3/4"), tray(mazzo))

        // A Printing already chosen can be corrected for some of the Copies, which join the row that has the right one.
        mazzo.startChoosing(mazzo.tray.value.first())
        mazzo.give(1, copies = 1)
        mazzo.nextRow(mazzo.choosing.value!!.current)
        assertEquals(listOf("OP01-016 x1, 3/4", "OP01-016_p1 x2, 3/4"), tray(mazzo))
        assertEquals(emptyList(), collection(mazzo))
    }

    @Test
    fun minusAndPlusChangeAQuantityAndZeroRemovesTheRow() = mazzoTest { mazzo ->
        mazzo.putCardInTray("OP01-025")
        val row = row(mazzo, "OP01-025")

        mazzo.addOne(row)
        assertEquals(listOf("OP01-025 x2, 2/4"), tray(mazzo))

        // One tap more than there are Copies, as when tapping fast.
        repeat(3) { mazzo.removeOne(row) }
        assertEquals(emptyList(), tray(mazzo))

        mazzo.putCardInTray("OP01-025")
        assertEquals(listOf("OP01-025 x1, 1/4"), tray(mazzo))
    }

    @Test
    fun thePlaysetButtonAddsOnlyTheCopiesStillLackingAcrossPrintings() = mazzoTest { mazzo ->
        mazzo.putCardInTray("OP01-016")
        mazzo.startChoosing(row(mazzo, "OP01-016"))
        mazzo.give(1)
        runCurrent()
        mazzo.addTray()
        mazzo.putCardInTray("OP01-016")
        assertEquals(2, row(mazzo, "OP01-016").lacking)

        // A second tap before the screen changes adds nothing more.
        val row = row(mazzo, "OP01-016")
        repeat(2) { mazzo.completePlayset(row) }

        assertEquals(listOf("OP01-016 ? x3, 4/4"), tray(mazzo))
        assertEquals(0, row(mazzo, "OP01-016").lacking)
    }

    @Test
    fun completingThePlaysetFromTwoRowsOfACardAtOnceDoesNotExceedIt() = mazzoTest { mazzo ->
        mazzo.putCardInTray("OP01-016")
        mazzo.startChoosing(row(mazzo, "OP01-016"))
        mazzo.give(1)
        mazzo.putCardInTray("OP01-016")
        runCurrent()

        mazzo.tray.value.forEach(mazzo::completePlayset)

        assertEquals(listOf("OP01-016 ? x3, 4/4", "OP01-016_p1 x1, 4/4"), tray(mazzo))
    }

    @Test
    fun aCardWithoutAPlaysetHasNothingToCompleteOrExceed() = mazzoTest { mazzo ->
        repeat(9) { mazzo.putCardInTray("OP01-075") }

        assertEquals(listOf("OP01-075 x9, 9"), tray(mazzo))
        assertEquals(0, row(mazzo, "OP01-075").lacking)
    }

    @Test
    fun aRowOverItsPlaysetIsMarked() = mazzoTest { mazzo ->
        repeat(4) { mazzo.putCardInTray("OP01-025") }
        runCurrent()
        mazzo.addTray()
        mazzo.putCardInTray("OP01-025")
        mazzo.putCardInTray("OP01-001")

        assertEquals(listOf("OP01-001 x1, 1/1", "OP01-025 x1, 5/4 over"), tray(mazzo))
    }

    @Test
    fun theTraySurvivesClosingTheAddScreenAndTheApp() = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database)
        mazzo.startAdding()
        mazzo.putCardInTray("OP01-016")
        mazzo.putCardInTray("OP01-025")
        mazzo.goBack()
        assertEquals(listOf("OP01-025 x1, 1/4", "OP01-016 ? x1, 1/4"), tray(mazzo))

        // By number, because which one was last is forgotten.
        assertEquals(listOf("OP01-016 ? x1, 1/4", "OP01-025 x1, 1/4"), tray(mazzo(database)))
        database.close()
    }

    @Test
    fun undoPutsTheWholeBatchBackInTheTrayOnce() = mazzoTest { mazzo ->
        mazzo.putCardInTray("OP01-025")
        runCurrent()
        mazzo.addTray()
        runCurrent()
        repeat(2) { mazzo.putCardInTray("OP01-025") }
        mazzo.putCardInTray("P-001")
        runCurrent()
        // The second tap finds an empty tray and must not lose what Undo would bring back.
        repeat(2) { mazzo.addTray() }
        assertEquals(listOf("OP01-025 3/4", "P-001 1/4"), collection(mazzo))
        assertEquals(3, mazzo.justEmptied.value?.copies)

        repeat(2) { mazzo.undoEmptying() }

        assertEquals(listOf("OP01-025 1/4"), collection(mazzo))
        assertEquals(listOf("P-001 x1, 1/4", "OP01-025 x2, 3/4"), tray(mazzo))
        assertNull(mazzo.justEmptied.value)
    }

    @Test
    fun undoReturnsToTheTrayOnlyTheCopiesThatCouldBeTakenOut() = mazzoTest { mazzo ->
        own(mazzo, "OP01-025" to 1)
        repeat(3) { mazzo.putCardInTray("OP01-025") }
        runCurrent()
        mazzo.addTray()
        runCurrent()
        val copies = mazzo.collection.value!!.single().copiesByPrinting.single()
        repeat(3) { mazzo.removeOne(copies) }
        runCurrent()

        mazzo.undoEmptying()

        // The row stays at 0, as after taking away its last Copy.
        assertEquals(listOf("OP01-025 0/4"), collection(mazzo))
        assertEquals(listOf("OP01-025 x1, 1/4"), tray(mazzo))
        mazzo.addTray()
        assertEquals(listOf("OP01-025 1/4"), collection(mazzo))
    }

    @Test
    fun undoKeepsWhatWasPutInTheTrayAfterwards() = mazzoTest { mazzo ->
        mazzo.putCardInTray("OP01-025")
        runCurrent()
        mazzo.addTray()
        runCurrent()
        mazzo.putCardInTray("OP01-025")

        mazzo.undoEmptying()

        assertEquals(listOf("OP01-025 x2, 2/4"), tray(mazzo))
    }

    @Test
    fun undoBringsBackADiscardedTrayWithoutTouchingTheCollection() = mazzoTest { mazzo ->
        own(mazzo, "OP01-025" to 1)
        repeat(2) { mazzo.putCardInTray("OP01-025") }
        mazzo.putCardInTray("OP01-016")
        runCurrent()

        // The second tap finds an empty tray and must not lose what Undo would bring back.
        repeat(2) { mazzo.discardTray() }
        assertEquals(emptyList(), tray(mazzo))
        repeat(2) { mazzo.undoEmptying() }

        assertEquals(listOf("OP01-016 ? x1, 1/4", "OP01-025 x2, 3/4"), tray(mazzo))
        assertEquals(listOf("OP01-025 1/4"), collection(mazzo))
    }

    /** A test with a second Card that has several Printings. */
    private fun twoUndecidedTest(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        val another = """{"language": "en", "id": "OP10-016_p1", "card": "OP10-016", "product": "ROYAL BLOOD", "rarity": "Rare", "picture": "", "retired": false},"""
        val printings = "\"printings\": ["
        test(mazzo(database, parseCatalogue(testCatalogue.replace(printings, printings + another))))
        database.close()
    }

    /** One Copy of a Card with several Printings, four of another, and one that needs no choice. */
    private suspend fun TestScope.fillWithTwoUndecided(mazzo: Mazzo) {
        mazzo.putCardInTray("OP01-025")
        repeat(4) { mazzo.putCardInTray("OP01-016") }
        mazzo.putCardInTray("OP10-016")
        runCurrent()
    }

    /** Taps a Printing of the current row, by its place in the list. */
    private fun Mazzo.give(printing: Int, copies: Int = 1) {
        val current = choosing.value!!.current
        choose(current, current.row.printings[printing], copies)
    }

    /** As scanning does, which tells the Card but not the Printing. */
    private suspend fun Mazzo.putCardInTray(number: String) = putInTray(search(number).first().card)

    private fun TestScope.row(mazzo: Mazzo, number: String): TrayRow {
        runCurrent()
        return mazzo.tray.value.single { it.card.number == number }
    }

    /** The rows as the screen shows them, with `?` while the Printing is not chosen. */
    private fun TestScope.tray(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.tray.value.map {
            "${it.printing?.id ?: "${it.card.number} ?"} x${it.quantity}, ${it.total}" +
                if (it.isOverPlayset) " over" else ""
        }
    }

    private fun TestScope.collection(mazzo: Mazzo): List<String>? {
        runCurrent()
        return mazzo.collection.value?.map { "${it.card.number} ${it.total}" }
    }
}
