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
import com.partlock.client.ui.InAppLogViewerDialog
import com.partlock.client.utils.AppLogger
import com.partlock.client.utils.AppScanner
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

        // If lock is active, directly present the locked mode screen with live countdown timer
        if (prefs.isLocked) {
            val lockIntent = Intent(this, FocusLockActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(lockIntent)
            finish()
            return
        }

        // Listen for real-time lock commands from Controller
        apiClient.connectWebSocket()
        apiClient.onLockStateChanged = { isLocked ->
            if (isLocked) {
                runOnUiThread {
                    val lockIntent = Intent(this, FocusLockActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    startActivity(lockIntent)
                    finish()
                }
            }
        }

        setContent {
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
                onSyncApps = ::syncInstalledApps
            )
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissions()
        apiClient.syncDeviceState()

        // If lock is active when resuming PartLock, redirect to locked mode screen
        if (prefs.isLocked) {
            val lockIntent = Intent(this, FocusLockActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(lockIntent)
            finish()
        }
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

        AppLogger.i("Sync", "Starting app sync. Syncing latest state from server first...")
        apiClient.syncDeviceState { _ ->
            val apps = AppScanner.getInstalledLaunchableApps(this)
            AppLogger.i("Sync", "Uploading ${apps.size} scanned apps to server...")
            apiClient.uploadApps(apps) { success ->
                runOnUiThread {
                    if (success) {
                        Toast.makeText(this, "Encrypted & synced ${apps.size} apps with Controller!", Toast.LENGTH_SHORT).show()
                        onDone(apps.size)
                    } else {
                        Toast.makeText(this, "App sync failed. Check server connection.", Toast.LENGTH_SHORT).show()
                        onDone(0)
                    }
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
    onSyncApps: ((Int) -> Unit) -> Unit
) {
    val context = LocalContext.current
    var pairingCode by remember { mutableStateOf<String?>(null) }
    var isPairingLoading by remember { mutableStateOf(false) }
    var syncedAppsCount by remember { mutableStateOf(0) }
    var serverInput by remember { mutableStateOf(prefs.serverUrl) }
    var pingStatus by remember { mutableStateOf<String?>(null) }
    var isPingSuccess by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var isPairedState by remember { mutableStateOf(prefs.isPaired) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }
    var isDisconnecting by remember { mutableStateOf(false) }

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

    if (showLogsDialog) {
        InAppLogViewerDialog(onDismiss = { showLogsDialog = false })
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDisconnecting) showDisconnectDialog = false },
            title = {
                Text("Disconnect & Wipe Data?", fontWeight = FontWeight.Bold, color = Color.White)
            },
            text = {
                Text(
                    "This will permanently remove this device, its paired keys, and all records from the server, and unpair this phone.",
                    color = Color(0xFFCBD5E1)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        isDisconnecting = true
                        apiClient.disconnectAndWipe { success, err ->
                            isDisconnecting = false
                            showDisconnectDialog = false
                            isPairedState = prefs.isPaired
                            pairingCode = null
                            Toast.makeText(context, "Disconnected. Server records purged.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !isDisconnecting,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text(if (isDisconnecting) "Disconnecting..." else "Disconnect & Wipe")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisconnectDialog = false },
                    enabled = !isDisconnecting
                ) {
                    Text("Cancel", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = Color(0xFF10B981)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("PartLock Client (Partner)", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(onClick = { showLogsDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = "View In-App Logs",
                            tint = Color(0xFF10B981)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White
                )
            )
        },
        containerColor = Color(0xFF020617)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Server Endpoint Configuration Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Server Address & IP",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (pingStatus != null) {
                            Text(
                                text = pingStatus!!,
                                color = if (isPingSuccess) Color(0xFF10B981) else Color(0xFFEF4444),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Change backend IP (e.g. http://192.168.1.50:3001 or http://10.0.2.2:3001).",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = serverInput,
                        onValueChange = { serverInput = it },
                        label = { Text("Server URL") },
                        placeholder = { Text("http(s)://example.com", color = Color(0xFF64748B)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF10B981),
                            unfocusedBorderColor = Color(0xFF334155),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                isTesting = true
                                pingStatus = "Testing..."
                                apiClient.testConnection(serverInput) { success, latency ->
                                    isTesting = false
                                    isPingSuccess = success
                                    pingStatus = if (success) "Online (${latency}ms)" else "Unreachable"
                                }
                            },
                            enabled = !isTesting && serverInput.isNotBlank(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isTesting) "Pinging..." else "Test Connection", fontSize = 12.sp)
                        }

                        Button(
                            onClick = {
                                apiClient.updateServerUrl(serverInput)
                                pingStatus = "Saved & Reconnected"
                                isPingSuccess = true
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save & Apply", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Permissions Status Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Core Device Permissions",
                        color = Color.White,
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
            }

            // Xiaomi / MIUI / HyperOS Dedicated Optimization Card
            if (XiaomiHelper.isXiaomi()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Settings, contentDescription = null, tint = Color(0xFFF59E0B))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Xiaomi / MIUI / HyperOS Configuration",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Xiaomi devices require enabling Autostart and Background Pop-ups so PartLock activates automatically on restart and pops up instantly over forbidden apps.",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Button(
                            onClick = onRequestAutostart,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("1. Enable MIUI Autostart (Auto-Activation on Boot)", fontSize = 13.sp)
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = onRequestBackgroundPopups,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (miuiPopupAllowed) Color(0xFF10B981) else Color(0xFFF59E0B)
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                if (miuiPopupAllowed) "2. Background Pop-Ups: Enabled" else "2. Enable Background Pop-Up Windows",
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            // Pairing Section
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Pair with Controller Phone",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Start)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Generate a secure pairing code to link this phone with your study controller's device.",
                        color = Color(0xFF94A3B8),
                        fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.Start)
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    if (isPairedState || prefs.isPaired) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF10B981))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Paired & Protected",
                                color = Color(0xFF10B981),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Device ID: ${prefs.deviceId}",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { showDisconnectDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.LinkOff, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Disconnect & Wipe Server Data")
                        }
                    } else if (pairingCode != null) {
                        Text(
                            text = pairingCode!!,
                            color = Color(0xFF10B981),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 4.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Enter this 6-digit PIN on the Controller App",
                            color = Color(0xFF64748B),
                            fontSize = 12.sp
                        )
                    } else {
                        Button(
                            onClick = {
                                val currentUrl = (serverInput.ifBlank { prefs.serverUrl }).trim().trimEnd('/')
                                if (currentUrl.isBlank()) {
                                    Toast.makeText(context, "Please configure Server URL first!", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                if (prefs.serverUrl != currentUrl) {
                                    apiClient.updateServerUrl(currentUrl)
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
                                        Toast.makeText(context, "Failed to connect to server. Check server address.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            enabled = !isPairingLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (isPairingLoading) "Generating PIN..." else "Generate Pairing PIN")
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    HorizontalDivider(color = Color(0xFF334155))

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = {
                            AppLogger.i("UI", "User tapped 'Scan & Sync Installed Apps'")
                            onSyncApps { count ->
                                syncedAppsCount = count
                                AppLogger.i("UI", "Apps sync complete: $count apps synced")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (syncedAppsCount > 0) "Apps Synced ($syncedAppsCount)" else "Scan & Sync Installed Apps")
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { showLogsDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF10B981)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Terminal, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("View In-App Live Logs (Logcat)")
                    }
                }
            }

            // Lock Status Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Current Lock Status",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .background(
                                    if (prefs.isLocked) Color(0xFFEF4444) else Color(0xFF10B981),
                                    shape = RoundedCornerShape(6.dp)
                                )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (prefs.isLocked) "FOCUS LOCK ACTIVE" else "IDLE / UNLOCKED",
                            color = if (prefs.isLocked) Color(0xFFEF4444) else Color(0xFF10B981),
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))


                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "3-Day Local Fail-Safe: Active",
                        color = Color(0xFF94A3B8),
                        fontSize = 13.sp
                    )
                }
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color(0xFFCBD5E1), fontSize = 14.sp)
        }
        if (isGranted) {
            Text("Granted", color = Color(0xFF10B981), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        } else {
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155)),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text("Enable", fontSize = 12.sp)
            }
        }
    }
}
