package com.partlock.unified.ui.components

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
import com.partlock.unified.ui.theme.LiquidGlassTheme
import com.subhankar.lumenglass.compose.lumenGlass
import com.subhankar.lumenglass.core.LensModel

/**
 * Reusable Liquid Glass Top Bar with Lumen Glass AGSL engine.
 * Translucent frosted header with AGSL refraction, rim highlight, and accent bottom border.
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
    val glassState = LocalLumenGlassState.current

    val glassModifier = if (glassState != null) {
        Modifier.lumenGlass(state = glassState, cornerRadius = 0.dp) {
            lens = LensModel.Blend(centre = 0.4f, rim = 0.6f)
            refraction = 0.7f
            dispersion = 0.05f
            frost = 10.dp
            edgeLight = 0.3f
            tint = colors.surfaceGlass.copy(alpha = 0.85f)
        }
    } else {
        Modifier.background(colors.surfaceGlass.copy(alpha = 0.92f))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(glassModifier)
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
