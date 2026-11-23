package com.partlock.unified.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.ui.theme.LiquidGlassTheme
import com.subhankar.lumenglass.compose.LumenGlassState

/**
 * CompositionLocal providing active LumenGlassState down the composition tree
 * so all GlassCard, GlassTopBar, and GlassButton components seamlessly apply AGSL refraction.
 */
val LocalLumenGlassState = compositionLocalOf<LumenGlassState?> { null }

/**
 * Theme-accented mesh and ambient glow backdrop rendered inside LumenSource.
 * Provides rich gradients, soft luminous orbs, and color contrast so that the
 * Lumen Glass AGSL toric refraction and dispersion have vibrant optical energy to refract.
 */
@Composable
fun AmbientBackdropGlow(modifier: Modifier = Modifier) {
    val colors = LiquidGlassTheme.colors
    Box(modifier = modifier.fillMaxSize()) {
        // Deep background layer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.backgroundBrush)
        )
        // Top-right luminous ambient orb
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 60.dp, y = (-40).dp)
                .size(280.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            colors.accentGlow.copy(alpha = 0.35f),
                            colors.primaryVariant.copy(alpha = 0.18f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )
        // Bottom-left soft glow orb
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-50).dp, y = 80.dp)
                .size(320.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            colors.primary.copy(alpha = 0.28f),
                            colors.surfaceGlassLight.copy(alpha = 0.12f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )
        // Center-subtle atmospheric shimmer
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(240.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            colors.accentGlow.copy(alpha = 0.12f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )
    }
}

/**
 * Frosted badge / pill tag for status indicators.
 */
@Composable
fun GlassBadge(
    text: String,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    backgroundColor: Color? = null,
    shape: Shape = RoundedCornerShape(20.dp)
) {
    val colors = LiquidGlassTheme.colors
    val tint = accentColor ?: colors.primary
    val bg = backgroundColor ?: tint.copy(alpha = 0.15f)

    Box(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(BorderStroke(1.dp, tint.copy(alpha = 0.40f)), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Tactile frosted icon button.
 */
@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    enabled: Boolean = true,
    size: Dp = 40.dp
) {
    val colors = LiquidGlassTheme.colors
    val iconTint = tint ?: colors.primary
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(colors.surfaceGlassLight.copy(alpha = 0.60f))
            .border(BorderStroke(1.dp, colors.glassBorderBrush), CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = colors.primaryVariant, bounded = true),
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = if (enabled) iconTint else colors.textMuted,
            modifier = Modifier.size(size * 0.55f)
        )
    }
}

/**
 * Subtle accent glass divider line.
 */
@Composable
fun GlassDivider(
    modifier: Modifier = Modifier,
    color: Color? = null
) {
    val colors = LiquidGlassTheme.colors
    val dividerColor = color ?: colors.divider

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(dividerColor)
    )
}

/**
 * Standard Liquid Glass text field styling colors for OutlinedTextField.
 */
object GlassTextFieldDefaults {
    @Composable
    fun colors(): TextFieldColors {
        val colors = LiquidGlassTheme.colors
        return OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceGlassLight.copy(alpha = 0.50f),
            unfocusedContainerColor = colors.surfaceGlass.copy(alpha = 0.40f),
            focusedTextColor = colors.textPrimary,
            unfocusedTextColor = colors.textPrimary,
            focusedLabelColor = colors.primary,
            unfocusedLabelColor = colors.textMuted,
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.borderGradientStart.copy(alpha = 0.35f),
            cursorColor = colors.primary
        )
    }
}
