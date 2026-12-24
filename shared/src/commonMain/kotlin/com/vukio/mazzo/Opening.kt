package com.vukio.mazzo

/** What a Friend link has before the code. The Android manifest repeats it. */
const val FRIEND_LINK_START = "https://mazzo.vukio.dev/add/"

/** What opened Mazzo, when it asks for more than showing it. */
sealed interface Opening {
    /** The shortcut "Add cards". */
    data object AddCards : Opening

    /** The shortcut "New Deck". */
    data object NewDeck : Opening

    /** A Friend link, with its whole address. Not a data class: the same one opened twice is two. */
    class FriendLink(address: String) : Opening {
        /** Null if Mazzo does not share such an address, because anyone can send any. */
        val code = Regex("""${Regex.escape(FRIEND_LINK_START)}(MZ-[0-9A-HJKMNP-TV-Z]{5})""").matchEntire(address)?.groupValues?.get(1)
    }

    /** The [text] that another app shares, which may have a Deck. */
    data class SharedDeck(val text: String) : Opening
}
