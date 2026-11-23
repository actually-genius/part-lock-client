package com.partlock.unified.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class AppTheme(val id: String, val displayName: String) {
    DARK_PURPLE("DARK_PURPLE", "Dark Purple"),
    CYAN("CYAN", "Cyan"),
    GREEN("GREEN", "Green"),
    RED("RED", "Red");

    companion object {
        fun fromString(value: String?): AppTheme {
            return entries.firstOrNull {
                it.name.equals(value, ignoreCase = true) || it.id.equals(value, ignoreCase = true)
            } ?: DARK_PURPLE
        }
    }
}

/**
 * Liquid Glass design tokens for colors, surface elevations, and dynamic glass gradients.
 */
data class LiquidGlassColors(
    val theme: AppTheme,
    val background: Color,
    val surfaceGlass: Color,
    val surfaceGlassLight: Color,
    val surfaceGlassUltraLight: Color,
    val primary: Color,
    val primaryVariant: Color,
    val accentGlow: Color,
    val accentSubtle: Color,
    val borderGradientStart: Color,
    val borderGradientEnd: Color,
    val textPrimary: Color = LiquidGlassCommonColors.TextPrimary,
    val textSecondary: Color = LiquidGlassCommonColors.TextSecondary,
    val textMuted: Color = LiquidGlassCommonColors.TextMuted,
    val success: Color = LiquidGlassCommonColors.Success,
    val warning: Color = LiquidGlassCommonColors.Warning,
    val error: Color = LiquidGlassCommonColors.Error,
    val divider: Color = LiquidGlassCommonColors.Divider
) {
    val backdrop: Color get() = background
    val danger: Color get() = error
    val textTertiary: Color get() = textMuted
    val borderGlass: Color get() = borderGradientStart.copy(alpha = 0.4f)
    val glassCardBackdrop: Color get() = surfaceGlass

    val backgroundBrush: Brush
        get() = Brush.verticalGradient(
            colors = listOf(
                background,
                surfaceGlass.copy(alpha = 0.90f)
            )
        )

    val glassBorderBrush: Brush
        get() = Brush.linearGradient(
            colors = listOf(
                borderGradientStart.copy(alpha = 0.55f),
                borderGradientEnd.copy(alpha = 0.15f)
            )
        )

    val glassBorderStroke: BorderStroke
        get() = BorderStroke(1.dp, glassBorderBrush)

    val glassCardBackgroundBrush: Brush
        get() = Brush.linearGradient(
            colors = listOf(
                surfaceGlassLight.copy(alpha = 0.75f),
                surfaceGlass.copy(alpha = 0.60f)
            )
        )

    val glassButtonBrush: Brush
        get() = Brush.horizontalGradient(
            colors = listOf(
                primary.copy(alpha = 0.90f),
                primaryVariant.copy(alpha = 0.80f)
            )
        )

    val headerBorderBrush: Brush
        get() = Brush.horizontalGradient(
            colors = listOf(
                primary.copy(alpha = 0.60f),
                primaryVariant.copy(alpha = 0.30f),
                Color.Transparent
            )
        )
}

fun getLiquidGlassColors(theme: AppTheme): LiquidGlassColors {
    return when (theme) {
        AppTheme.DARK_PURPLE -> LiquidGlassColors(
            theme = theme,
            background = LiquidGlassColorsDarkPurple.Background,
            surfaceGlass = LiquidGlassColorsDarkPurple.SurfaceGlass,
            surfaceGlassLight = LiquidGlassColorsDarkPurple.SurfaceGlassLight,
            surfaceGlassUltraLight = LiquidGlassColorsDarkPurple.SurfaceGlassUltraLight,
            primary = LiquidGlassColorsDarkPurple.Primary,
            primaryVariant = LiquidGlassColorsDarkPurple.PrimaryVariant,
            accentGlow = LiquidGlassColorsDarkPurple.AccentGlow,
            accentSubtle = LiquidGlassColorsDarkPurple.AccentSubtle,
            borderGradientStart = LiquidGlassColorsDarkPurple.BorderGradientStart,
            borderGradientEnd = LiquidGlassColorsDarkPurple.BorderGradientEnd
        )
        AppTheme.CYAN -> LiquidGlassColors(
            theme = theme,
            background = LiquidGlassColorsCyan.Background,
            surfaceGlass = LiquidGlassColorsCyan.SurfaceGlass,
            surfaceGlassLight = LiquidGlassColorsCyan.SurfaceGlassLight,
            surfaceGlassUltraLight = LiquidGlassColorsCyan.SurfaceGlassUltraLight,
            primary = LiquidGlassColorsCyan.Primary,
            primaryVariant = LiquidGlassColorsCyan.PrimaryVariant,
            accentGlow = LiquidGlassColorsCyan.AccentGlow,
            accentSubtle = LiquidGlassColorsCyan.AccentSubtle,
            borderGradientStart = LiquidGlassColorsCyan.BorderGradientStart,
            borderGradientEnd = LiquidGlassColorsCyan.BorderGradientEnd
        )
        AppTheme.GREEN -> LiquidGlassColors(
            theme = theme,
            background = LiquidGlassColorsGreen.Background,
            surfaceGlass = LiquidGlassColorsGreen.SurfaceGlass,
            surfaceGlassLight = LiquidGlassColorsGreen.SurfaceGlassLight,
            surfaceGlassUltraLight = LiquidGlassColorsGreen.SurfaceGlassUltraLight,
            primary = LiquidGlassColorsGreen.Primary,
            primaryVariant = LiquidGlassColorsGreen.PrimaryVariant,
            accentGlow = LiquidGlassColorsGreen.AccentGlow,
            accentSubtle = LiquidGlassColorsGreen.AccentSubtle,
            borderGradientStart = LiquidGlassColorsGreen.BorderGradientStart,
            borderGradientEnd = LiquidGlassColorsGreen.BorderGradientEnd
        )
        AppTheme.RED -> LiquidGlassColors(
            theme = theme,
            background = LiquidGlassColorsRed.Background,
            surfaceGlass = LiquidGlassColorsRed.SurfaceGlass,
            surfaceGlassLight = LiquidGlassColorsRed.SurfaceGlassLight,
            surfaceGlassUltraLight = LiquidGlassColorsRed.SurfaceGlassUltraLight,
            primary = LiquidGlassColorsRed.Primary,
            primaryVariant = LiquidGlassColorsRed.PrimaryVariant,
            accentGlow = LiquidGlassColorsRed.AccentGlow,
            accentSubtle = LiquidGlassColorsRed.AccentSubtle,
            borderGradientStart = LiquidGlassColorsRed.BorderGradientStart,
            borderGradientEnd = LiquidGlassColorsRed.BorderGradientEnd
        )
    }
}

fun LiquidGlassColors.toMaterial3ColorScheme(): ColorScheme {
    return darkColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = surfaceGlassLight,
        onPrimaryContainer = textPrimary,
        secondary = primaryVariant,
        onSecondary = Color.White,
        secondaryContainer = surfaceGlass,
        onSecondaryContainer = textSecondary,
        tertiary = accentGlow,
        onTertiary = Color.White,
        background = background,
        onBackground = textPrimary,
        surface = surfaceGlass,
        onSurface = textPrimary,
        surfaceVariant = surfaceGlassLight,
        onSurfaceVariant = textSecondary,
        outline = borderGradientStart.copy(alpha = 0.5f),
        outlineVariant = borderGradientEnd.copy(alpha = 0.2f),
        error = error,
        onError = Color.White,
        errorContainer = Color(0x33EF4444),
        onErrorContainer = textPrimary
    )
}

val LocalLiquidGlassColors = staticCompositionLocalOf {
    getLiquidGlassColors(AppTheme.DARK_PURPLE)
}

interface ThemeController {
    val currentTheme: AppTheme
    fun setTheme(theme: AppTheme)
}

val LocalThemeController = staticCompositionLocalOf<ThemeController> {
    object : ThemeController {
        override val currentTheme: AppTheme = AppTheme.DARK_PURPLE
        override fun setTheme(theme: AppTheme) {}
    }
}

object LiquidGlassTheme {
    val colors: LiquidGlassColors
        @Composable
        @ReadOnlyComposable
        get() = LocalLiquidGlassColors.current

    val controller: ThemeController
        @Composable
        @ReadOnlyComposable
        get() = LocalThemeController.current
}

/**
 * Global entry point for PartLock Theme in Client.
 * Dynamically binds LiquidGlassColors and MaterialTheme ColorScheme.
 */
@Composable
fun PartLockTheme(
    selectedTheme: AppTheme = AppTheme.DARK_PURPLE,
    onThemeChanged: ((AppTheme) -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var activeTheme by remember(selectedTheme) { mutableStateOf(selectedTheme) }
    val colors = remember(activeTheme) { getLiquidGlassColors(activeTheme) }
    val m3Colors = remember(colors) { colors.toMaterial3ColorScheme() }

    val controller = remember(activeTheme) {
        object : ThemeController {
            override val currentTheme: AppTheme
                get() = activeTheme

            override fun setTheme(theme: AppTheme) {
                activeTheme = theme
                onThemeChanged?.invoke(theme)
            }
        }
    }

    CompositionLocalProvider(
        LocalLiquidGlassColors provides colors,
        LocalThemeController provides controller
    ) {
        MaterialTheme(
            colorScheme = m3Colors,
            typography = PartLockTypography,
            content = content
        )
    }
}
