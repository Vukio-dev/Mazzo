package dev.vukio.mazzo

/** What a Friend link has before the code. The Android manifest repeats it. */
const val FRIEND_LINK_START = "https://mazzo.vukio.dev/add/"

/** What a Community link has before the code. The Android manifest repeats it. */
const val COMMUNITY_LINK_START = "https://mazzo.vukio.dev/join/"

private val friendLink = """${Regex.escape(FRIEND_LINK_START)}(MZ-[0-9A-HJKMNP-TV-Z]{5})"""
private val communityLink = """${Regex.escape(COMMUNITY_LINK_START)}(MC-[0-9A-HJKMNP-TV-Z]{8})"""

/** The code of the Friend link in what the player [typed] or pasted, whatever follows it, or else all of it for the server to read. */
internal fun friendCodeIn(typed: String) = codeIn(typed, friendLink)

/** Like [friendCodeIn], with a Community link. */
internal fun communityCodeIn(typed: String) = codeIn(typed, communityLink)

private fun codeIn(typed: String, link: String) = Regex("$link(?![0-9A-Za-z])").find(typed)?.groupValues?.get(1) ?: typed

/** What opened Mazzo, when it asks for more than showing it. */
sealed interface Opening {
    /** The shortcut "Add cards". */
    data object AddCards : Opening

    /** The shortcut "New Deck". */
    data object NewDeck : Opening

    /** A notification about Friends or requests. */
    data object Friends : Opening

    /** A notification about Trades. */
    data object Trades : Opening

    /** A notification about Communities. */
    data object Communities : Opening

    /** A Friend link or a Community link, with its whole address. Not a data class: the same one opened twice is two. */
    class Link(address: String) : Opening {
        /** Null if Mazzo does not share such an address, because anyone can send any. Some apps add a query. */
        val code = listOf(friendLink, communityLink)
            .firstNotNullOfOrNull { Regex("""$it(?:[?#].*)?""").matchEntire(address)?.groupValues?.get(1) }
    }

    /** The [text] that another app shares, which may have a Deck. */
    data class SharedDeck(val text: String) : Opening
}
