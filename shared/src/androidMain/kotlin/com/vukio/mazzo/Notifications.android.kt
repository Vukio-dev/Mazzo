package com.vukio.mazzo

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

@Composable
actual fun AskForNotifications(onAllowed: () -> Unit) {
    // Android 12 allows them without asking.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onAllowed() }
    LaunchedEffect(Unit) {
        // Android would show it again to a player who closed it without an answer, or who refused it once.
        val asked = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
        if (asked.getBoolean("asked", false)) return@LaunchedEffect
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        asked.edit { putBoolean("asked", true) }
        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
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
