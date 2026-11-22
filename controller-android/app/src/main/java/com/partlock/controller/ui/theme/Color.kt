package com.partlock.controller.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Liquid Glass Color Palettes for PartLock Controller.
 * Supports 4 persistent themes:
 * 1. Dark Purple (Default) - Obsidian-violet backdrop, neon purple/violet borders and glow
 * 2. Cyan - Deep oceanic backdrop, vibrant cyan glow
 * 3. Green - Dark emerald backdrop, emerald glow
 * 4. Red - Dark crimson backdrop, crimson/rose glow
 */
object LiquidGlassColorsDarkPurple {
    val Background = Color(0xFF0B0813)
    val SurfaceGlass = Color(0xA61E1432)        // rgba(30, 20, 50, 0.65)
    val SurfaceGlassLight = Color(0xBF322350)   // rgba(50, 35, 80, 0.75)
    val SurfaceGlassUltraLight = Color(0xCC463270)
    val Primary = Color(0xFFA855F7)            // Neon Purple (#A855F7)
    val PrimaryVariant = Color(0xFF8B5CF6)     // Violet (#8B5CF6)
    val AccentGlow = Color(0xFFA855F7)
    val AccentSubtle = Color(0x33A855F7)
    val BorderGradientStart = Color(0xFFA855F7)
    val BorderGradientEnd = Color(0x228B5CF6)
}

object LiquidGlassColorsCyan {
    val Background = Color(0xFF05131A)          // Deep oceanic backdrop (#05131A)
    val SurfaceGlass = Color(0xA60A2832)        // rgba(10, 40, 50, 0.65)
    val SurfaceGlassLight = Color(0xBF143C4B)   // rgba(20, 60, 75, 0.75)
    val SurfaceGlassUltraLight = Color(0xCC1E5064)
    val Primary = Color(0xFF06B6D4)            // Cyan (#06B6D4)
    val PrimaryVariant = Color(0xFF22D3EE)     // Vibrant Cyan (#22D3EE)
    val AccentGlow = Color(0xFF06B6D4)
    val AccentSubtle = Color(0x3306B6D4)
    val BorderGradientStart = Color(0xFF06B6D4)
    val BorderGradientEnd = Color(0x2222D3EE)
}

object LiquidGlassColorsGreen {
    val Background = Color(0xFF05170E)          // Dark emerald backdrop (#05170E)
    val SurfaceGlass = Color(0xA60A2D19)        // rgba(10, 45, 25, 0.65)
    val SurfaceGlassLight = Color(0xBF144628)   // rgba(20, 70, 40, 0.75)
    val SurfaceGlassUltraLight = Color(0xCC1E6037)
    val Primary = Color(0xFF10B981)            // Emerald (#10B981)
    val PrimaryVariant = Color(0xFF34D399)     // Mint Emerald (#34D399)
    val AccentGlow = Color(0xFF10B981)
    val AccentSubtle = Color(0x3310B981)
    val BorderGradientStart = Color(0xFF10B981)
    val BorderGradientEnd = Color(0x2234D399)
}

object LiquidGlassColorsRed {
    val Background = Color(0xFF170508)          // Dark crimson backdrop (#170508)
    val SurfaceGlass = Color(0xA62D0A14)        // rgba(45, 10, 20, 0.65)
    val SurfaceGlassLight = Color(0xBF461423)   // rgba(70, 20, 35, 0.75)
    val SurfaceGlassUltraLight = Color(0xCC601E32)
    val Primary = Color(0xFFF43F5E)            // Crimson / Rose (#F43F5E)
    val PrimaryVariant = Color(0xFFFB7185)     // Rose (#FB7185)
    val AccentGlow = Color(0xFFF43F5E)
    val AccentSubtle = Color(0x33F43F5E)
    val BorderGradientStart = Color(0xFFF43F5E)
    val BorderGradientEnd = Color(0x22FB7185)
}

object LiquidGlassCommonColors {
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFCBD5E1)
    val TextMuted = Color(0xFF94A3B8)
    val Success = Color(0xFF10B981)
    val Warning = Color(0xFFF59E0B)
    val Error = Color(0xFFEF4444)
    val Divider = Color(0x1FFFFFFF)
    val OverlayScrim = Color(0xD9000000)
}
