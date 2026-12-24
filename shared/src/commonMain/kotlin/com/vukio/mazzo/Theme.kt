package com.vukio.mazzo

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.gabarito
import org.jetbrains.compose.resources.Font

/** For what appears or answers to the player: it starts fast. */
val StrongEaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

/** For screens that rise from the bottom. */
val EaseDrawer = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

private val Marigold = Color(0xFFFFAE1F)
private val Ink = Color(0xFF33111C)
private val Paper = Color(0xFFFFF7EA)
private val Night = Color(0xFF1F0A11)
private val RaisedNight = Color(0xFF2F131D)

private val lightColors = lightColorScheme(
    primary = Marigold,
    onPrimary = Ink,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    // Sheets, menus and dialogs.
    surfaceContainerLow = Paper,
    surfaceContainer = Paper,
    surfaceContainerHigh = Paper,
    onSurface = Ink,
    onSurfaceVariant = Color(0xFF7A5A60),
    // Friends.
    secondary = Color(0xFF0F5F73),
    // What is left to buy.
    tertiary = Color(0xFFA3380F),
    outlineVariant = Ink.copy(alpha = 0.13f),
    // The bar.
    inverseSurface = Ink,
    inverseOnSurface = Paper,
    // The action of a message, which has the bar's colours.
    inversePrimary = Marigold,
)

private val darkColors = darkColorScheme(
    primary = Marigold,
    onPrimary = Ink,
    background = Night,
    onBackground = Paper,
    surface = Night,
    // Sheets, menus and dialogs, which without it would have no edge.
    surfaceContainerLow = RaisedNight,
    surfaceContainer = RaisedNight,
    surfaceContainerHigh = RaisedNight,
    onSurface = Paper,
    onSurfaceVariant = Color(0xFFC5A9A5),
    // Friends.
    secondary = Color(0xFF7FD0E3),
    // What is left to buy.
    tertiary = Color(0xFFFFA98A),
    outlineVariant = Paper.copy(alpha = 0.15f),
    // The bar.
    inverseSurface = Color(0xFF4A2230),
    inverseOnSurface = Paper,
    // The action of a message, which has the bar's colours.
    inversePrimary = Marigold,
)

@Composable
fun MazzoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColors else lightColors,
        typography = gabaritoTypography(),
        content = content,
    )
}

@Composable
private fun gabaritoTypography(): Typography {
    val gabarito = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold, FontWeight.ExtraBold)
            .map { Font(Res.font.gabarito, it) }
    )
    return with(Typography()) {
        Typography(
            displayLarge = displayLarge.copy(fontFamily = gabarito),
            displayMedium = displayMedium.copy(fontFamily = gabarito),
            displaySmall = displaySmall.copy(fontFamily = gabarito),
            headlineLarge = headlineLarge.copy(
                fontFamily = gabarito,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.02).em,
            ),
            headlineMedium = headlineMedium.copy(fontFamily = gabarito),
            // The title of a dialog.
            headlineSmall = headlineSmall.copy(fontFamily = gabarito, fontWeight = FontWeight.Bold),
            titleLarge = titleLarge.copy(fontFamily = gabarito),
            titleMedium = titleMedium.copy(fontFamily = gabarito),
            titleSmall = titleSmall.copy(fontFamily = gabarito),
            bodyLarge = bodyLarge.copy(fontFamily = gabarito, letterSpacing = 0.sp),
            bodyMedium = bodyMedium.copy(fontFamily = gabarito),
            bodySmall = bodySmall.copy(fontFamily = gabarito),
            labelLarge = labelLarge.copy(fontFamily = gabarito),
            labelMedium = labelMedium.copy(fontFamily = gabarito),
            labelSmall = labelSmall.copy(fontFamily = gabarito, letterSpacing = 0.sp),
        )
    }
}
