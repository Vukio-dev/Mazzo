package dev.vukio.mazzo

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** What scanning needs from the phone. */
interface Scanner {
    /** Shows what the camera sees and gives [onText] all the text it reads, with the time in milliseconds. */
    @Composable
    fun Camera(onText: (text: String, time: Long) -> Unit, modifier: Modifier)

    /** Tells the player that a card counted. */
    fun vibrate()
}

/** Asks for permission to use the camera. Null without it, or on a phone that cannot scan. */
@Composable
expect fun rememberScanner(): Scanner?

/** Opens the settings of the phone, to allow the camera there. Null on a phone that could not scan even then. */
@Composable
expect fun rememberCameraSettings(): (() -> Unit)?
