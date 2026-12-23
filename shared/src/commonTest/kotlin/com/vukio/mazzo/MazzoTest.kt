package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals

/** The app seam: tests use [Mazzo] the way the screens do, and check what a player would see. */
class MazzoTest {
    @Test
    fun aNewPlayerOwnsNoCopies() {
        val mazzo = Mazzo()

        assertEquals(0, mazzo.ownedCopyCount.value)
    }
}
