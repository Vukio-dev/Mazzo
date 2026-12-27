package com.vukio.mazzo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    private val mazzo get() = (application as MazzoApplication).mazzo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Android gives the same intent again when it recreates the activity or reopens it from Recents.
        val isRepeated = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!isRepeated) handle(intent)
        setContent { App(mazzo) }
    }

    /** What opens Mazzo while it is already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** The only place that reads what opened Mazzo. */
    private fun handle(intent: Intent) {
        val opening = when (intent.action) {
            "com.vukio.mazzo.ADD_CARDS" -> Opening.AddCards
            "com.vukio.mazzo.NEW_DECK" -> Opening.NewDeck
            OPEN_FRIENDS -> Opening.Friends
            OPEN_TRADES -> Opening.Trades
            OPEN_COMMUNITIES -> Opening.Communities
            Intent.ACTION_VIEW -> Opening.FriendLink(intent.dataString ?: return)
            // Never the image or file that may come with the text.
            Intent.ACTION_SEND -> Opening.SharedDeck(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty())
            else -> return
        }
        mazzo.handle(opening)
    }
}
