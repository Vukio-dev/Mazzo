package com.vukio.mazzo

/** What opened Mazzo, when it asks for more than showing it. */
sealed interface Opening {
    /** The shortcut "Add cards". */
    data object AddCards : Opening

    /** The shortcut "New Deck". */
    data object NewDeck : Opening
}
