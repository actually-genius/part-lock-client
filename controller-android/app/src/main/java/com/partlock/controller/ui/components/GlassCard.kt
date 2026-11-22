package com.partlock.controller.ui.components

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
import com.partlock.controller.ui.theme.LiquidGlassTheme

/**
 * Reusable Liquid Glass frosted card container for Controller.
 * Features translucent glass backdrop, subtle gradient border, rounded corners,
 * and optional glowing borders or click actions.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    border: BorderStroke? = null,
    backgroundBrush: Brush? = null,
    glowEffect: Boolean = false,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LiquidGlassTheme.colors

    val effectiveBorder = border ?: if (glowEffect) {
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

    val effectiveBackgroundBrush = backgroundBrush ?: colors.glassCardBackgroundBrush

    val baseModifier = if (onClick != null) {
        modifier.clickable(onClick = onClick)
    } else {
        modifier
    }

    Box(
        modifier = baseModifier
            .clip(shape)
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
                            Color.White.copy(alpha = 0.05f),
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
