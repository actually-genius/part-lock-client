package com.partlock.controller.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.controller.ui.theme.AppTheme
import com.partlock.controller.ui.theme.LiquidGlassColorsCyan
import com.partlock.controller.ui.theme.LiquidGlassColorsDarkPurple
import com.partlock.controller.ui.theme.LiquidGlassColorsGreen
import com.partlock.controller.ui.theme.LiquidGlassColorsRed
import com.partlock.controller.ui.theme.LiquidGlassTheme

/**
 * Reusable Theme Selector for Controller Settings & Appearance screens.
 * Displays all 4 themes (Dark Purple, Cyan, Green, Red) with preview swatches.
 */
@Composable
fun ThemeSelector(
    modifier: Modifier = Modifier,
    selectedTheme: AppTheme = LiquidGlassTheme.controller.currentTheme,
    onThemeSelected: ((AppTheme) -> Unit)? = null
) {
    val currentColors = LiquidGlassTheme.colors
    val controller = LiquidGlassTheme.controller
    val handleThemeSelect = onThemeSelected ?: { controller.setTheme(it) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AppTheme.entries.forEach { theme ->
            val isSelected = theme == selectedTheme
            val swatchColor = when (theme) {
                AppTheme.DARK_PURPLE -> LiquidGlassColorsDarkPurple.Primary
                AppTheme.CYAN -> LiquidGlassColorsCyan.Primary
                AppTheme.GREEN -> LiquidGlassColorsGreen.Primary
                AppTheme.RED -> LiquidGlassColorsRed.Primary
            }
            val swatchBg = when (theme) {
                AppTheme.DARK_PURPLE -> LiquidGlassColorsDarkPurple.Background
                AppTheme.CYAN -> LiquidGlassColorsCyan.Background
                AppTheme.GREEN -> LiquidGlassColorsGreen.Background
                AppTheme.RED -> LiquidGlassColorsRed.Background
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isSelected) currentColors.surfaceGlassLight.copy(alpha = 0.80f)
                        else currentColors.surfaceGlass.copy(alpha = 0.40f)
                    )
                    .border(
                        border = if (isSelected) {
                            BorderStroke(1.5.dp, currentColors.accentGlow)
                        } else {
                            BorderStroke(1.dp, currentColors.glassBorderBrush)
                        },
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { handleThemeSelect(theme) }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Swatch circle preview
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(swatchBg)
                                .border(BorderStroke(2.dp, swatchColor), CircleShape)
                        )

                        Spacer(modifier = Modifier.width(12.dp))

                        Column {
                            Text(
                                text = theme.displayName,
                                color = if (isSelected) currentColors.textPrimary else currentColors.textSecondary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 14.sp
                            )
                            if (theme == AppTheme.DARK_PURPLE) {
                                Text(
                                    text = "Default",
                                    color = currentColors.textMuted,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = currentColors.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
