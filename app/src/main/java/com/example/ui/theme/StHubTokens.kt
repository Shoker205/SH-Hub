package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ThemeMode {
    OLED_BLACK,
    LIGHT,
    SYSTEM,
}

@Immutable
data class StHubColors(
    val isDark: Boolean,
    val background: Color,
    val surfaceLevel1: Color,
    val surfaceLevel2: Color,
    val surfaceLevel3: Color,
    val border: Color,
    val accent: Color,
    val accentMuted: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val inactive: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val info: Color,
    val infoContainer: Color,
)

val DarkStHubColors = StHubColors(
    isDark = true,
    background = OledBlack,
    surfaceLevel1 = OledSurfaceLevel1,
    surfaceLevel2 = OledSurfaceLevel2,
    surfaceLevel3 = OledSurfaceLevel3,
    border = OledBorder,
    accent = SlantRed,
    accentMuted = SlantRedMutedDark,
    onAccent = OledTextPrimary,
    textPrimary = OledTextPrimary,
    textSecondary = OledTextSecondary,
    inactive = OledInactive,
    success = SemanticSuccess,
    successContainer = SemanticSuccessDarkBg,
    warning = SemanticWarning,
    warningContainer = SemanticWarningDarkBg,
    info = SemanticInfo,
    infoContainer = SemanticInfoDarkBg,
)

val LightStHubColors = StHubColors(
    isDark = false,
    background = LightBackground,
    surfaceLevel1 = LightSurfaceLevel1,
    surfaceLevel2 = LightSurfaceLevel2,
    surfaceLevel3 = LightSurfaceLevel3,
    border = LightBorder,
    accent = SlantRed,
    accentMuted = SlantRedMutedLight,
    onAccent = Color.White,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    inactive = LightInactive,
    success = Color(0xFF199A52),
    successContainer = SemanticSuccessLightBg,
    warning = Color(0xFFC87D0A),
    warningContainer = SemanticWarningLightBg,
    info = Color(0xFF1976D2),
    infoContainer = SemanticInfoLightBg,
)

@Immutable
data class StHubSpacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
)

@Immutable
data class StHubRadii(
    val pill: RoundedCornerShape = RoundedCornerShape(50),
    val tag: RoundedCornerShape = RoundedCornerShape(8.dp),
    val control: RoundedCornerShape = RoundedCornerShape(12.dp),
    val card: RoundedCornerShape = RoundedCornerShape(16.dp),
    val panel: RoundedCornerShape = RoundedCornerShape(20.dp),
    val dialog: RoundedCornerShape = RoundedCornerShape(24.dp),
)

val LocalStHubColors = staticCompositionLocalOf { DarkStHubColors }
val LocalStHubSpacing = staticCompositionLocalOf { StHubSpacing() }
val LocalStHubRadii = staticCompositionLocalOf { StHubRadii() }
