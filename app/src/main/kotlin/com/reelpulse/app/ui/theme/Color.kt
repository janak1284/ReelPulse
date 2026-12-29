package com.reelpulse.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Minimalist, borderless editorial utility color tokens (DESIGN.md).
 * Strict monochrome ink + single restrained vermilion/coral accent.
 * Zero green/amber/red traffic-light rainbow.
 */
@Immutable
data class ReelPulseColors(
    val bgCanvas: Color,
    val surfaceElevated: Color,
    val surfacePrimary: Color,
    val surfaceSecondary: Color,
    val surfacePressed: Color,
    val dividerHairline: Color,
    val borderSubtle: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val brandPrimary: Color,
    val onBrandPrimary: Color,
    val accent: Color,
    val statusHealthy: Color,
    val statusHealthyBg: Color,
    val statusWarning: Color,
    val statusWarningBg: Color,
    val statusAlert: Color,
    val statusAlertBg: Color,
    val statusInfo: Color,
    val statusInfoBg: Color,
    val isDark: Boolean,
)

val DarkReelPulseColors = ReelPulseColors(
    bgCanvas = Color(0xFF09090B),
    surfaceElevated = Color(0xFF141417),
    surfacePrimary = Color(0xFF141417),
    surfaceSecondary = Color(0xFF1B1B1F),
    surfacePressed = Color(0xFF222226),
    dividerHairline = Color(0xFF222226),
    borderSubtle = Color(0xFF222226),
    borderStrong = Color(0xFF34343B),
    textPrimary = Color(0xFFF4F4F5),
    textSecondary = Color(0xFF8E8E93),
    textMuted = Color(0xFF52525B),
    brandPrimary = Color(0xFFF4F4F5),
    onBrandPrimary = Color(0xFF09090B),
    accent = Color(0xFFE5484D),
    // Backwards-compatible aliases locked to monochrome + single coral accent
    statusHealthy = Color(0xFFF4F4F5),
    statusHealthyBg = Color(0xFF1B1B1F),
    statusWarning = Color(0xFFE5484D),
    statusWarningBg = Color(0xFF1B1B1F),
    statusAlert = Color(0xFFE5484D),
    statusAlertBg = Color(0xFF1B1B1F),
    statusInfo = Color(0xFF8E8E93),
    statusInfoBg = Color(0xFF1B1B1F),
    isDark = true,
)

val LightReelPulseColors = ReelPulseColors(
    bgCanvas = Color(0xFFFAF9F7),
    surfaceElevated = Color(0xFFF1EFEA),
    surfacePrimary = Color(0xFFF1EFEA),
    surfaceSecondary = Color(0xFFEAE7E1),
    surfacePressed = Color(0xFFE0DDD6),
    dividerHairline = Color(0xFFE5E5E0),
    borderSubtle = Color(0xFFE5E5E0),
    borderStrong = Color(0xFFD0D0CA),
    textPrimary = Color(0xFF111113),
    textSecondary = Color(0xFF6E6E73),
    textMuted = Color(0xFFA1A1AA),
    brandPrimary = Color(0xFF111113),
    onBrandPrimary = Color(0xFFFAF9F7),
    accent = Color(0xFFD9383E),
    // Backwards-compatible aliases locked to monochrome + single coral accent
    statusHealthy = Color(0xFF111113),
    statusHealthyBg = Color(0xFFEAE7E1),
    statusWarning = Color(0xFFD9383E),
    statusWarningBg = Color(0xFFEAE7E1),
    statusAlert = Color(0xFFD9383E),
    statusAlertBg = Color(0xFFEAE7E1),
    statusInfo = Color(0xFF6E6E73),
    statusInfoBg = Color(0xFFEAE7E1),
    isDark = false,
)

val LocalReelPulseColors = staticCompositionLocalOf { DarkReelPulseColors }
