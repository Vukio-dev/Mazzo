package com.vukio.mazzo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking

/** What a tap on a notification about Friends or requests does. MainActivity reads it. */
const val OPEN_FRIENDS = "com.vukio.mazzo.OPEN_FRIENDS"

private const val FRIENDS_CHANNEL = "friends"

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
        // Each time, because the language may have changed. It keeps what the player chose for the channel.
        val name = context.getString(R.string.friends)
        // With sound, and without popping up over the screen.
        manager.createNotificationChannel(NotificationChannel(FRIENDS_CHANNEL, name, NotificationManager.IMPORTANCE_DEFAULT))
        FirebaseMessaging.getInstance().register().addOnFailureListener { Log.w("Mazzo", "Firebase did not register this phone", it) }
    }

    override fun show(kind: PushKind, name: String) {
        val (title, text) = when (kind) {
            PushKind.RequestReceived -> R.string.request_received to R.string.request_received_text
            PushKind.RequestAccepted -> R.string.request_accepted to R.string.request_accepted_text
        }
        val opening = Intent(OPEN_FRIENDS, null, context, MainActivity::class.java)
        val notification = Notification.Builder(context, FRIENDS_CHANNEL)
            .setSmallIcon(R.drawable.notification)
            .setContentTitle(context.getString(title, name))
            .setContentText(context.getString(text))
            .setContentIntent(PendingIntent.getActivity(context, 0, opening, PendingIntent.FLAG_IMMUTABLE))
            .build()
        // One for each kind and player.
        manager.notify("$kind $name", 0, notification)
    }
}
