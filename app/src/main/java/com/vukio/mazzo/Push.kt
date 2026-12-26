package com.vukio.mazzo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.installations.FirebaseInstallations
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** What a tap on a notification about Friends or requests does. MainActivity reads it. */
const val OPEN_FRIENDS = "com.vukio.mazzo.OPEN_FRIENDS"

/** The same for one about Trades. */
const val OPEN_TRADES = "com.vukio.mazzo.OPEN_TRADES"

private const val FRIENDS_CHANNEL = "friends"
private const val TRADES_CHANNEL = "trades"

/** What Firebase calls, also with Mazzo closed. Never on the main thread, and Android may close Mazzo when they return. */
class PushService : FirebaseMessagingService() {
    private val mazzo get() = (application as MazzoApplication).mazzo

    override fun onRegistered(installationId: String) = runBlocking { mazzo.registerPhone(installationId) }

    override fun onMessageReceived(message: RemoteMessage) = runBlocking { mazzo.receive(message.data) }
}

/** Firebase, and the notifications of Android in the language that it uses for Mazzo. */
class AndroidNotifications(private val context: Context) : Notifications {
    private val manager = context.getSystemService(NotificationManager::class.java)

    override val areAllowed get() = manager.areNotificationsEnabled()

    override fun register() {
        // Each time, because the language may have changed. It keeps what the player chose for each channel.
        for ((channel, name) in listOf(FRIENDS_CHANNEL to R.string.friends, TRADES_CHANNEL to R.string.trades)) {
            // With sound, and without popping up over the screen.
            manager.createNotificationChannel(
                NotificationChannel(channel, context.getString(name), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        FirebaseMessaging.getInstance().register().addOnFailureListener { Log.w("Mazzo", "Firebase did not register this phone", it) }
    }

    override fun show(kind: PushKind, name: String) {
        val (title, text) = when (kind) {
            PushKind.RequestReceived -> R.string.request_received to R.string.request_received_text
            PushKind.RequestAccepted -> R.string.request_accepted to R.string.request_accepted_text
            PushKind.TradeRecorded -> R.string.trade_recorded to R.string.trade_recorded_text
            PushKind.TradeAccepted -> R.string.trade_accepted to R.string.trade_accepted_text
            PushKind.UndoRequested -> R.string.undo_requested to R.string.undo_requested_text
            PushKind.UndoAccepted -> R.string.undo_accepted to R.string.undo_accepted_text
        }
        val opening = Intent(if (kind.isAboutTrades) OPEN_TRADES else OPEN_FRIENDS, null, context, MainActivity::class.java)
        val notification = Notification.Builder(context, if (kind.isAboutTrades) TRADES_CHANNEL else FRIENDS_CHANNEL)
            .setSmallIcon(R.drawable.notification)
            .setContentTitle(context.getString(title, name))
            .setContentText(context.getString(text))
            .setContentIntent(PendingIntent.getActivity(context, 0, opening, PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            // One that replaces another makes no sound.
            .setOnlyAlertOnce(true)
            .build()
        // One for each kind and player.
        manager.notify("$kind $name", 0, notification)
    }

    override fun clear(kinds: Set<PushKind>) {
        for (shown in manager.activeNotifications) {
            // Android adds one of its own, without our tag, when it groups several.
            val tag = shown.tag ?: continue
            if (kinds.any { tag.startsWith("$it ") }) manager.cancel(tag, shown.id)
        }
    }

    override suspend fun unregister() {
        withContext(Dispatchers.IO) {
            try {
                // Not `unregister` of Firebase Messaging, which leaves the id with Google.
                Tasks.await(FirebaseInstallations.getInstance().delete())
            } catch (e: ExecutionException) {
                Log.w("Mazzo", "Google did not delete the id of this phone", e)
            }
        }
    }
}
