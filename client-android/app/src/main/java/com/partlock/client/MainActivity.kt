package com.partlock.client

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import com.partlock.client.service.FocusEnforcementService
import com.partlock.client.sync.AutoSyncManager
import com.partlock.client.ui.AppsLockdownBanner
import com.partlock.client.ui.FullLockdownInteractionGuard
import com.partlock.client.ui.InAppLogViewerDialog
import com.partlock.client.ui.components.GlassButton
import com.partlock.client.ui.components.GlassButtonVariant
import com.partlock.client.ui.components.GlassCard
import com.partlock.client.ui.components.GlassDivider
import com.partlock.client.ui.components.GlassTopBar
import com.partlock.client.ui.settings.SettingsScreen
import com.partlock.client.ui.theme.AppTheme
import com.partlock.client.ui.theme.LiquidGlassTheme
import com.partlock.client.ui.theme.PartLockTheme
import com.partlock.client.utils.AppLogger
import com.partlock.client.utils.AppScanner
import com.partlock.client.utils.EmergencyHelper
import com.partlock.client.utils.XiaomiHelper

class MainActivity : ComponentActivity() {

    private lateinit var prefs: PreferencesManager
    private lateinit var apiClient: ApiClient
    private var permissionsState = mutableStateOf(Triple(false, false, false))
    private var miuiPopupState = mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PreferencesManager(this)
        apiClient = ApiClient(this)

        updatePermissions()

        // Start service if already paired
        if (prefs.isPaired) {
            FocusEnforcementService.start(this)
        }

        // Listen for real-time lock commands from Controller
        apiClient.connectWebSocket()
        apiClient.onLockStateChanged = { isLocked ->
            runOnUiThread {
                updatePermissions()
            }
        }

        setContent {
            PartLockTheme(selectedTheme = AppTheme.fromString(prefs.selectedTheme)) {
                FullLockdownInteractionGuard(
                    prefs = prefs,
                    onEmergencyClicked = { EmergencyHelper.openEmergencyDialer(this@MainActivity) },
                    onHomeClicked = {
                        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        startActivity(homeIntent)
                    },
                    onLaunchAllowedApp = { pkg ->
                        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                        if (launchIntent != null) {
                            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(launchIntent)
                        }
                    }
                ) { scrollEnabled ->
                    ClientSetupScreen(
                        prefs = prefs,
                        apiClient = apiClient,
                        permissions = permissionsState.value,
                        miuiPopupAllowed = miuiPopupState.value,
                        onRequestOverlay = ::requestOverlayPermission,
                        onRequestUsage = ::requestUsagePermission,
                        onRequestAutostart = { XiaomiHelper.openAutostartSettings(this) },
                        onRequestBackgroundPopups = { XiaomiHelper.openMIUIPermissionsEditor(this) },
                        onRequestBattery = { XiaomiHelper.requestIgnoreBatteryOptimization(this) },
                        onSyncApps = ::syncInstalledApps,
                        scrollEnabled = scrollEnabled
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissions()
        apiClient.syncDeviceState()
        AutoSyncManager.getInstance(this).onForegroundResume()
    }

    private fun updatePermissions() {
        val overlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else true

        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        }
        val usage = mode == AppOpsManager.MODE_ALLOWED
        val battery = XiaomiHelper.isIgnoringBatteryOptimizations(this)

        permissionsState.value = Triple(overlay, usage, battery)
        miuiPopupState.value = XiaomiHelper.isMIUIBackgroundPopupAllowed(this)
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            startActivity(intent)
        }
    }

    private fun requestUsagePermission() {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        startActivity(intent)
    }

    private fun syncInstalledApps(onDone: (Int) -> Unit) {
        if (!prefs.isPaired) {
            Toast.makeText(this, "Please pair with a controller phone before syncing apps!", Toast.LENGTH_LONG).show()
            onDone(0)
            return
        }

        AppLogger.i("Sync", "Triggering manual app sync fallback...")
        AutoSyncManager.getInstance(this).triggerManualSync { success, count ->
            runOnUiThread {
                if (success) {
                    Toast.makeText(this, "Encrypted & synced $count apps with Controller!", Toast.LENGTH_SHORT).show()
                    onDone(count)
                } else {
                    Toast.makeText(this, "App sync failed. Check server connection.", Toast.LENGTH_SHORT).show()
                    onDone(0)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientSetupScreen(
    prefs: PreferencesManager,
    apiClient: ApiClient,
    permissions: Triple<Boolean, Boolean, Boolean>,
    miuiPopupAllowed: Boolean,
    onRequestOverlay: () -> Unit,
    onRequestUsage: () -> Unit,
    onRequestAutostart: () -> Unit,
    onRequestBackgroundPopups: () -> Unit,
    onRequestBattery: () -> Unit,
    onSyncApps: ((Int) -> Unit) -> Unit,
    scrollEnabled: Boolean = true
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    var pairingCode by remember { mutableStateOf<String?>(null) }
    var isPairingLoading by remember { mutableStateOf(false) }
    var syncedAppsCount by remember { mutableStateOf(0) }
    var isPairedState by remember { mutableStateOf(prefs.isPaired) }
    var showSettings by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }
    var isDisconnecting by remember { mutableStateOf(false) }

    if (showSettings) {
        SettingsScreen(
            prefs = prefs,
            apiClient = apiClient,
            onBack = { showSettings = false },
            onManualSync = onSyncApps
        )
        return
    }

    apiClient.onDeviceUnpaired = {
        isPairedState = false
        pairingCode = null
    }

    // Poll for pairing confirmation while PIN is displayed
    LaunchedEffect(pairingCode) {
        while (pairingCode != null && !prefs.isPaired) {
            kotlinx.coroutines.delay(2000)
            apiClient.syncDeviceState { success ->
                if (prefs.isPaired) {
                    isPairedState = true
                    pairingCode = null
                }
            }
        }
    }


    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDisconnecting) showDisconnectDialog = false },
            title = {
                Text("Disconnect & Wipe Data?", fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "This will permanently remove this device, its paired keys, and all records from the server, and unpair this phone.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                GlassButton(
                    onClick = {
                        if (prefs.isLocked) {
                            Toast.makeText(context, "Cannot unpair device while lockdown is active!", Toast.LENGTH_SHORT).show()
                            showDisconnectDialog = false
                            return@GlassButton
                        }
                        isDisconnecting = true
                        apiClient.disconnectAndWipe { success, err ->
                            isDisconnecting = false
                            showDisconnectDialog = false
                            isPairedState = prefs.isPaired
                            pairingCode = null
                            Toast.makeText(context, "Disconnected. Server records purged.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !isDisconnecting && !prefs.isLocked,
                    variant = GlassButtonVariant.Danger
                ) {
                    Text(if (isDisconnecting) "Disconnecting..." else "Disconnect & Wipe")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisconnectDialog = false },
                    enabled = !isDisconnecting
                ) {
                    Text("Cancel", color = colors.textMuted)
                }
            },
            containerColor = colors.surfaceGlassLight
        )
    }

    Scaffold(
        topBar = {
            GlassTopBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = colors.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("PartLock Client (Partner)", fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (prefs.isLocked && prefs.isFullLockdown()) {
                            Toast.makeText(context, "Settings cannot be accessed during Full Lockdown", Toast.LENGTH_SHORT).show()
                        } else {
                            showSettings = true
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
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
                .padding(16.dp)
                .verticalScroll(rememberScrollState(), enabled = scrollEnabled),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Apps Lockdown Banner (interactive management console)
            if (prefs.isLocked && prefs.isAppsLockdown()) {
                AppsLockdownBanner(prefs = prefs)
            }

            // Permissions Status Card
            GlassCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Core Device Permissions",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Overlay (System Alert Window)
                PermissionRow(
                    title = "Draw Over Other Apps (Instant Overlay)",
                    isGranted = permissions.first,
                    onClick = onRequestOverlay
                )

                // Usage Stats
                PermissionRow(
                    title = "Usage Access (Detect Forbidden Apps)",
                    isGranted = permissions.second,
                    onClick = onRequestUsage
                )

                // Battery Exemption
                PermissionRow(
                    title = "Battery Unrestricted (Background Lock)",
                    isGranted = permissions.third,
                    onClick = onRequestBattery
                )
            }

            // Xiaomi / MIUI / HyperOS Dedicated Optimization Card
            if (XiaomiHelper.isXiaomi()) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Settings, contentDescription = null, tint = colors.warning)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Xiaomi / MIUI / HyperOS Configuration",
                            color = colors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Xiaomi devices require enabling Autostart and Background Pop-ups so PartLock activates automatically on restart and pops up instantly over forbidden apps.",
                        color = colors.textMuted,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    GlassButton(
                        onClick = onRequestAutostart,
                        modifier = Modifier.fillMaxWidth(),
                        variant = GlassButtonVariant.Secondary,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("1. Enable MIUI Autostart (Auto-Activation on Boot)", fontSize = 13.sp)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    GlassButton(
                        onClick = onRequestBackgroundPopups,
                        modifier = Modifier.fillMaxWidth(),
                        variant = GlassButtonVariant.Outlined,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            if (miuiPopupAllowed) "2. Background Pop-Ups: Enabled" else "2. Enable Background Pop-Up Windows",
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // Pairing Section
            GlassCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Pair with Controller Phone",
                        color = colors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Start)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Generate a secure pairing code to link this phone with your study controller's device.",
                        color = colors.textMuted,
                        fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.Start)
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    if (isPairedState || prefs.isPaired) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = colors.success)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Paired & Protected",
                                color = colors.success,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Device ID: ${prefs.deviceId}",
                            color = colors.textMuted,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        GlassButton(
                            onClick = { showDisconnectDialog = true },
                            variant = GlassButtonVariant.Danger,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.LinkOff, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Disconnect & Wipe Server Data")
                        }
                    } else if (pairingCode != null) {
                        Text(
                            text = pairingCode!!,
                            color = colors.primary,
                            fontSize = 44.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 4.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Enter this 6-digit PIN on the Controller App",
                            color = colors.textMuted,
                            fontSize = 12.sp
                        )
                    } else {
                        GlassButton(
                            onClick = {
                                val currentUrl = prefs.serverUrl.trim().trimEnd('/')
                                if (currentUrl.isBlank()) {
                                    Toast.makeText(context, "Please configure Server URL in Settings first!", Toast.LENGTH_SHORT).show()
                                    return@GlassButton
                                }
                                isPairingLoading = true
                                AppLogger.i("UI", "User tapped 'Generate Pairing PIN'")
                                apiClient.initPairing { success, code ->
                                    isPairingLoading = false
                                    if (success && code != null) {
                                        pairingCode = code
                                        AppLogger.i("UI", "Pairing PIN generated: $code")
                                    } else {
                                        AppLogger.e("UI", "Pairing PIN generation failed")
                                        Toast.makeText(context, "Failed to connect to server. Check server address in Settings.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            enabled = !isPairingLoading,
                            variant = GlassButtonVariant.Primary,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (isPairingLoading) "Generating PIN..." else "Generate Pairing PIN")
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    GlassDivider()

                    Spacer(modifier = Modifier.height(12.dp))

                    GlassButton(
                        onClick = {
                            AppLogger.i("UI", "User tapped 'Scan & Sync Installed Apps'")
                            onSyncApps { count ->
                                syncedAppsCount = count
                                AppLogger.i("UI", "Apps sync complete: $count apps synced")
                            }
                        },
                        variant = GlassButtonVariant.Secondary,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (syncedAppsCount > 0) "Apps Synced ($syncedAppsCount)" else "Scan & Sync Installed Apps")
                    }
                }
            }

            // Lock Status Card
            GlassCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Current Lock Status",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(
                                if (prefs.isLocked) colors.error else colors.success,
                                shape = RoundedCornerShape(6.dp)
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (prefs.isLocked) "FOCUS LOCK ACTIVE" else "IDLE / UNLOCKED",
                        color = if (prefs.isLocked) colors.error else colors.success,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "3-Day Local Fail-Safe: Active",
                    color = colors.textMuted,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
fun PermissionRow(
    title: String,
    isGranted: Boolean,
    onClick: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.textSecondary, fontSize = 14.sp)
        }
        if (isGranted) {
            Text("Granted", color = colors.success, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        } else {
            GlassButton(
                onClick = onClick,
                variant = GlassButtonVariant.Secondary,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text("Enable", fontSize = 12.sp)
            }
        }
    }
}
