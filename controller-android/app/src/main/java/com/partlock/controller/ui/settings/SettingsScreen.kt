package com.partlock.controller.ui.settings

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.controller.data.AccountManager
import com.partlock.controller.data.model.ControllerAccount
import com.partlock.controller.network.ControllerApiClient
import com.partlock.controller.ui.InAppLogViewerDialog
import com.partlock.controller.ui.components.GlassButton
import com.partlock.controller.ui.components.GlassButtonVariant
import com.partlock.controller.ui.components.GlassCard
import com.partlock.controller.ui.components.GlassTopBar
import com.partlock.controller.ui.components.ThemeSelector
import com.partlock.controller.ui.theme.AppTheme
import com.partlock.controller.ui.theme.LiquidGlassTheme
import com.partlock.controller.ui.theme.ThemePreferences
import com.partlock.controller.utils.AppLogger

/**
 * Reorganized Centralized Settings Screen for PartLock Controller.
 *
 * Implements the 6 required architectural sections:
 * 1. Appearance (Theme Picker: Dark Purple, Cyan, Green, Red)
 * 2. Synchronization (Auto-refresh toggle/status, polling frequency, manual refresh fallback)
 * 3. App Icons (Controller display toggle)
 * 4. Lockdown (Default Lockdown mode selector, Disable VPN on Lockdown toggle)
 * 5. Network & VPN (Authoritative server URL input for active account + ping button)
 * 6. Developer / Diagnostics (Logcat live viewer dialog trigger)
 */
@Composable
fun SettingsScreen(
    accountManager: AccountManager,
    apiClient: ControllerApiClient,
    activeAccount: ControllerAccount?,
    onBack: () -> Unit,
    onForceRefresh: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val themeController = LiquidGlassTheme.controller
    val themePreferences = remember { ThemePreferences(context) }
    var currentTheme by remember { mutableStateOf(themePreferences.getTheme()) }

    var showLogsDialog by remember { mutableStateOf(false) }

    // Sync state
    var autoSyncEnabled by remember { mutableStateOf(accountManager.autoSyncEnabled) }

    // App Icons state
    var displayAppIcons by remember { mutableStateOf(accountManager.displayAppIcons) }

    // Lockdown state
    var defaultLockdownMode by remember { mutableStateOf(accountManager.defaultLockdownMode) }
    var disableVpnOnLockdown by remember { mutableStateOf(accountManager.disableVpnOnLockdown) }

    // Network & VPN state
    var serverUrlInput by remember(activeAccount?.id) {
        mutableStateOf(activeAccount?.serverUrl ?: apiClient.serverUrl)
    }
    var pingStatus by remember { mutableStateOf<String?>(null) }
    var isPingSuccess by remember { mutableStateOf(false) }
    var isPinging by remember { mutableStateOf(false) }

    if (showLogsDialog) {
        InAppLogViewerDialog(onDismiss = { showLogsDialog = false })
    }

    Scaffold(
        topBar = {
            GlassTopBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                "Controller Settings",
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                            if (activeAccount != null) {
                                Text(
                                    "Profile: ${activeAccount.name}",
                                    color = colors.textSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.primary
                        )
                    }
                }
            )
        },
        containerColor = colors.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {

            // ==========================================
            // 1. APPEARANCE
            // ==========================================
            SectionHeader(title = "1. Appearance", icon = Icons.Default.Palette)

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Interface Theme",
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Select your preferred Liquid Glass accent theme. Dark Purple is the default.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                ThemeSelector(
                    selectedTheme = currentTheme,
                    onThemeSelected = { newTheme ->
                        currentTheme = newTheme
                        accountManager.selectedTheme = newTheme.id
                        themePreferences.setTheme(newTheme)
                        themeController.setTheme(newTheme)
                        AppLogger.i("Settings", "Controller theme updated: ${newTheme.displayName}")
                    }
                )
            }

            // ==========================================
            // 2. SYNCHRONIZATION
            // ==========================================
            SectionHeader(title = "2. Synchronization", icon = Icons.Default.Sync)

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Automatic State Synchronization",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Continuously receives real-time lock updates over WebSocket with automatic 4-second polling fallback.",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = autoSyncEnabled,
                        onCheckedChange = { checked ->
                            autoSyncEnabled = checked
                            accountManager.autoSyncEnabled = checked
                            AppLogger.i("Settings", "Auto sync set to: $checked")
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.primary,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.surfaceGlassLight
                        )
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = colors.divider)
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sync Engine Status", color = colors.textSecondary, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(
                                    if (autoSyncEnabled) colors.success else colors.textMuted,
                                    shape = CircleShape
                                )
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (autoSyncEnabled) "Realtime Connected" else "Polling Paused",
                            color = if (autoSyncEnabled) colors.success else colors.textMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Protocol & Channel", color = colors.textSecondary, fontSize = 13.sp)
                    Text("WSS + REST HTTPS", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                Spacer(modifier = Modifier.height(12.dp))

                GlassButton(
                    onClick = {
                        onForceRefresh()
                        Toast.makeText(context, "Refreshing state from server...", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    variant = GlassButtonVariant.Secondary
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Force Refresh Partner State", fontSize = 13.sp)
                }
            }

            // ==========================================
            // 3. APP ICONS
            // ==========================================
            SectionHeader(title = "3. App Icons", icon = Icons.Default.Apps)

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Display App Icons",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Renders actual application icons in the App Manager and Focus Control screens. When disabled, lightweight default category icons are rendered.",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = displayAppIcons,
                        onCheckedChange = { checked ->
                            displayAppIcons = checked
                            accountManager.displayAppIcons = checked
                            AppLogger.i("Settings", "Display app icons set to: $checked")
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.primary,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.surfaceGlassLight
                        )
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (displayAppIcons) "Partner icons will be requested and rendered when available."
                    else "Minimal icon rendering mode active. Conserves memory and bandwidth.",
                    color = colors.textMuted,
                    fontSize = 11.sp
                )
            }

            // ==========================================
            // 4. LOCKDOWN
            // ==========================================
            SectionHeader(title = "4. Lockdown", icon = Icons.Default.Lock)

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Default Lockdown Mode",
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Sets the enforcement mode sent when initiating focus lock on the partner phone.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                // Apps Lockdown
                LockdownModeOptionCard(
                    title = "Apps Lockdown (Standard)",
                    description = "Blocks launched blacklist apps via overlay. Partner can still navigate PartLock client settings.",
                    isSelected = defaultLockdownMode == "APPS_LOCKDOWN",
                    onClick = {
                        defaultLockdownMode = "APPS_LOCKDOWN"
                        accountManager.defaultLockdownMode = "APPS_LOCKDOWN"
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Full Lockdown
                LockdownModeOptionCard(
                    title = "Full Lockdown (Strict)",
                    description = "Blocks apps AND prevents interactions with the client app. Prevents unintended scrolling or settings bypass.",
                    isSelected = defaultLockdownMode == "FULL_LOCKDOWN",
                    onClick = {
                        defaultLockdownMode = "FULL_LOCKDOWN"
                        accountManager.defaultLockdownMode = "FULL_LOCKDOWN"
                    }
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = colors.divider)
                Spacer(modifier = Modifier.height(14.dp))

                // Disable VPN on Lockdown Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Disable VPN on Lockdown",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Instructs the partner device to check for active VPNs upon lockdown and direct user to disconnect.",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = disableVpnOnLockdown,
                        onCheckedChange = { checked ->
                            disableVpnOnLockdown = checked
                            accountManager.disableVpnOnLockdown = checked
                            AppLogger.i("Settings", "Disable VPN on Lockdown set to: $checked")
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.primary,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.surfaceGlassLight
                        )
                    )
                }
            }

            // ==========================================
            // 5. NETWORK & VPN
            // ==========================================
            SectionHeader(title = "5. Network & VPN", icon = Icons.Default.Dns)

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Authoritative Server Address",
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Backend IP or domain for the active account (${activeAccount?.name ?: "Default"}).",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 10.dp)
                )

                OutlinedTextField(
                    value = serverUrlInput,
                    onValueChange = { serverUrlInput = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("http(s)://example.com", color = colors.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderGradientStart.copy(alpha = 0.4f),
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    )
                )

                if (pingStatus != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = pingStatus!!,
                        color = if (isPingSuccess) colors.success else colors.error,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassButton(
                        onClick = {
                            isPinging = true
                            pingStatus = "Testing connection..."
                            apiClient.testConnection(serverUrlInput) { success, latency ->
                                isPinging = false
                                isPingSuccess = success
                                pingStatus = if (success) "Online (${latency}ms)" else "Unreachable"
                            }
                        },
                        enabled = !isPinging && serverUrlInput.isNotBlank(),
                        variant = GlassButtonVariant.Outlined,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isPinging) "Pinging..." else "Ping Server", fontSize = 13.sp)
                    }

                    GlassButton(
                        onClick = {
                            val trimmed = serverUrlInput.trim().trimEnd('/')
                            apiClient.updateServerUrl(trimmed)
                            if (activeAccount != null) {
                                val updated = activeAccount.copy(serverUrl = trimmed)
                                accountManager.updateAccount(updated)
                            }
                            pingStatus = "Saved & Updated"
                            isPingSuccess = true
                            Toast.makeText(context, "Server updated for active account", Toast.LENGTH_SHORT).show()
                        },
                        enabled = serverUrlInput.isNotBlank(),
                        variant = GlassButtonVariant.Primary,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save & Apply", fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = colors.divider)
                Spacer(modifier = Modifier.height(14.dp))

                // Account & Network details
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Active Profile", color = colors.textSecondary, fontSize = 13.sp)
                    Text(activeAccount?.name ?: "None", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Paired Partner Device", color = colors.textSecondary, fontSize = 13.sp)
                    Text(
                        activeAccount?.pairedDeviceId ?: "Not Paired",
                        color = if (activeAccount?.pairedDeviceId != null) colors.success else colors.warning,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // ==========================================
            // 6. DEVELOPER / DIAGNOSTICS
            // ==========================================
            SectionHeader(title = "6. Developer / Diagnostics", icon = Icons.Default.Terminal)

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Diagnostics & Logcat",
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Inspect controller debug logs, pairing events, and WebSocket relay telemetry.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                GlassButton(
                    onClick = { showLogsDialog = true },
                    variant = GlassButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open Live In-App Logcat Viewer", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Active Account ID", color = colors.textMuted, fontSize = 12.sp)
                    Text(
                        activeAccount?.id?.take(12)?.let { "$it..." } ?: "N/A",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Controller Public Key", color = colors.textMuted, fontSize = 12.sp)
                    Text(
                        activeAccount?.controllerPublicKey?.take(16)?.let { "$it..." } ?: "N/A",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val colors = LiquidGlassTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            color = colors.primary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        )
    }
}

@Composable
private fun LockdownModeOptionCard(
    title: String,
    description: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = LiquidGlassTheme.colors

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) colors.primary.copy(alpha = 0.18f) else colors.surfaceGlass
        ),
        border = if (isSelected) BorderStroke(1.5.dp, colors.primary) else BorderStroke(1.dp, colors.glassBorderBrush),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onClick,
                colors = RadioButtonDefaults.colors(
                    selectedColor = colors.primary,
                    unselectedColor = colors.textMuted
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    description,
                    color = colors.textSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }
}
