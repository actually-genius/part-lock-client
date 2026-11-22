package com.partlock.client.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.client.data.PreferencesManager
import com.partlock.client.ui.components.GlassButton
import com.partlock.client.ui.components.GlassButtonVariant
import com.partlock.client.ui.components.GlassCard
import com.partlock.client.ui.theme.LiquidGlassTheme
import com.partlock.client.utils.EmergencyHelper
import com.partlock.client.utils.VpnHelper
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

/**
 * Full Lockdown and Apps Lockdown interaction guards and configuration components.
 * Enforces lockdown modes through application logic:
 * - Apps Lockdown: Blocks launched blacklist applications via overlay, keeping management app interactive.
 * - Full Lockdown: In addition to blocking apps, strictly guards the management app interface by
 *   disabling scrolling, intercepting touch gestures on non-essential elements, disabling settings editing,
 *   and allowing only explicitly permitted actions (Emergency Call, Allowed Apps, Home).
 */

@Composable
fun FullLockdownInteractionGuard(
    prefs: PreferencesManager,
    modifier: Modifier = Modifier,
    onEmergencyClicked: () -> Unit = {},
    onHomeClicked: () -> Unit = {},
    onLaunchAllowedApp: (String) -> Unit = {},
    content: @Composable (scrollEnabled: Boolean) -> Unit
) {
    val context = LocalContext.current
    val isLocked = prefs.isLocked
    val isFullLockdown = isLocked && prefs.isFullLockdown()

    Box(modifier = modifier.fillMaxSize()) {
        // Main content with scrolling disabled when in Full Lockdown
        content(!isFullLockdown)

        if (isFullLockdown) {
            // Strict interaction barrier: Intercepts all gestures and touch inputs on underlying content
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                FullLockdownCard(
                    prefs = prefs,
                    onEmergencyClicked = onEmergencyClicked,
                    onHomeClicked = onHomeClicked,
                    onLaunchAllowedApp = onLaunchAllowedApp
                )
            }
        }
    }
}

/**
 * Active Lockdown Card displayed during Full Lockdown with live countdown and permitted actions.
 */
@Composable
fun FullLockdownCard(
    prefs: PreferencesManager,
    modifier: Modifier = Modifier,
    onEmergencyClicked: () -> Unit,
    onHomeClicked: () -> Unit,
    onLaunchAllowedApp: (String) -> Unit
) {
    val colors = LiquidGlassTheme.colors
    var remainingMillis by remember { mutableStateOf((prefs.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)) }

    LaunchedEffect(prefs.isLocked, prefs.expiresAt) {
        while (prefs.isLocked) {
            val rem = (prefs.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMillis = rem
            if (rem <= 0) break
            delay(1000)
        }
    }

    val hours = (remainingMillis / (1000 * 60 * 60)).coerceAtLeast(0)
    val minutes = ((remainingMillis / (1000 * 60)) % 60).coerceAtLeast(0)
    val seconds = ((remainingMillis / 1000) % 60).coerceAtLeast(0)

    val expiryDateStr = remember(prefs.expiresAt) {
        if (prefs.expiresAt > 0L) {
            val sdf = SimpleDateFormat("EEE, MMM d @ h:mm a", Locale.getDefault())
            sdf.format(Date(prefs.expiresAt))
        } else "72 Hours Max"
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        glowEffect = true,
        border = BorderStroke(1.5.dp, colors.error.copy(alpha = 0.7f)),
        contentPadding = 24.dp
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Shield Icon & Status Badge
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(colors.error.copy(alpha = 0.15f), CircleShape)
                    .border(1.dp, colors.error.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Full Lockdown",
                    tint = colors.error,
                    modifier = Modifier.size(32.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Mode Indicator
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.error.copy(alpha = 0.2f),
                border = BorderStroke(1.dp, colors.error.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "FULL LOCKDOWN ACTIVE",
                    color = colors.error,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Study Focus Enforced",
                color = colors.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Interface strictly guarded. Scrolling, touch gestures, and settings changes are disabled.",
                color = colors.textSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Live Countdown Display
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceGlassLight.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, colors.glassBorderBrush),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "REMAINING TIME",
                        color = colors.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = String.format("%02d:%02d:%02d", hours, minutes, seconds),
                        color = colors.primary,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "3-Day Auto Fail-Safe: $expiryDateStr",
                        color = colors.success,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Allowed Apps Quick Access (if configured)
            val allowedApps = prefs.allowedPackages.toList()
            if (allowedApps.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Permitted Applications",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(allowedApps) { pkg ->
                        val cleanName = pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                        GlassButton(
                            onClick = { onLaunchAllowedApp(pkg) },
                            variant = GlassButtonVariant.Outlined
                        ) {
                            Text(cleanName, fontSize = 12.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Permitted Action Buttons: Emergency Call & Minimize Home
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassButton(
                    onClick = onHomeClicked,
                    variant = GlassButtonVariant.Secondary,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(imageVector = Icons.Default.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Home", fontSize = 13.sp)
                }

                GlassButton(
                    onClick = onEmergencyClicked,
                    variant = GlassButtonVariant.Danger,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(imageVector = Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Emergency", fontSize = 13.sp)
                }
            }
        }
    }
}

/**
 * Reusable Mode Selector for Settings and Configuration.
 * Provides intuitive selection between Apps Lockdown and Full Lockdown,
 * with strict protection against accidental mode switching while lockdown is active.
 */
@Composable
fun LockdownModeSelector(
    prefs: PreferencesManager,
    modifier: Modifier = Modifier,
    onModeChanged: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    var currentMode by remember { mutableStateOf(prefs.lockdownMode) }
    val isLocked = prefs.isLocked

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isLocked) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.warning.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = colors.warning,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Lockdown active: mode switching is protected and disabled.",
                        color = colors.warning,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Option 1: Apps Lockdown
        LockdownModeCard(
            title = "Apps Lockdown",
            description = "Blocks launched restricted applications using the screen overlay. Management console remains interactive.",
            icon = Icons.Default.Apps,
            isSelected = currentMode == PreferencesManager.LOCKDOWN_MODE_APPS,
            isLocked = isLocked,
            accentColor = colors.primary,
            onClick = {
                if (isLocked) {
                    Toast.makeText(context, "Cannot switch mode while lockdown is active!", Toast.LENGTH_SHORT).show()
                } else {
                    if (prefs.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_APPS)) {
                        currentMode = PreferencesManager.LOCKDOWN_MODE_APPS
                        onModeChanged?.invoke(PreferencesManager.LOCKDOWN_MODE_APPS)
                    }
                }
            }
        )

        // Option 2: Full Lockdown
        LockdownModeCard(
            title = "Full Lockdown",
            description = "Maximum study focus. Blocks restricted apps and places a strict interaction guard over the management console.",
            icon = Icons.Default.Shield,
            isSelected = currentMode == PreferencesManager.LOCKDOWN_MODE_FULL,
            isLocked = isLocked,
            accentColor = colors.error,
            onClick = {
                if (isLocked) {
                    Toast.makeText(context, "Cannot switch mode while lockdown is active!", Toast.LENGTH_SHORT).show()
                } else {
                    if (prefs.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_FULL)) {
                        currentMode = PreferencesManager.LOCKDOWN_MODE_FULL
                        onModeChanged?.invoke(PreferencesManager.LOCKDOWN_MODE_FULL)
                    }
                }
            }
        )
    }
}

@Composable
private fun LockdownModeCard(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    isLocked: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val borderColor = if (isSelected) accentColor else colors.glassBorderBrush
    val bgAlpha = if (isSelected) 0.18f else 0.05f

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) accentColor.copy(alpha = bgAlpha) else colors.surfaceGlassLight.copy(alpha = 0.4f),
        border = if (isSelected) BorderStroke(1.5.dp, accentColor.copy(alpha = 0.8f)) else BorderStroke(1.dp, colors.glassBorderBrush),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(
                        if (isSelected) accentColor.copy(alpha = 0.25f) else colors.surfaceGlassLight,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isSelected) accentColor else colors.textSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                        fontSize = 15.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                    )
                    if (isSelected) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = accentColor.copy(alpha = 0.25f)
                        ) {
                            Text(
                                text = "ACTIVE",
                                color = accentColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    color = colors.textMuted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }

            RadioButton(
                selected = isSelected,
                onClick = onClick,
                enabled = !isLocked,
                colors = RadioButtonDefaults.colors(
                    selectedColor = accentColor,
                    unselectedColor = colors.textMuted
                )
            )
        }
    }
}

/**
 * Reusable Card for "Disable VPN on Lockdown" setting in Settings.
 */
@Composable
fun VpnLockdownSettingCard(
    prefs: PreferencesManager,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    var isVpnDisabledOnLockdown by remember { mutableStateOf(prefs.disableVpnOnLockdown) }
    var isVpnActive by remember { mutableStateOf(VpnHelper.isVpnActive(context)) }

    // Periodically update VPN status display
    LaunchedEffect(Unit) {
        while (true) {
            isVpnActive = VpnHelper.isVpnActive(context)
            delay(3000)
        }
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = 16.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Disable VPN on Lockdown",
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Attempt VPN disconnection or launch VPN settings upon lockdown activation.",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }

                Switch(
                    checked = isVpnDisabledOnLockdown,
                    onCheckedChange = { checked ->
                        isVpnDisabledOnLockdown = checked
                        prefs.disableVpnOnLockdown = checked
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.primary,
                        checkedTrackColor = colors.primary.copy(alpha = 0.35f)
                    )
                )
            }

            HorizontalDivider(color = colors.divider.copy(alpha = 0.5f))

            // VPN Status Information
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(
                                if (isVpnActive) colors.warning else colors.success,
                                CircleShape
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isVpnActive) "VPN Active (Tunnel Detected)" else "VPN Inactive / None",
                        color = if (isVpnActive) colors.warning else colors.success,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                GlassButton(
                    onClick = { VpnHelper.openVpnSettings(context) },
                    variant = GlassButtonVariant.Outlined
                ) {
                    Text("VPN Settings", fontSize = 11.sp)
                }
            }

            if (isVpnDisabledOnLockdown && isVpnActive) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.warning.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Note: Standard Android platform security requires manual disconnection of third-party VPN tunnels. PartLock will open VPN settings when lockdown triggers.",
                        color = colors.warning,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

/**
 * Prominent banner indicating Apps Lockdown is active while allowing the user to interact with the management console.
 */
@Composable
fun AppsLockdownBanner(
    prefs: PreferencesManager,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    var remainingMillis by remember { mutableStateOf((prefs.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)) }

    LaunchedEffect(prefs.isLocked, prefs.expiresAt) {
        while (prefs.isLocked) {
            remainingMillis = (prefs.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
            delay(1000)
        }
    }

    val h = (remainingMillis / (1000 * 60 * 60)).coerceAtLeast(0)
    val m = ((remainingMillis / (1000 * 60)) % 60).coerceAtLeast(0)
    val s = ((remainingMillis / 1000) % 60).coerceAtLeast(0)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.primary.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(colors.primary.copy(alpha = 0.2f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "APPS LOCKDOWN ACTIVE",
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = String.format("%02d:%02d:%02d", h, m, s),
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Restricted applications are blocked. Management console remains interactive.",
                    color = colors.textSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}
