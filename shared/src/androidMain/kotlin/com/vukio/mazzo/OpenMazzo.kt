package com.vukio.mazzo

import android.content.Context
import androidx.room3.Room

fun openMazzo(context: Context): Mazzo =
    openMazzo(Room.databaseBuilder<MazzoDatabase>(context, "mazzo.db"), connection(context))
