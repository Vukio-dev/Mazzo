package com.vukio.mazzo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberShare(): (text: String) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    return remember(context, activity) {
        { text ->
            val message = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            val menu = Intent.createChooser(message, null)
            // The player does not send things to themselves.
            activity?.let { menu.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(it.componentName)) }
            context.startActivity(menu)
        }
    }
}

@Composable
actual fun rememberCopy(): (text: String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { text -> context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text)) }
    }
}
