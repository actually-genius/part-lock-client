package com.partlock.client.ui.settings

import android.content.Context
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
import com.partlock.client.data.PreferencesManager
import com.partlock.client.network.ApiClient
import com.partlock.client.ui.InAppLogViewerDialog
import com.partlock.client.ui.components.GlassButton
import com.partlock.client.ui.components.GlassButtonVariant
import com.partlock.client.ui.components.GlassCard
import com.partlock.client.ui.components.GlassTopBar
import com.partlock.client.ui.components.ThemeSelector
import com.partlock.client.ui.theme.AppTheme
import com.partlock.client.ui.theme.LiquidGlassTheme
import com.partlock.client.ui.theme.ThemePreferences
import com.partlock.client.utils.AppLogger
import com.partlock.client.utils.VpnHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reorganized Centralized Settings Screen for PartLock Client.
 *
 * Implements the 6 required architectural sections:
 * 1. Appearance (Theme Picker: Dark Purple, Cyan, Green, Red)
 * 2. Synchronization (Auto-sync toggle/status, sync frequency, manual trigger fallback)
 * 3. App Icons (Client upload toggle)
 * 4. Lockdown (Apps vs Full lockdown mode selector, Disable VPN on Lockdown toggle)
 * 5. Network & VPN (One authoritative server URL input + ping button, VPN status)
 * 6. Developer / Diagnostics (Logcat live viewer dialog trigger)
 */
@Composable
fun SettingsScreen(
    prefs: PreferencesManager,
    apiClient: ApiClient,
    onBack: () -> Unit,
    onManualSync: ((Int) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val themeController = LiquidGlassTheme.controller
    val themePreferences = remember { ThemePreferences(context) }
    var currentTheme by remember { mutableStateOf(themePreferences.getTheme()) }

    var showLogsDialog by remember { mutableStateOf(false) }

    // Sync state
    var autoSyncEnabled by remember { mutableStateOf(prefs.autoSyncEnabled) }
    var syncFrequency by remember { mutableStateOf(prefs.syncFrequencyMinutes) }
    var isManualSyncing by remember { mutableStateOf(false) }
    var manualSyncResult by remember { mutableStateOf<String?>(null) }

    // App Icons state
    var uploadAppIcons by remember { mutableStateOf(prefs.uploadAppIcons) }

    // Lockdown state
    var lockdownMode by remember { mutableStateOf(prefs.lockdownMode) }
    var disableVpnOnLockdown by remember { mutableStateOf(prefs.disableVpnOnLockdown) }
    val isDeviceLocked = prefs.isLocked

    // Network & VPN state
    var serverInput by remember { mutableStateOf(prefs.serverUrl) }
    var pingStatus by remember { mutableStateOf<String?>(null) }
    var isPingSuccess by remember { mutableStateOf(false) }
    var isPinging by remember { mutableStateOf(false) }
    var isVpnActive by remember { mutableStateOf(VpnHelper.isVpnActive(context)) }

    // Periodic check for VPN status
    LaunchedEffect(Unit) {
        isVpnActive = VpnHelper.isVpnActive(context)
    }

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
                        Text(
                            "Settings & Preferences",
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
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
                    "Choose a Liquid Glass accent theme. Dark Purple is the default.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                ThemeSelector(
                    selectedTheme = currentTheme,
                    onThemeSelected = { newTheme ->
                        currentTheme = newTheme
                        prefs.selectedTheme = newTheme.id
                        themePreferences.setTheme(newTheme)
                        themeController.setTheme(newTheme)
                        AppLogger.i("Settings", "Theme changed to: ${newTheme.displayName}")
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
                            "Automatic Application Sync",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Syncs launchable apps automatically on app startup, foreground resume, and package install/uninstall.",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = autoSyncEnabled,
                        onCheckedChange = { checked ->
                            autoSyncEnabled = checked
                            prefs.autoSyncEnabled = checked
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

                // Sync Status Info
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-Sync Engine Status", color = colors.textSecondary, fontSize = 13.sp)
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
                            if (autoSyncEnabled) "Active (Triggers + Debounce)" else "Disabled",
                            color = if (autoSyncEnabled) colors.success else colors.textMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                val lastSyncTime = prefs.lastSyncTimestamp
                val lastSyncStr = if (lastSyncTime > 0) {
                    SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(lastSyncTime))
                } else "Never"

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Last Inventory Sync", color = colors.textSecondary, fontSize = 13.sp)
                    Text(lastSyncStr, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                if (manualSyncResult != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        manualSyncResult!!,
                        color = colors.accentGlow,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                GlassButton(
                    onClick = {
                        isManualSyncing = true
                        manualSyncResult = "Syncing with Controller..."
                        onManualSync { count ->
                            isManualSyncing = false
                            manualSyncResult = if (count > 0) "Successfully synced $count apps" else "Sync completed"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isManualSyncing,
                    variant = GlassButtonVariant.Secondary
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (isManualSyncing) "Syncing Installed Apps..." else "Manual Sync Fallback",
                        fontSize = 13.sp
                    )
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
                            "Upload App Icons",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Extracts PNG icons and uploads them to the controller for display in the app list. Both server and client must permit uploads.",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = uploadAppIcons,
                        onCheckedChange = { checked ->
                            uploadAppIcons = checked
                            prefs.uploadAppIcons = checked
                            AppLogger.i("Settings", "Upload app icons set to: $checked")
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
                    text = if (uploadAppIcons) "Icons will be transmitted with apps inventory when server permits."
                    else "Icon uploads disabled locally. Minimal payload sync enabled.",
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
                    "Lockdown Enforcement Mode",
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Select how strictly PartLock locks down this device when a focus session starts.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                if (isDeviceLocked) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.warning.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                tint = colors.warning,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Lockdown is active! Enforcement mode cannot be changed during a session.",
                                color = colors.warning,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Apps Lockdown Option
                LockdownModeOptionCard(
                    title = "Apps Lockdown",
                    description = "Blocks blacklisted apps with full-screen overlay. The PartLock client management screen remains accessible.",
                    isSelected = lockdownMode == PreferencesManager.LOCKDOWN_MODE_APPS,
                    enabled = !isDeviceLocked,
                    onClick = {
                        if (prefs.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_APPS)) {
                            lockdownMode = PreferencesManager.LOCKDOWN_MODE_APPS
                            Toast.makeText(context, "Lockdown mode: Apps Lockdown", Toast.LENGTH_SHORT).show()
                        }
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Full Lockdown Option
                LockdownModeOptionCard(
                    title = "Full Lockdown",
                    description = "Blocks blacklisted apps AND locks the management interface. Intercepts gestures and prevents unintended scrolling or navigation.",
                    isSelected = lockdownMode == PreferencesManager.LOCKDOWN_MODE_FULL,
                    enabled = !isDeviceLocked,
                    onClick = {
                        if (prefs.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_FULL)) {
                            lockdownMode = PreferencesManager.LOCKDOWN_MODE_FULL
                            Toast.makeText(context, "Lockdown mode: Full Lockdown", Toast.LENGTH_SHORT).show()
                        }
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
                            "When enabled, PartLock checks for active VPNs upon lockdown activation and directs you to system settings to disconnect.",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = disableVpnOnLockdown,
                        onCheckedChange = { checked ->
                            disableVpnOnLockdown = checked
                            prefs.disableVpnOnLockdown = checked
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
                    "Authoritative Server Endpoint",
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Centralized relay server address (e.g. http://192.168.1.50:3001 or https://your-server.com).",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 10.dp)
                )

                OutlinedTextField(
                    value = serverInput,
                    onValueChange = { serverInput = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("http(s)://example.com", color = colors.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !isDeviceLocked,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderGradientStart.copy(alpha = 0.4f),
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        disabledTextColor = colors.textMuted,
                        disabledBorderColor = colors.surfaceGlassLight
                    )
                )

                if (isDeviceLocked) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Server endpoint is locked and cannot be modified during active lockdown.",
                        color = colors.warning,
                        fontSize = 11.sp
                    )
                }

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
                            pingStatus = "Pinging..."
                            apiClient.testConnection(serverInput) { success, latency ->
                                isPinging = false
                                isPingSuccess = success
                                pingStatus = if (success) "Online (${latency}ms)" else "Unreachable"
                            }
                        },
                        enabled = !isPinging && serverInput.isNotBlank(),
                        variant = GlassButtonVariant.Outlined,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isPinging) "Testing..." else "Ping Server", fontSize = 13.sp)
                    }

                    GlassButton(
                        onClick = {
                            if (isDeviceLocked) {
                                Toast.makeText(context, "Cannot change server URL during active lockdown!", Toast.LENGTH_SHORT).show()
                                return@GlassButton
                            }
                            val clean = serverInput.trim().trimEnd('/')
                            apiClient.updateServerUrl(clean)
                            pingStatus = "Saved & Reconnected"
                            isPingSuccess = true
                            Toast.makeText(context, "Server URL updated!", Toast.LENGTH_SHORT).show()
                        },
                        enabled = !isDeviceLocked && serverInput.isNotBlank(),
                        variant = GlassButtonVariant.Primary,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save & Apply", fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = colors.divider)
                Spacer(modifier = Modifier.height(14.dp))

                // Live VPN Status
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Current VPN Status", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            VpnHelper.getVpnStatusDescription(context),
                            color = if (isVpnActive) colors.warning else colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    GlassButton(
                        onClick = {
                            VpnHelper.openVpnSettings(context)
                            isVpnActive = VpnHelper.isVpnActive(context)
                        },
                        variant = GlassButtonVariant.Secondary
                    ) {
                        Text("VPN Settings", fontSize = 12.sp)
                    }
                }
            }

            // ==========================================
            // 6. DEVELOPER / DIAGNOSTICS
            // ==========================================
            SectionHeader(title = "6. Developer / Diagnostics", icon = Icons.Default.Terminal)

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Diagnostic Tools & Logs",
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Inspect live application Logcat output, connection traces, and security event logs.",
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
                    Text("Client Device ID", color = colors.textMuted, fontSize = 12.sp)
                    Text(prefs.deviceId, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Pairing Status", color = colors.textMuted, fontSize = 12.sp)
                    Text(
                        if (prefs.isPaired) "Paired" else "Unpaired",
                        color = if (prefs.isPaired) colors.success else colors.warning,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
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
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = LiquidGlassTheme.colors

    Card(
        onClick = onClick,
        enabled = enabled,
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
                enabled = enabled,
                colors = RadioButtonDefaults.colors(
                    selectedColor = colors.primary,
                    unselectedColor = colors.textMuted
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    color = if (enabled) colors.textPrimary else colors.textMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    description,
                    color = if (enabled) colors.textSecondary else colors.textMuted,
                    fontSize = 12.sp
                )
            }
        }
    }
}
