package dev.vukio.mazzo

import androidx.compose.runtime.Composable

/** The iPhone version has no notifications yet: they need a paid Apple account. */
@Composable
actual fun AskForNotifications(isTime: Boolean, onAllowed: () -> Unit) {}

@Composable
actual fun rememberNotificationSettings(): () -> Unit = {}
