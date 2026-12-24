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
    fun theTrayCannotBeAddedUntilEveryRowHasAPrinting() = mazzoTest { mazzo ->
        mazzo.startAdding()
        mazzo.putCardInTray("OP01-025")
        mazzo.putCardInTray("OP01-016")
        runCurrent()

        mazzo.addTray()

        assertEquals(listOf("OP01-016 ? x1, 1/4", "OP01-025 x1, 1/4"), tray(mazzo))
        assertEquals(emptyList(), collection(mazzo))
        assertTrue(mazzo.navigation.value.isAdding)

        mazzo.chooseOriginal(row(mazzo, "OP01-016"), copies = 1)
        runCurrent()
        mazzo.addTray()

        assertEquals(listOf("OP01-016 1/4", "OP01-025 1/4"), collection(mazzo))
        assertFalse(mazzo.navigation.value.isAdding)
    }

    @Test
    fun theCopiesOfOneRowCanBeSplitAmongPrintings() = mazzoTest { mazzo ->
        repeat(3) { mazzo.putCardInTray("OP01-016") }
        val undecided = row(mazzo, "OP01-016")
        val (original, alternate) = undecided.printings

        mazzo.choose(undecided, alternate, copies = 1)
        assertEquals(listOf("OP01-016 ? x2, 3/4", "OP01-016_p1 x1, 3/4"), tray(mazzo))

        // Asking for more Copies than the row has left moves only those.
        mazzo.choose(undecided, original, copies = 3)
        assertEquals(listOf("OP01-016 x2, 3/4", "OP01-016_p1 x1, 3/4"), tray(mazzo))

        // A Printing already chosen can be corrected, and joins the row that has the right one.
        mazzo.choose(mazzo.tray.value.first(), alternate, copies = 2)
        assertEquals(listOf("OP01-016_p1 x3, 3/4"), tray(mazzo))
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
        val undecided = row(mazzo, "OP01-016")
        mazzo.choose(undecided, undecided.printings.last(), copies = 1)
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
        repeat(2) { mazzo.putCardInTray("OP01-016") }
        val undecided = row(mazzo, "OP01-016")
        mazzo.choose(undecided, undecided.printings.last(), copies = 1)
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
