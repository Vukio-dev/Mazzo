package dev.vukio.mazzo

import androidx.room3.Room

actual fun inMemoryDatabase() = Room.inMemoryDatabaseBuilder<MazzoDatabase>()
