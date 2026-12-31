package dev.vukio.mazzo

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

@Composable
actual fun FullScreenDialog(onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val isDark = isSystemInDarkTheme()
        // A dialog has its own window, which does not take the look of the bars from the activity's.
        SideEffect {
            val window = (view.parent as DialogWindowProvider).window
            WindowCompat.enableEdgeToEdge(window)
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
        content()
    }
}

// Otherwise the system only moves the window, and leaves the buttons behind the keyboard.
actual val aboveKeyboard = DialogProperties(decorFitsSystemWindows = false)
