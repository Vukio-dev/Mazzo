package com.vukio.mazzo

import androidx.compose.runtime.Composable

/** How a phone gets pushes and shows them. It is Firebase on Android, and there is none on an iPhone yet. */
interface Notifications {
    /** Whether the phone lets Mazzo show any. */
    val areAllowed: Boolean

    /** Asks for the id that pushes to this phone need, which [Mazzo.registerPhone] gets later, if there is a connection. */
    fun register()

    /** Tells the player what the one with that [name] did. */
    fun show(kind: PushKind, name: String)

    /** Takes away those of these [kinds] that are still showing. */
    fun clear(kinds: Set<PushKind>)

    /** Asks for the id of this phone to be deleted, if it has one. Without a connection it does nothing. Returns when it is over. */
    suspend fun unregister()
}

/** What a push can say. The server sends these names. */
enum class PushKind(val isAboutTrades: Boolean = false) {
    RequestReceived,
    RequestAccepted,
    TradeRecorded(isAboutTrades = true),
    TradeAccepted(isAboutTrades = true),
    UndoRequested(isAboutTrades = true),
    UndoAccepted(isAboutTrades = true),
}

/**
 * Asks the player to allow notifications with the phone's own dialog, only the first time that it is shown and only where
 * the phone needs it.
 */
@Composable
expect fun AskForNotifications(onAllowed: () -> Unit)

/** Opens the part of the phone's settings where the player allows or silences Mazzo's notifications. */
@Composable
expect fun rememberNotificationSettings(): () -> Unit
