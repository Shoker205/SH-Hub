package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val StHubDarkColorScheme = darkColorScheme(
    primary = SlantRed,
    onPrimary = OledTextPrimary,
    primaryContainer = SlantRedMutedDark,
    onPrimaryContainer = OledTextPrimary,
    secondary = OledTextPrimary,
    onSecondary = OledBlack,
    secondaryContainer = OledSurfaceLevel2,
    onSecondaryContainer = OledTextPrimary,
    tertiary = SemanticSuccess,
    onTertiary = OledBlack,
    tertiaryContainer = SemanticSuccessDarkBg,
    onTertiaryContainer = SemanticSuccess,
    background = OledBlack,
    onBackground = OledTextPrimary,
    surface = OledSurfaceLevel1,
    onSurface = OledTextPrimary,
    surfaceVariant = OledSurfaceLevel2,
    onSurfaceVariant = OledTextSecondary,
    surfaceContainerLowest = OledBlack,
    surfaceContainerLow = OledSurfaceLevel1,
    surfaceContainer = OledSurfaceLevel2,
    surfaceContainerHigh = OledSurfaceLevel3,
    surfaceContainerHighest = OledSurfaceLevel3,
    outline = OledBorder,
    outlineVariant = OledSurfaceLevel3,
    error = SlantRed,
    onError = OledTextPrimary,
)

private val StHubLightColorScheme = lightColorScheme(
    primary = SlantRed,
    onPrimary = LightSurfaceLevel1,
    primaryContainer = SlantRedMutedLight,
    onPrimaryContainer = SlantRed,
    secondary = LightTextPrimary,
    onSecondary = LightSurfaceLevel1,
    secondaryContainer = LightSurfaceLevel2,
    onSecondaryContainer = LightTextPrimary,
    tertiary = Color(0xFF199A52),
    onTertiary = LightSurfaceLevel1,
    tertiaryContainer = SemanticSuccessLightBg,
    onTertiaryContainer = Color(0xFF199A52),
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurfaceLevel1,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceLevel2,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightSurfaceLevel1,
    surfaceContainerLow = LightBackground,
    surfaceContainer = LightSurfaceLevel2,
    surfaceContainerHigh = LightSurfaceLevel3,
    surfaceContainerHighest = LightSurfaceLevel3,
    outline = LightBorder,
    outlineVariant = LightSurfaceLevel3,
    error = SlantRed,
    onError = LightSurfaceLevel1,
)

private val StHubShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

object StHubTheme {
    val colors: StHubColors
        @Composable get() = LocalStHubColors.current

    val spacing: StHubSpacing
        @Composable get() = LocalStHubSpacing.current

    val radii: StHubRadii
        @Composable get() = LocalStHubRadii.current
}

@Composable
fun StHubTheme(
    themeMode: ThemeMode = ThemeMode.OLED_BLACK,
    content: @Composable () -> Unit,
) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.OLED_BLACK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val tokens = if (useDarkTheme) DarkStHubColors else LightStHubColors
    val colorScheme = if (useDarkTheme) StHubDarkColorScheme else StHubLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDarkTheme
                controller.isAppearanceLightNavigationBars = !useDarkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalStHubColors provides tokens,
        LocalStHubSpacing provides StHubSpacing(),
        LocalStHubRadii provides StHubRadii(),
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = StHubTypography,
            shapes = StHubShapes,
            content = content,
        )
    }
}
