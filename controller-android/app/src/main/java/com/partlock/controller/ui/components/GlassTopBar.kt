package com.partlock.controller.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.partlock.controller.ui.theme.LiquidGlassTheme

/**
 * Reusable Liquid Glass Top Bar for Controller.
 * Translucent frosted header with blurred back-surface simulation and accent bottom border.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    showBottomBorder: Boolean = true
) {
    val colors = LiquidGlassTheme.colors

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceGlass.copy(alpha = 0.92f))
    ) {
        TopAppBar(
            title = title,
            navigationIcon = navigationIcon,
            actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = colors.textPrimary,
                navigationIconContentColor = colors.primary,
                actionIconContentColor = colors.primary
            )
        )

        if (showBottomBorder) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.headerBorderBrush)
            )
        }
    }
}
