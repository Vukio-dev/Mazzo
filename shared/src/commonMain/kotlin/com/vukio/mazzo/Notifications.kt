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
}

/** What a push can say. The server sends these names. */
enum class PushKind { RequestReceived, RequestAccepted }

/**
 * Asks the player to allow notifications with the phone's own dialog, only the first time that it is shown and only where
 * the phone needs it.
 */
@Composable
expect fun AskForNotifications(onAllowed: () -> Unit)
