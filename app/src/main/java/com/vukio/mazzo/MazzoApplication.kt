package com.vukio.mazzo

import android.app.Application
import com.google.firebase.FirebaseApp

class MazzoApplication : Application() {
    // Outside the activity, so that rotating the phone keeps it.
    val mazzo by lazy {
        // A build without the Firebase values has no notifications.
        openMazzo(this, if (FirebaseApp.getApps(this).isEmpty()) null else AndroidNotifications(this))
    }
}
