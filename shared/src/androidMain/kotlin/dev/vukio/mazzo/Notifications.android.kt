package dev.vukio.mazzo

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

@Composable
actual fun AskForNotifications(isTime: Boolean, onAllowed: () -> Unit) {
    // Android 12 allows them without asking.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onAllowed() }
    LaunchedEffect(isTime) {
        if (!isTime) return@LaunchedEffect
        // What a sync brings may show a dialog a moment after it ends, which cancels this.
        delay(500.milliseconds)
        // Android would show it again to a player who closed it without an answer, or who refused it once.
        val asked = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
        if (asked.getBoolean("asked", false)) return@LaunchedEffect
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        // Not while the player is in another app, which would waste the only time.
        lifecycle.withResumed {
            asked.edit { putBoolean("asked", true) }
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
actual fun rememberNotificationSettings(): () -> Unit {
    val context = LocalContext.current
    return remember(context) {
        {
            val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            context.startActivity(settings)
        }
    }
}
