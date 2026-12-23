package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

/** Opening a card at full width and moving between its Printings, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class LargeCardTest {
    @Test
    fun arrowsMoveBetweenPrintingsEachWithTheQuantityOwned() = mazzoTest { mazzo ->
        own(mazzo, "OP01-016_p1" to 2)
        // What the list shows does not matter.
        mazzo.browse(Browsing(text = "zoro"))

        mazzo.enlarge(printing(mazzo, "OP01-016"))
        assertEquals("Nami OP01-016 x0", shown(mazzo))
        assertNull(large(mazzo)?.previous)

        mazzo.enlarge(large(mazzo)!!.next!!)
        assertEquals("Nami OP01-016_p1 x2", shown(mazzo))
        // The retired one is not owned.
        assertNull(large(mazzo)?.next)

        mazzo.enlarge(large(mazzo)!!.previous!!)
        assertEquals("Nami OP01-016 x0", shown(mazzo))
    }

    @Test
    fun aRetiredPrintingIsThereWhileOwned() = mazzoTest { mazzo ->
        mazzo.enlarge(printing(mazzo, "OP01-016_p1"))
        val retired = large(mazzo)!!.printing.copy(id = "OP01-016_p2", product = "HEROINES", isRetired = true)
        mazzo.addPrinting(retired)

        assertEquals("OP01-016_p2", large(mazzo)?.next?.id)
    }

    @Test
    fun aClosedCardIsGone() = mazzoTest { mazzo ->
        mazzo.enlarge(printing(mazzo, "OP01-025"))
        assertEquals("Roronoa Zoro OP01-025 x0", shown(mazzo))

        mazzo.closeLarge()

        assertNull(large(mazzo))
    }

    private suspend fun printing(mazzo: Mazzo, id: String) =
        mazzo.search(id.substringBefore("_")).single { it.printing.id == id }.printing

    private fun TestScope.large(mazzo: Mazzo): LargeCard? {
        runCurrent()
        return mazzo.large.value
    }

    private fun TestScope.shown(mazzo: Mazzo) =
        large(mazzo)?.let { "${it.card.name} ${it.printing.id} x${it.quantity}" }
}
