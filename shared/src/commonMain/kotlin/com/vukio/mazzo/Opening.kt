package com.vukio.mazzo

/** What opened Mazzo, when it asks for more than showing it. */
sealed interface Opening {
    /** The shortcut "Add cards". */
    data object AddCards : Opening

    /** The shortcut "New Deck". */
    data object NewDeck : Opening

    /** A Friend link, with its whole address. Not a data class: the same one opened twice is two. */
    class FriendLink(address: String) : Opening {
        /** Null if Mazzo does not share such an address, because anyone can send any. */
        val code = Regex("""https://mazzo\.vukio\.dev/add/(MZ-[0-9A-HJKMNP-TV-Z]{5})""").matchEntire(address)?.groupValues?.get(1)
    }

    /** The [text] that another app shares, which may have a Deck. */
    data class SharedDeck(val text: String) : Opening
}
