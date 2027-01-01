package dev.vukio.mazzo

import androidx.compose.runtime.Composable

/** How a phone gets pushes and shows them. It is Firebase on Android, and there is none on an iPhone yet. */
interface Notifications {
    /** Whether the phone lets Mazzo show any. */
    val areAllowed: Boolean

    /** Asks for the id that pushes to this phone need, which [Mazzo.registerPhone] gets later, if there is a connection. */
    fun register()

    /** The kind of what the notification with that [tag] says, or null if it is not showing. */
    fun shown(tag: String): PushKind?

    /**
     * Tells the player what the one with that [name] did, or what happened in that [community], in the place of the notification
     * with the same [tag] if there is one. It makes a sound unless it [isRepeated].
     */
    fun show(tag: String, kind: PushKind, name: String, community: String, isRepeated: Boolean)

    /** Takes away those of these [kinds] that are still showing. */
    fun clear(kinds: Set<PushKind>)

    /** Asks for the id of this phone to be deleted, if it has one. Without a connection it does nothing. Returns when it is over. */
    suspend fun unregister()
}

/** What a push can say. The server sends these names. Looking at its [part] of Friends clears it, if it has one. */
enum class PushKind(val part: FriendsPart?) {
    RequestReceived(FriendsPart.Friends),
    RequestAccepted(FriendsPart.Friends),
    TradeProposed(FriendsPart.Trades),
    TradeRecorded(FriendsPart.Trades),
    TradeChanged(FriendsPart.Trades),
    TradeAgreed(FriendsPart.Trades),
    TradeAccepted(FriendsPart.Trades),
    TradeDeclined(FriendsPart.Trades),

    /** Only if it was Agreed. */
    TradeCancelled(FriendsPart.Trades),
    UndoRequested(FriendsPart.Trades),
    UndoAccepted(FriendsPart.Trades),

    /** For whoever runs the Community. */
    JoinRequested(FriendsPart.Communities),

    /** For whoever asked. It does not say who accepted. */
    JoinAccepted(FriendsPart.Communities),

    /** A Report for the maintainer. It names nobody. */
    Report(null),
}

/**
 * Asks the player to allow notifications with the phone's own dialog when [isTime], only the first time and only where the
 * phone needs it.
 */
@Composable
expect fun AskForNotifications(isTime: Boolean, onAllowed: () -> Unit)

/** Opens the part of the phone's settings where the player allows or silences Mazzo's notifications. */
@Composable
expect fun rememberNotificationSettings(): () -> Unit
