package com.vukio.mazzo

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberShare(): (text: String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { text ->
            val message = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            context.startActivity(Intent.createChooser(message, null))
        }
    }
}
