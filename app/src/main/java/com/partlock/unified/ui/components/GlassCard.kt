package com.partlock.unified.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.partlock.unified.ui.theme.LiquidGlassTheme
import com.subhankar.lumenglass.compose.lumenGlass
import com.subhankar.lumenglass.core.LensModel
import com.subhankar.lumenglass.core.RimProfile

/**
 * Reusable Liquid Glass frosted card container with Lumen Glass AGSL engine.
 * Features AGSL toric meniscus refraction, chromatic dispersion, 360° perimeter highlight,
 * translucent glass backdrop, subtle gradient border, rounded corners,
 * and automatic frost fallback on API < 33.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    border: BorderStroke? = null,
    borderColor: Color? = null,
    backgroundBrush: Brush? = null,
    backgroundColor: Color? = null,
    glowEffect: Boolean = false,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val glassState = LocalLumenGlassState.current

    val effectiveBorder = border ?: if (borderColor != null) {
        BorderStroke(1.dp, borderColor)
    } else if (glowEffect) {
        BorderStroke(
            1.dp,
            Brush.linearGradient(
                colors = listOf(
                    colors.accentGlow.copy(alpha = 0.85f),
                    colors.primaryVariant.copy(alpha = 0.35f)
                )
            )
        )
    } else {
        BorderStroke(1.dp, colors.glassBorderBrush)
    }

    val effectiveBackgroundBrush = backgroundBrush ?: if (backgroundColor != null) {
        androidx.compose.ui.graphics.SolidColor(backgroundColor)
    } else {
        colors.glassCardBackgroundBrush
    }

    val baseModifier = if (onClick != null) {
        modifier.clickable(onClick = onClick)
    } else {
        modifier
    }

    val glassModifier = if (glassState != null) {
        Modifier.lumenGlass(state = glassState, cornerRadius = 16.dp) {
            lens = LensModel.Blend(centre = 0.6f, rim = 0.4f)
            refraction = 1.0f
            dispersion = 0.08f
            frost = 8.dp
            rimProfile = RimProfile.TORIC
            tint = colors.surfaceGlass.copy(alpha = 0.22f)
            edgeLight = if (glowEffect) 0.45f else 0.25f
            precisionMode = true
        }
    } else {
        Modifier
    }

    Box(
        modifier = baseModifier
            .clip(shape)
            .then(glassModifier)
            .border(effectiveBorder, shape)
            .background(effectiveBackgroundBrush)
    ) {
        // Subtle top glass reflection sheen
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        endY = 40f
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding)
        ) {
            content()
        }
    }
}
