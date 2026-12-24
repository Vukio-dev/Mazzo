package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

/** Scanning at the app seam: the text that the camera reads and when it reads it, in milliseconds. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanningTest {
    @Test
    fun aCardIsRecognisedByItsTextWhenItsNumberIsMisreadAsAnother() = mazzoTest { mazzo ->
        mazzo.show(NAMI.replace("OP01-016", "OP01-025"), 0, 200)

        assertEquals(mapOf("OP01-016" to 1), scanned(mazzo))
    }

    @Test
    fun theNumberDecidesBetweenCardsWithTheSameText() = mazzoTest { mazzo ->
        mazzo.show(ZORO_WITHOUT_NUMBER + "SR OPO1-O25", 0, 200)
        mazzo.show(ZORO_WITHOUT_NUMBER + "P P-001", 5_000, 5_200)
        mazzo.show(ZORO_WITHOUT_NUMBER, 10_000, 10_200)

        assertEquals(mapOf("OP01-025" to 1, "P-001" to 1), scanned(mazzo))
    }

    @Test
    fun theNumberDecidesForACardWithAlmostNoText() = mazzoTest { mazzo ->
        mazzo.show("6000\nArlong\nL OP03-022", 0, 200)

        assertEquals(mapOf("OP03-022" to 1), scanned(mazzo))
    }

    @Test
    fun aNumberThatTheTextContradictsIsNotTrusted() = mazzoTest { mazzo ->
        mazzo.show("Rules of the tournament\nOP01-016", 0, 200)

        assertEquals(emptyMap(), scanned(mazzo))
    }

    @Test
    fun aNeighbouringCardThatPeeksIntoViewDoesNotCount() = mazzoTest { mazzo ->
        mazzo.show(NAMI + "\nArlong\nL OP03-022", 0, 200, 400, 600)

        assertEquals(mapOf("OP01-016" to 1), scanned(mazzo))
    }

    @Test
    fun aCardCountsOnlyWhenRecognisedTwiceWithinASecondAndAHalf() = mazzoTest { mazzo ->
        mazzo.show(NAMI, 0)
        assertEquals(emptyMap(), scanned(mazzo))

        mazzo.show(NAMI, 1_501)
        assertEquals(emptyMap(), scanned(mazzo))

        mazzo.show(NAMI, 3_001)
        assertEquals(mapOf("OP01-016" to 1), scanned(mazzo))
    }

    @Test
    fun aCardThatStaysInViewCountsOnceEvenIfSomeReadingsFail() = mazzoTest { mazzo ->
        mazzo.show(NAMI, 0, 200, 400)
        mazzo.show("", 600, 800)
        mazzo.show(NAMI, 1_400, 1_600, 2_600, 3_600)

        assertEquals(mapOf("OP01-016" to 1), scanned(mazzo))
    }

    @Test
    fun twoEqualCardsInARowCountTwiceWhenTheFirstLeavesForASecond() = mazzoTest { mazzo ->
        mazzo.show(NAMI, 0, 200)
        mazzo.show("", 400, 800, 1_200)
        mazzo.show(NAMI, 1_201, 1_400, 1_600)

        assertEquals(mapOf("OP01-016" to 2), scanned(mazzo))
    }

    @Test
    fun aCardLeftInFrontWhileThePlayerTypesDoesNotCountAgain() = mazzoTest { mazzo ->
        mazzo.show(NAMI, 0, 200)
        // The camera is closed for a while.
        mazzo.show(NAMI, 30_000, 30_200, 30_400)
        assertEquals(mapOf("OP01-016" to 1), scanned(mazzo))

        mazzo.show("", 30_600, 31_000, 31_401)
        mazzo.show(NAMI, 31_600, 31_800)
        assertEquals(mapOf("OP01-016" to 2), scanned(mazzo))
    }

    @Test
    fun thePlayerIsToldWhenACardInViewIsNotRecognised() = mazzoTest { mazzo ->
        val unreadable = "Blurred text of some card"
        fun isUnreadable(): Boolean {
            runCurrent()
            return mazzo.isUnreadable.value
        }

        mazzo.show(unreadable, 0, 1_000, 1_900)
        assertFalse(isUnreadable())
        mazzo.show(unreadable, 2_000)
        assertTrue(isUnreadable())
        mazzo.show("", 2_500)
        assertTrue(isUnreadable())
        mazzo.show("", 3_001)
        assertFalse(isUnreadable())

        mazzo.show(unreadable, 4_000, 5_000, 6_000)
        assertTrue(isUnreadable())
        mazzo.show(NAMI, 6_200)
        assertFalse(isUnreadable())
    }

    @Test
    fun anEmptyViewIsNotAnUnrecognisedCard() = mazzoTest { mazzo ->
        mazzo.show("", 0, 1_000, 2_000, 3_000)
        mazzo.show("Blurred text of some card", 4_000)
        runCurrent()

        assertFalse(mazzo.isUnreadable.value)
    }

    @Test
    fun openingTheCameraAgainStartsAfresh() = mazzoTest { mazzo ->
        mazzo.show("Blurred text of some card", 0, 1_000, 2_000, 60_000)
        runCurrent()

        assertFalse(mazzo.isUnreadable.value)
    }

    @Test
    fun theLastCardScannedIsAtTheTopOfTheTray() = mazzoTest { mazzo ->
        fun order() = scanned(mazzo).keys.toList()
        val arlong = "6000\nArlong\nL OP03-022"

        mazzo.show(NAMI, 0, 200)
        mazzo.show(arlong, 400, 600)
        assertEquals(listOf("OP03-022", "OP01-016"), order())

        // One more by hand does not move the row under the finger.
        mazzo.addOne(mazzo.tray.value.last())
        assertEquals(listOf("OP03-022", "OP01-016"), order())

        mazzo.show("", 1_300)
        mazzo.show(NAMI, 2_000, 2_200)
        assertEquals(listOf("OP01-016", "OP03-022"), order())

        // The right Card takes the place where the player looks.
        mazzo.replace(mazzo.tray.value.last(), mazzo.search("luffy").single())
        assertEquals(listOf("OP10-016", "OP01-016"), order())
    }

    @Test
    fun aScannedCopyGoesToTheRowWithoutAChosenPrinting() = mazzoTest { mazzo ->
        fun rowsThatTakeScanned(): List<Pair<String?, Int>> {
            runCurrent()
            return mazzo.tray.value.filter { it.takesScanned }.map { it.printing?.id to it.quantity }
        }

        mazzo.putInTray(mazzo.search("OP01-016").first { it.printing.id == "OP01-016" })
        assertEquals(emptyList(), rowsThatTakeScanned())
        mazzo.show(NAMI, 0, 200)
        assertEquals(listOf<Pair<String?, Int>>(null to 1), rowsThatTakeScanned())

        // Nothing to choose, so its only Printing takes them.
        mazzo.show("6000\nArlong\nL OP03-022", 400, 600)
        assertEquals(listOf("OP03-022" to 1, null to 1), rowsThatTakeScanned())
    }

    @Test
    fun aWrongCardIsReplacedKeepingItsQuantity() = mazzoTest { mazzo ->
        val right = mazzo.search("arlong").single()
        mazzo.show(NAMI, 0, 200)
        runCurrent()
        val wrong = mazzo.tray.value.single()
        mazzo.addOne(wrong)

        // The row that the screen still shows has one Copy less.
        mazzo.replace(wrong, right)

        assertEquals(mapOf("OP03-022" to 2), scanned(mazzo))
        assertEquals("OP03-022", mazzo.tray.value.single().printing?.id)
    }

    @Test
    fun aWrongCardReplacedWithOneAlreadyInTheTrayJoinsIt() = mazzoTest { mazzo ->
        val right = mazzo.search("arlong").single()
        mazzo.putInTray(right)
        mazzo.show(NAMI, 0, 200)
        runCurrent()

        mazzo.replace(mazzo.tray.value.first { it.card.number == "OP01-016" }, right)

        assertEquals(mapOf("OP03-022" to 2), scanned(mazzo))
    }

    /** Reads [text] at each of [times]. */
    private fun Mazzo.show(text: String, vararg times: Long) = times.forEach { read(text, it) }

    private fun TestScope.scanned(mazzo: Mazzo): Map<String, Int> {
        runCurrent()
        return mazzo.tray.value.associate { it.card.number to it.quantity }
    }
}

/** As the camera reads it, with some letters wrong. */
private const val NAMI = """2000
[On Play] Look at 5 cards from the t0p of your deck;
reveal up to 1 {Straw Hat Crew} type card other than
[Nami] and add it to your hand. Then, piace the rest
at the bottom of your deck in any 0rder.
NAMI
Straw Hat Crew
R OP01-016"""

private const val ZORO_WITHOUT_NUMBER = """5000
[Rush] (This card can attack on the turn in which
it is played.)
RORONOA ZORO
Supernovas/Straw Hat Crew
"""
