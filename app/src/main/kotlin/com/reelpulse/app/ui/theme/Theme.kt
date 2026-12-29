package com.reelpulse.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import com.reelpulse.app.domain.model.ThemeMode

private fun ReelPulseColors.toMaterialColorScheme(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = brandPrimary,
        onPrimary = onBrandPrimary,
        primaryContainer = statusHealthyBg,
        onPrimaryContainer = statusHealthy,
        secondary = statusInfo,
        onSecondary = onBrandPrimary,
        secondaryContainer = statusInfoBg,
        onSecondaryContainer = statusInfo,
        tertiary = statusWarning,
        onTertiary = onBrandPrimary,
        tertiaryContainer = statusWarningBg,
        onTertiaryContainer = statusWarning,
        error = statusAlert,
        onError = onBrandPrimary,
        errorContainer = statusAlertBg,
        onErrorContainer = statusAlert,
        background = bgCanvas,
        onBackground = textPrimary,
        surface = surfacePrimary,
        onSurface = textPrimary,
        surfaceVariant = surfaceSecondary,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = bgCanvas,
        surfaceContainerLow = surfacePrimary,
        surfaceContainer = surfacePrimary,
        surfaceContainerHigh = surfaceSecondary,
        surfaceContainerHighest = surfacePressed,
        outline = borderStrong,
        outlineVariant = borderSubtle,
    )
} else {
    lightColorScheme(
        primary = brandPrimary,
        onPrimary = onBrandPrimary,
        primaryContainer = statusHealthyBg,
        onPrimaryContainer = statusHealthy,
        secondary = statusInfo,
        onSecondary = onBrandPrimary,
        secondaryContainer = statusInfoBg,
        onSecondaryContainer = statusInfo,
        tertiary = statusWarning,
        onTertiary = onBrandPrimary,
        tertiaryContainer = statusWarningBg,
        onTertiaryContainer = statusWarning,
        error = statusAlert,
        onError = onBrandPrimary,
        errorContainer = statusAlertBg,
        onErrorContainer = statusAlert,
        background = bgCanvas,
        onBackground = textPrimary,
        surface = surfacePrimary,
        onSurface = textPrimary,
        surfaceVariant = surfaceSecondary,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = bgCanvas,
        surfaceContainerLow = surfacePrimary,
        surfaceContainer = surfacePrimary,
        surfaceContainerHigh = surfaceSecondary,
        surfaceContainerHighest = surfacePressed,
        outline = borderStrong,
        outlineVariant = borderSubtle,
    )
}

object ReelPulseTheme {
    val colors: ReelPulseColors
        @Composable
        @ReadOnlyComposable
        get() = LocalReelPulseColors.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalReelPulseColors.current.isDark
}

@Composable
fun ReelPulseTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    darkThemeOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = darkThemeOverride ?: when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (useDark) DarkReelPulseColors else LightReelPulseColors

    CompositionLocalProvider(LocalReelPulseColors provides colors) {
        MaterialTheme(
            colorScheme = colors.toMaterialColorScheme(),
            typography = ReelPulseTypography,
            content = content,
        )
    }
}
