package com.vukio.mazzo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification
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

/** The same for one about Communities. */
const val OPEN_COMMUNITIES = "com.vukio.mazzo.OPEN_COMMUNITIES"

private const val FRIENDS_CHANNEL = "friends"
private const val TRADES_CHANNEL = "trades"
private const val COMMUNITIES_CHANNEL = "communities"
private const val REPORTS_CHANNEL = "reports"

/** Where a notification keeps its [PushKind]. */
private const val KIND = "com.vukio.mazzo.KIND"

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
        createChannel(FRIENDS_CHANNEL, R.string.friends)
        createChannel(TRADES_CHANNEL, R.string.trades)
        createChannel(COMMUNITIES_CHANNEL, R.string.communities)
        FirebaseMessaging.getInstance().register().addOnFailureListener { Log.w("Mazzo", "Firebase did not register this phone", it) }
    }

    /** With sound, and without popping up over the screen. */
    private fun createChannel(id: String, name: Int) = manager.createNotificationChannel(
        NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_DEFAULT)
    )

    /** Those from before the kind was noted have it at the start of their tag. */
    private fun kindOf(shown: StatusBarNotification): PushKind? {
        val kind = shown.notification.extras.getString(KIND) ?: shown.tag?.substringBefore(' ')
        return PushKind.entries.find { it.name == kind }
    }

    override fun shown(tag: String) = manager.activeNotifications.find { it.tag == tag }?.let(::kindOf)

    override fun show(tag: String, kind: PushKind, name: String, community: String, isRepeated: Boolean) {
        val (title, text) = when (kind) {
            PushKind.RequestReceived -> R.string.request_received to R.string.request_received_text
            PushKind.RequestAccepted -> R.string.request_accepted to R.string.request_accepted_text
            PushKind.TradeProposed -> R.string.trade_proposed to R.string.trade_proposed_text
            PushKind.TradeRecorded -> R.string.trade_recorded to R.string.trade_recorded_text
            PushKind.TradeChanged -> R.string.trade_changed to R.string.trade_changed_text
            PushKind.TradeAgreed -> R.string.trade_agreed to R.string.trade_agreed_text
            PushKind.TradeAccepted -> R.string.trade_accepted to R.string.trade_accepted_text
            PushKind.TradeDeclined -> R.string.trade_declined to R.string.trade_declined_text
            PushKind.TradeCancelled -> R.string.trade_cancelled to R.string.trade_cancelled_text
            PushKind.UndoRequested -> R.string.undo_requested to R.string.undo_requested_text
            PushKind.UndoAccepted -> R.string.undo_accepted to R.string.undo_accepted_text
            PushKind.JoinRequested -> R.string.join_requested to R.string.join_requested_text
            PushKind.JoinAccepted -> R.string.join_accepted to R.string.join_accepted_text
            PushKind.Report -> R.string.new_report to R.string.new_report_text
        }
        // Only now, so that no other player sees it in the settings of the phone.
        if (kind == PushKind.Report) createChannel(REPORTS_CHANNEL, R.string.reports)
        val (channel, action) = when (kind.part) {
            FriendsPart.Friends -> FRIENDS_CHANNEL to OPEN_FRIENDS
            FriendsPart.Trades -> TRADES_CHANNEL to OPEN_TRADES
            FriendsPart.Communities -> COMMUNITIES_CHANNEL to OPEN_COMMUNITIES
            // No part of Mazzo shows the Reports.
            null -> REPORTS_CHANNEL to null
        }
        val opening = Intent(action, null, context, MainActivity::class.java)
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.notification)
            .setContentTitle(
                context.getString(
                    title,
                    name.ifEmpty { context.getString(R.string.player_without_name) },
                    community.ifEmpty { context.getString(R.string.community_without_name) },
                )
            )
            .setContentText(context.getString(text))
            .setContentIntent(PendingIntent.getActivity(context, 0, opening, PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .setOnlyAlertOnce(isRepeated)
            .addExtras(Bundle().apply { putString(KIND, kind.name) })
            .build()
        manager.notify(tag, 0, notification)
    }

    override fun clear(kinds: Set<PushKind>) {
        for (shown in manager.activeNotifications) {
            // Android adds one of its own, without our tag, when it groups several.
            if (kindOf(shown) in kinds) manager.cancel(shown.tag, shown.id)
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
