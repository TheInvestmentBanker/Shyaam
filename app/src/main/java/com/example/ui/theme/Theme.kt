package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColorScheme = lightColorScheme(
    primary = PrimaryActionGreen,
    onPrimary = PureWhiteSurface,
    primaryContainer = SoftMint,
    onPrimaryContainer = PrimaryNaturalGreen,
    secondary = PrimaryNaturalGreen,
    onSecondary = PureWhiteSurface,
    secondaryContainer = SoftMint,
    onSecondaryContainer = PrimaryNaturalGreen,
    tertiary = FreshGreenAccent,
    onTertiary = PureWhiteSurface,
    background = WarmWhiteBackground,
    onBackground = PrimaryText,
    surface = PureWhiteSurface,
    onSurface = PrimaryText,
    surfaceVariant = WarmWhiteBackground,
    onSurfaceVariant = SecondaryText,
    outline = SoftBorder,
    error = StatusError,
    onError = PureWhiteSurface
)

private val DarkColorScheme = darkColorScheme(
    primary = FreshGreenAccentDark,
    onPrimary = BackgroundDark,
    primaryContainer = CardBackgroundDark,
    onPrimaryContainer = TextPrimaryDark,
    secondary = BrightGreenHighlight,
    onSecondary = BackgroundDark,
    secondaryContainer = CardBackgroundDark,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = FreshGreenAccent,
    onTertiary = BackgroundDark,
    background = BackgroundDark,
    onBackground = TextPrimaryDark,
    surface = SurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = CardBackgroundDark,
    onSurfaceVariant = TextSecondaryDark,
    outline = BorderDark,
    error = StatusError,
    onError = PureWhiteSurface
)

@Composable
fun ShyaamTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
