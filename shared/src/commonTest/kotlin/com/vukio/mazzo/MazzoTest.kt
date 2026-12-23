package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The app seam: tests use [Mazzo] the way the screens do, and check what a player would see. */
class MazzoTest {
    @Test
    fun aNewPlayerOwnsNoCopies() {
        val mazzo = Mazzo()

        assertEquals(0, mazzo.ownedCopyCount.value)
    }

    @Test
    fun theAppOpensOnCollection() {
        assertEquals(Tab.Collection, Mazzo().navigation.value.screen)
    }

    @Test
    fun eachTabRemembersWhereThePlayerWas() {
        val mazzo = Mazzo()
        mazzo.selectTab(Tab.Decks)
        mazzo.open(ADeck)

        mazzo.selectTab(Tab.Profile)
        assertEquals(Tab.Profile, mazzo.navigation.value.screen)

        mazzo.selectTab(Tab.Decks)
        assertEquals(ADeck, mazzo.navigation.value.screen)
    }

    @Test
    fun aSecondTapOnATabGoesToItsFirstScreen() {
        val mazzo = Mazzo()
        mazzo.selectTab(Tab.Decks)
        mazzo.open(ADeck)

        mazzo.selectTab(Tab.Decks)

        assertEquals(Tab.Decks, mazzo.navigation.value.screen)
    }

    @Test
    fun closingTheAddScreenReturnsToThePreviousScreen() {
        val mazzo = Mazzo()
        mazzo.selectTab(Tab.Decks)
        mazzo.open(ADeck)

        mazzo.startAdding()
        assertTrue(mazzo.navigation.value.isAdding)

        mazzo.goBack()
        assertFalse(mazzo.navigation.value.isAdding)
        assertEquals(ADeck, mazzo.navigation.value.screen)
    }

    @Test
    fun goingBackLeavesAScreenInsideATabButNeverTheTabItself() {
        val mazzo = Mazzo()
        mazzo.selectTab(Tab.Decks)
        mazzo.open(ADeck)
        assertTrue(mazzo.navigation.value.canGoBack)

        mazzo.goBack()
        assertEquals(Tab.Decks, mazzo.navigation.value.screen)
        assertFalse(mazzo.navigation.value.canGoBack)

        mazzo.goBack()
        assertEquals(Tab.Decks, mazzo.navigation.value.screen)
    }

    /** Stands for any screen inside a tab. */
    private data object ADeck : Screen
}
