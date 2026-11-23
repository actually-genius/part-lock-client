package com.partlock.unified.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.ui.theme.LiquidGlassTheme
import com.subhankar.lumenglass.compose.lumenGlass
import com.subhankar.lumenglass.core.LensModel

enum class GlassButtonVariant {
    Primary,
    Secondary,
    Outlined,
    Danger
}

/**
 * Reusable Liquid Glass Button.
 * Provides tactile frosted pill button with glow reflection, translucent background,
 * and ripple feedback.
 */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: GlassButtonVariant = GlassButtonVariant.Primary,
    shape: Shape = RoundedCornerShape(12.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    val colors = LiquidGlassTheme.colors

    val (backgroundBrush, borderStroke, contentColor) = when (variant) {
        GlassButtonVariant.Primary -> {
            Triple(
                if (enabled) colors.glassButtonBrush else Brush.horizontalGradient(listOf(colors.surfaceGlassLight, colors.surfaceGlass)),
                BorderStroke(1.dp, colors.borderGradientStart.copy(alpha = if (enabled) 0.60f else 0.20f)),
                if (enabled) Color.White else colors.textMuted
            )
        }
        GlassButtonVariant.Secondary -> {
            Triple(
                Brush.linearGradient(listOf(colors.surfaceGlassLight, colors.surfaceGlass)),
                BorderStroke(1.dp, colors.glassBorderBrush),
                if (enabled) colors.textPrimary else colors.textMuted
            )
        }
        GlassButtonVariant.Outlined -> {
            Triple(
                Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)),
                BorderStroke(1.5.dp, colors.glassBorderBrush),
                if (enabled) colors.primaryVariant else colors.textMuted
            )
        }
        GlassButtonVariant.Danger -> {
            Triple(
                if (enabled) Brush.horizontalGradient(listOf(Color(0xFFDC2626), Color(0xFFEF4444)))
                else Brush.horizontalGradient(listOf(colors.surfaceGlassLight, colors.surfaceGlass)),
                BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.70f)),
                if (enabled) Color.White else colors.textMuted
            )
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val glassState = LocalLumenGlassState.current

    val glassModifier = if (glassState != null && enabled) {
        Modifier.lumenGlass(state = glassState, cornerRadius = 12.dp) {
            lens = LensModel.Blend(centre = 0.5f, rim = 0.5f)
            refraction = 0.8f
            dispersion = 0.05f
            frost = 6.dp
            edgeLight = 0.35f
            tint = when (variant) {
                GlassButtonVariant.Primary -> colors.primary.copy(alpha = 0.25f)
                GlassButtonVariant.Danger -> Color(0xFFEF4444).copy(alpha = 0.25f)
                else -> colors.surfaceGlassLight.copy(alpha = 0.20f)
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .clip(shape)
            .then(glassModifier)
            .border(borderStroke, shape)
            .background(backgroundBrush)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = colors.primaryVariant),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        // Subtle top gloss highlight
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (enabled) 0.12f else 0.02f),
                            Color.Transparent
                        )
                    )
                )
        )

        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                content()
            }
        }
    }
}

/**
 * Text overload for GlassButton.
 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: GlassButtonVariant = GlassButtonVariant.Primary,
    shape: Shape = RoundedCornerShape(12.dp)
) {
    GlassButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        variant = variant,
        shape = shape
    ) {
        androidx.compose.material3.Text(
            text = text,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )
    }
}
