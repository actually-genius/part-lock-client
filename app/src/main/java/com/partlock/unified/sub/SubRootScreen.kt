package com.partlock.unified.sub

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.bridge.NativeUnifiedBridge
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.sub.network.SubApiClient
import com.partlock.unified.sub.service.FocusEnforcementService
import com.partlock.unified.sub.sync.AutoSyncManager
import com.partlock.unified.ui.components.GlassButton
import com.partlock.unified.ui.components.GlassButtonVariant
import com.partlock.unified.ui.components.GlassCard
import com.partlock.unified.ui.components.GlassDivider
import com.partlock.unified.ui.theme.LiquidGlassTheme
import com.partlock.unified.utils.AppLogger
import com.partlock.unified.utils.XiaomiHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun SubRootScreen(
    profile: Profile,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val profileManager = remember { ProfileManager.getInstance(context) }
    val subPrefs = remember(profile.id) { SubPreferences(context, profile.id) }
    val coroutineScope = rememberCoroutineScope()

    var permissions by remember { mutableStateOf(Triple(false, false, false)) }
    var miuiPopupAllowed by remember { mutableStateOf(true) }
    var isLocked by remember(profile.id) { mutableStateOf(subPrefs.isLocked) }
    var lockdownMode by remember(profile.id) { mutableStateOf(subPrefs.lockdownMode) }
    val lifecycleOwner = LocalLifecycleOwner.current

    fun refreshLockState() {
        isLocked = subPrefs.isLocked
        lockdownMode = subPrefs.lockdownMode
    }

    fun updatePermissions() {
        val overlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else true

        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        val usage = mode == AppOpsManager.MODE_ALLOWED
        val battery = XiaomiHelper.isIgnoringBatteryOptimizations(context)

        permissions = Triple(overlay, usage, battery)
        miuiPopupAllowed = XiaomiHelper.isMIUIBackgroundPopupAllowed(context)
    }

    DisposableEffect(subPrefs) {
        refreshLockState()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            refreshLockState()
        }
        subPrefs.registerChangeListener(listener)
        onDispose {
            subPrefs.unregisterChangeListener(listener)
        }
    }

    DisposableEffect(lifecycleOwner, profile.id, profile.isPaired) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                updatePermissions()
                refreshLockState()
                if (profile.isPaired) {
                    FocusEnforcementService.start(context)
                    SubApiClient.getInstance(context).syncDeviceState(profile) {
                        refreshLockState()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(profile.id, profile.isPaired) {
        updatePermissions()
        refreshLockState()
        if (profile.isPaired) {
            val subApiClient = SubApiClient.getInstance(context)
            FocusEnforcementService.start(context)
            subApiClient.connectWebSocket(profile)
            var tick = 0
            while (true) {
                if (tick % 5 == 0) {
                    subApiClient.syncDeviceState(profile) {
                        refreshLockState()
                    }
                } else {
                    refreshLockState()
                }
                tick++
                delay(1000)
            }
        }
    }

    var pairingCode by remember { mutableStateOf<String?>(null) }
    var isPairingLoading by remember { mutableStateOf(false) }
    var syncedAppsCount by remember { mutableStateOf(0) }
    var isDisconnecting by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = showDisconnectDialog) {
        if (!isDisconnecting) {
            showDisconnectDialog = false
        }
    }

    BackHandler(enabled = !showDisconnectDialog && pairingCode != null) {
        pairingCode = null
    }

    // Automatically poll server to detect when Dom confirms pairing
    LaunchedEffect(pairingCode) {
        val subApiClient = SubApiClient.getInstance(context)
        while (pairingCode != null && !profile.isPaired) {
            delay(2000)
            subApiClient.syncDeviceState(profile) { success ->
                if (profile.isPaired) {
                    pairingCode = null
                    isPairingLoading = false
                    Toast.makeText(context, "Pairing confirmed with Dom supervisor!", Toast.LENGTH_SHORT).show()
                    FocusEnforcementService.start(context)
                    AutoSyncManager.getInstance(context).triggerAutoSync("pairing_confirmed", delayMs = 1000)
                }
            }
        }
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDisconnecting) showDisconnectDialog = false },
            title = {
                Text("Disconnect & Wipe Sub Data?", fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "This will disconnect this Sub profile from its supervisory Dom device and clear all paired keys.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                GlassButton(
                    onClick = {
                        if (isLocked || subPrefs.isLocked) {
                            Toast.makeText(context, "Cannot unpair device while lockdown is active!", Toast.LENGTH_SHORT).show()
                            showDisconnectDialog = false
                            return@GlassButton
                        }
                        isDisconnecting = true
                        coroutineScope.launch(Dispatchers.IO) {
                            if (NativeLoader.isNativeLoaded && profile.serverUrl.isNotBlank()) {
                                try {
                                    val formatted = if (!profile.serverUrl.startsWith("http://") && !profile.serverUrl.startsWith("https://")) {
                                        "http://${profile.serverUrl}"
                                    } else {
                                        profile.serverUrl
                                    }
                                    NativeUnifiedBridge.nativeSubDisconnect(
                                        formatted,
                                        subPrefs.deviceId,
                                        profile.authToken ?: ""
                                    )
                                } catch (_: Throwable) {}
                            }
                            withContext(Dispatchers.Main) {
                                profile.isPaired = false
                                profile.pairedDeviceId = null
                                profile.pairedDeviceName = null
                                profile.authToken = null
                                profileManager.updateProfile(profile)

                                isDisconnecting = false
                                showDisconnectDialog = false
                                pairingCode = null
                                Toast.makeText(context, "Disconnected from Dom supervisor.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = !isDisconnecting && !isLocked,
                    variant = GlassButtonVariant.Danger
                ) {
                    Text(if (isDisconnecting) "Disconnecting..." else "Disconnect")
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Core Device Permissions Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Core Sub Permissions",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = colors.primary
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))

            PermissionSubRow(
                title = "Draw Over Other Apps (Overlay)",
                isGranted = permissions.first,
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                }
            )

            PermissionSubRow(
                title = "Usage Access (Detect Active Apps)",
                isGranted = permissions.second,
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            )

            PermissionSubRow(
                title = "Battery Unrestricted (Background Lock)",
                isGranted = permissions.third,
                onClick = {
                    XiaomiHelper.requestIgnoreBatteryOptimization(context)
                }
            )
        }

        // Xiaomi Optimization Card (if applicable)
        if (XiaomiHelper.isXiaomi()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Settings, contentDescription = null, tint = colors.warning)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Xiaomi / MIUI / HyperOS Optimization",
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Ensure Autostart and Background Pop-ups are enabled so the Sub lock pops up instantly.",
                    color = colors.textMuted,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                GlassButton(
                    onClick = { XiaomiHelper.openAutostartSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                    variant = GlassButtonVariant.Secondary,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("1. Enable Autostart", fontSize = 13.sp)
                }

                Spacer(modifier = Modifier.height(8.dp))

                GlassButton(
                    onClick = { XiaomiHelper.openMIUIPermissionsEditor(context) },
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
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Pair with Dom Supervisor",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Start)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Link this Sub profile with your supervisor's Dom device.",
                    color = colors.textMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.Start)
                )

                Spacer(modifier = Modifier.height(14.dp))

                if (profile.isPaired) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = colors.success)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Paired to: ${profile.pairedDeviceName ?: profile.pairedDeviceId ?: "Dom Device"}",
                            color = colors.success,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Sub Device ID: ${subPrefs.deviceId}",
                        color = colors.textMuted,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    GlassButton(
                        onClick = { showDisconnectDialog = true },
                        variant = GlassButtonVariant.Danger,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.LinkOff, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Disconnect from Dom")
                    }
                } else if (pairingCode != null) {
                    Text(
                        text = pairingCode!!,
                        color = colors.primary,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 4.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Enter this 6-digit PIN on the Dom App",
                        color = colors.textMuted,
                        fontSize = 12.sp
                    )
                } else {
                    GlassButton(
                        onClick = {
                            val currentUrl = profile.serverUrl.trim().trimEnd('/')
                            if (currentUrl.isBlank()) {
                                Toast.makeText(context, "Please configure Server URL in Settings first!", Toast.LENGTH_SHORT).show()
                                return@GlassButton
                            }
                            val targetUrl = if (!currentUrl.startsWith("http://") && !currentUrl.startsWith("https://")) {
                                "http://$currentUrl"
                            } else {
                                currentUrl
                            }
                            isPairingLoading = true
                            AppLogger.i("SubUI", "User tapped 'Generate Pairing PIN'")

                            coroutineScope.launch(Dispatchers.IO) {
                                var generatedPin: String? = null
                                var errorDetail: String? = null

                                fun extractPairingPin(json: JSONObject): String {
                                    val keys = listOf("pairingCode", "pairing_code", "pin", "code")
                                    for (k in keys) {
                                        val v = json.optString(k, "")
                                        if (v.isNotBlank()) return v
                                    }
                                    return ""
                                }

                                fun extractToken(json: JSONObject): String {
                                    val keys = listOf("clientToken", "client_token", "authToken", "auth_token", "token")
                                    for (k in keys) {
                                        val v = json.optString(k, "")
                                        if (v.isNotBlank()) return v
                                    }
                                    return ""
                                }

                                // 1. Attempt Native Rust init pairing
                                if (NativeLoader.isNativeLoaded) {
                                    try {
                                        val res = NativeUnifiedBridge.nativeSubInitPairing(
                                            targetUrl,
                                            subPrefs.deviceId,
                                            "${profile.name} (Sub)"
                                        )
                                        val json = JSONObject(res)
                                        if (json.has("error")) {
                                            errorDetail = json.optString("error")
                                        } else {
                                            val pin = extractPairingPin(json)
                                            if (pin.isNotBlank()) {
                                                generatedPin = pin
                                                val token = extractToken(json)
                                                if (token.isNotBlank()) {
                                                    subPrefs.clientToken = token
                                                    profile.authToken = token
                                                    profileManager.updateProfile(profile)
                                                }
                                            } else {
                                                errorDetail = "Native response missing pairingCode: $res"
                                            }
                                        }
                                    } catch (e: Throwable) {
                                        errorDetail = e.message
                                    }
                                }

                                // 2. Fallback to direct HTTP POST to /api/pair/init if native failed or was not loaded
                                if (generatedPin.isNullOrBlank()) {
                                    try {
                                        val endpoint = if (targetUrl.endsWith("/api/pair/init")) targetUrl else "$targetUrl/api/pair/init"
                                        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                                            connectTimeout = 5000
                                            readTimeout = 5000
                                            requestMethod = "POST"
                                            doOutput = true
                                            setRequestProperty("Content-Type", "application/json")
                                        }
                                        val payload = JSONObject().apply {
                                            put("deviceId", subPrefs.deviceId)
                                            put("deviceName", "${profile.name} (Sub)")
                                        }.toString()
                                        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                                        val code = conn.responseCode
                                        val respText = if (code in 200..299) {
                                            conn.inputStream.bufferedReader().use { it.readText() }
                                        } else {
                                            conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                                        }
                                        conn.disconnect()

                                        val json = try { JSONObject(respText) } catch (_: Throwable) { null }
                                        if (json != null) {
                                            if (json.has("error")) {
                                                errorDetail = json.optString("error")
                                            } else {
                                                val pin = extractPairingPin(json)
                                                if (pin.isNotBlank()) {
                                                    generatedPin = pin
                                                    val token = extractToken(json)
                                                    if (token.isNotBlank()) {
                                                        subPrefs.clientToken = token
                                                        profile.authToken = token
                                                        profileManager.updateProfile(profile)
                                                    }
                                                } else {
                                                    errorDetail = "HTTP response missing pairingCode: $respText"
                                                }
                                            }
                                        } else {
                                            errorDetail = "HTTP $code: $respText"
                                        }
                                    } catch (httpEx: Throwable) {
                                        if (errorDetail == null) {
                                            errorDetail = httpEx.message
                                        }
                                    }
                                }

                                withContext(Dispatchers.Main) {
                                    isPairingLoading = false
                                    if (!generatedPin.isNullOrBlank()) {
                                        pairingCode = generatedPin
                                    } else {
                                        val msg = if (!errorDetail.isNullOrBlank()) "Pairing failed: $errorDetail" else "Pairing failed. Check server connection."
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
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

                Spacer(modifier = Modifier.height(14.dp))
                GlassDivider()
                Spacer(modifier = Modifier.height(12.dp))

                GlassButton(
                    onClick = {
                        AppLogger.i("SubUI", "User tapped 'Scan & Sync Installed Apps'")
                        AutoSyncManager.getInstance(context).triggerManualSync(profile.id) { success, count ->
                            syncedAppsCount = count
                            val msg = if (success) "Successfully synced $count apps with Dom!" else "App sync failed."
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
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
        GlassCard(modifier = Modifier.fillMaxWidth()) {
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
                            if (isLocked) colors.error else colors.success,
                            shape = RoundedCornerShape(6.dp)
                        )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isLocked) "FOCUS LOCK ACTIVE" else "IDLE / UNLOCKED",
                    color = if (isLocked) colors.error else colors.success,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = if (isLocked) {
                    "Mode: ${if (lockdownMode == SubPreferences.LOCKDOWN_MODE_FULL) "Full Device Lockdown" else "Selected Apps Lockdown"}"
                } else {
                    "3-Day Local Fail-Safe: Active"
                },
                color = colors.textMuted,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
fun PermissionSubRow(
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
