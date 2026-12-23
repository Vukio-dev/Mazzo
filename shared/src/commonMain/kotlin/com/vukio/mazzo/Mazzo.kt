package com.vukio.mazzo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Everything the screens can show and do. Screens and tests both go through this. */
class Mazzo {
    /** How many Copies the player's Collection holds. */
    val ownedCopyCount: StateFlow<Int> = MutableStateFlow(0)
}
