package com.vukio.mazzo

import android.app.Application

class MazzoApplication : Application() {
    // Outside the activity, so that rotating the phone keeps it.
    val mazzo by lazy { openMazzo(this) }
}
