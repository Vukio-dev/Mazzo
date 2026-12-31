package dev.vukio.mazzo

/** Anything that can fill the space above the bar. */
interface Screen

/** A tab of the bar, which is also its own first screen. */
enum class Tab : Screen { Collection, Decks, Friends, Profile }

/** The list of what is on the way. */
object OpenOnTheWay : Screen

/** The parts of the first screen of Friends. */
enum class FriendsPart { Friends, Trades, Communities }

/** Where the player is, and where they were in every other tab. */
data class Navigation(
    val tab: Tab = Tab.Collection,
    /** The add screen covers everything, bar included. */
    val isAdding: Boolean = false,
    /** Whether the name of a new Deck is being asked, over the screen. The add screen hides it. */
    val isNamingDeck: Boolean = false,
    val friendsPart: FriendsPart = FriendsPart.Friends,
    private val opened: Map<Tab, List<Screen>> = emptyMap(),
) {
    val screen: Screen get() = opened[tab]?.lastOrNull() ?: tab

    /** While adding cards or recording a Trade there is only the way back. */
    val hasBar: Boolean get() = !isAdding && screen !is OpenTrade
    val canGoBack: Boolean get() = isAdding || opened[tab].orEmpty().isNotEmpty()

    /** Whether [screen] is showing or is behind another one, in any tab. */
    fun isOpen(screen: Screen) = opened.values.any { screen in it }

    internal fun select(tapped: Tab) =
        if (tapped == tab) copy(opened = opened + (tab to opened[tab].orEmpty().dropLastWhile { it != tab })) else copy(tab = tapped)

    /** Unlike [select], it never goes to another screen that was open there. */
    internal fun openFriends(part: FriendsPart) =
        copy(tab = Tab.Friends, friendsPart = part, opened = opened - Tab.Friends)

    /** Goes to one part of the first screen of Friends. Unlike [openFriends], a Trade being filled in there stays behind it. */
    internal fun openFriendsOverTrade(part: FriendsPart): Navigation {
        val behind = opened[Tab.Friends].orEmpty().dropLastWhile { it !is OpenTrade }
        return copy(
            tab = Tab.Friends,
            isAdding = false,
            isNamingDeck = false,
            friendsPart = part,
            opened = opened + (Tab.Friends to if (behind.isEmpty()) behind else behind + Tab.Friends),
        )
    }

    /** Goes to the list of Decks, unless a Trade is being filled in there, and asks for the name of a new one. */
    internal fun nameDeck() = copy(
        tab = Tab.Decks,
        isAdding = false,
        isNamingDeck = true,
        opened = if (opened[Tab.Decks].orEmpty().any { it is OpenTrade }) opened else opened - Tab.Decks,
    )

    internal fun open(screen: Screen) =
        copy(opened = opened + (tab to opened[tab].orEmpty() + screen))

    /** Opens [trade] and closes any other in every tab, with the first screen of Friends that [openFriendsOverTrade] put over it. */
    internal fun startTrade(trade: OpenTrade) =
        copy(opened = opened.mapValues { (_, screens) -> screens.filter { it !is OpenTrade && it !is Tab } }).open(trade)

    /** Puts [next] where [trade] is, if it is still open. */
    internal fun replaceTrade(trade: OpenTrade, next: OpenTrade) =
        copy(opened = opened.mapValues { (_, screens) -> screens.map { if (it == trade) next else it } })

    /** Takes [screen] away from every tab. */
    internal fun close(screen: Screen) = copy(opened = opened.mapValues { (_, screens) -> screens.filter { it != screen } })

    internal fun back() =
        if (isAdding) copy(isAdding = false)
        else copy(opened = opened + (tab to opened[tab].orEmpty().dropLast(1)))
}
