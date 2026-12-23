package com.vukio.mazzo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Everything the screens can show and do. Screens and tests both go through this. */
class Mazzo {
    /** How many Copies the player's Collection holds. */
    val ownedCopyCount: StateFlow<Int> = MutableStateFlow(0)

    private val _navigation = MutableStateFlow(Navigation())
    val navigation: StateFlow<Navigation> = _navigation.asStateFlow()

    /** Goes to where the player was in [tab], or to its first screen if they are already in it. */
    fun selectTab(tab: Tab) = _navigation.update { it.select(tab) }

    /** Opens [screen] inside the current tab. */
    fun open(screen: Screen) = _navigation.update { it.open(screen) }

    /** What the + does. */
    fun startAdding() = _navigation.update { it.copy(isAdding = true) }

    /** Closes the add screen, or else the last screen opened in the current tab. */
    fun goBack() = _navigation.update { it.back() }
}
