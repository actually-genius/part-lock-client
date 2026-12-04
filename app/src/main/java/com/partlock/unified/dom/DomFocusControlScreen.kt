package com.partlock.unified.dom

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.dom.data.DomDeviceDetail
import com.partlock.unified.dom.network.DomApiClient
import com.partlock.unified.profile.Profile
import com.partlock.unified.ui.components.*
import com.partlock.unified.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Dom Focus & Remote Lockout Control Screen
 * Issues cryptographically signed Lock and Unlock commands to the partner Sub device.
 */
@Composable
fun DomFocusControlScreen(
    profile: Profile,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val coroutineScope = rememberCoroutineScope()

    var deviceDetail by remember { mutableStateOf<DomDeviceDetail?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var isActionLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showUnlockConfirmDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = showUnlockConfirmDialog) {
        showUnlockConfirmDialog = false
    }

    BackHandler(enabled = !showUnlockConfirmDialog) {
        onBack()
    }

    // Duration selection (stored in total minutes for exact preset + custom control)
    var selectedPresetMinutes by remember { mutableIntStateOf(60) }
    var isCustomDuration by remember { mutableStateOf(false) }
    var customHours by remember { mutableIntStateOf(1) }
    var customMinutes by remember { mutableIntStateOf(0) }

    val effectiveDurationMinutes = if (isCustomDuration) {
        (customHours * 60 + customMinutes).coerceAtMost(72 * 60)
    } else {
        selectedPresetMinutes
    }

    // Mode selection
    var selectedMode by remember { mutableStateOf(profile.lockdownMode) }

    fun refreshStatus() {
        if (!profile.isPaired || profile.pairedDeviceId.isNullOrBlank() || profile.authToken.isNullOrBlank()) {
            return
        }
        isLoading = true
        coroutineScope.launch {
            val res = DomApiClient.fetchDevice(
                serverUrl = profile.serverUrl,
                deviceId = profile.pairedDeviceId!!,
                authToken = profile.authToken!!
            )
            isLoading = false
            res.onSuccess { detail ->
                val currentExp = deviceDetail?.lockExpiresAt ?: 0L
                val isOptimisticallyLocked = deviceDetail?.isLocked == true && currentExp > System.currentTimeMillis()
                if (isOptimisticallyLocked && !detail.isLocked) {
                    // Retain optimistic lock state if server response hasn't updated yet
                    deviceDetail = detail.copy(
                        isLocked = true,
                        lockExpiresAt = currentExp,
                        lockdownMode = deviceDetail?.lockdownMode ?: detail.lockdownMode
                    )
                } else {
                    deviceDetail = detail
                }
                if (detail.isLocked && detail.lockdownMode.isNotBlank()) {
                    selectedMode = detail.lockdownMode
                }
            }.onFailure {
                errorMessage = "Failed to fetch device status: ${it.message}"
            }
        }
    }

    LaunchedEffect(profile.id) {
        refreshStatus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassIconButton(
                onClick = onBack,
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back"
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Remote Focus Control",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = "Partner: ${profile.pairedDeviceName ?: profile.pairedDeviceId ?: "Unknown"}",
                    fontSize = 12.sp,
                    color = colors.textMuted
                )
            }
            GlassIconButton(
                onClick = { refreshStatus() },
                imageVector = Icons.Default.Refresh,
                contentDescription = "Refresh",
                enabled = !isLoading
            )
        }

        // Live Lock Status Card
        val isLocked = deviceDetail?.isLocked ?: false
        val expiresAt = deviceDetail?.lockExpiresAt

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            glowEffect = isLocked,
            borderColor = if (isLocked) colors.danger.copy(alpha = 0.6f) else colors.primary.copy(alpha = 0.3f)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = null,
                            tint = if (isLocked) colors.danger else colors.primaryVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = if (isLocked) "Lockdown Active" else "Device Unlocked",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = if (isLocked) "Partner device is restricted" else "Sub is operating normally",
                                fontSize = 12.sp,
                                color = colors.textMuted
                            )
                        }
                    }

                    GlassBadge(
                        text = if (isLocked) "LOCKED" else "STANDBY",
                        accentColor = if (isLocked) colors.danger else colors.primaryVariant
                    )
                }

                if (isLocked && expiresAt != null && expiresAt > System.currentTimeMillis()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    GlassDivider()
                    Spacer(modifier = Modifier.height(14.dp))

                    val remainingMillis = expiresAt - System.currentTimeMillis()
                    val hours = remainingMillis / (3600 * 1000)
                    val minutes = (remainingMillis % (3600 * 1000)) / (60 * 1000)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Remaining Duration:",
                            fontSize = 13.sp,
                            color = colors.textMuted
                        )
                        Text(
                            text = "${hours}h ${minutes}m",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.accentGlow
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Lockdown Mode Selection
        Text(
            text = "Enforcement Mode",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                // Apps Lockdown
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selectedMode == "APPS_LOCKDOWN") colors.primary.copy(alpha = 0.15f)
                            else Color.Transparent
                        )
                        .clickable { selectedMode = "APPS_LOCKDOWN" }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedMode == "APPS_LOCKDOWN",
                        onClick = { selectedMode = "APPS_LOCKDOWN" },
                        colors = RadioButtonDefaults.colors(selectedColor = colors.primary)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Selected Apps Lockdown",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Blocks restricted apps while leaving phone and whitelist accessible.",
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Full Lockdown
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selectedMode == "FULL_LOCKDOWN") colors.danger.copy(alpha = 0.15f)
                            else Color.Transparent
                        )
                        .clickable { selectedMode = "FULL_LOCKDOWN" }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedMode == "FULL_LOCKDOWN",
                        onClick = { selectedMode = "FULL_LOCKDOWN" },
                        colors = RadioButtonDefaults.colors(selectedColor = colors.danger)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Full Device Lockdown",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Persistent full-screen overlay lock. Only emergency dialer allowed.",
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Duration Presets Card
        Text(
            text = "Lock Duration (Max 72 Hours)",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))

        val displayHours = effectiveDurationMinutes / 60
        val displayMins = effectiveDurationMinutes % 60
        val durationSummary = when {
            effectiveDurationMinutes <= 0 -> "0m (min 1m)"
            displayHours == 0 -> "${displayMins}m"
            displayMins == 0 -> "${displayHours}h"
            else -> "${displayHours}h ${displayMins}m"
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Selected: $durationSummary",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (effectiveDurationMinutes <= 0) colors.danger else colors.primary
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Preset Chips Row 1
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15 to "15m", 30 to "30m", 60 to "1h", 120 to "2h").forEach { (mins, label) ->
                        val isSelected = !isCustomDuration && selectedPresetMinutes == mins
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) colors.primary.copy(alpha = 0.3f)
                                    else colors.surfaceGlassLight.copy(alpha = 0.4f)
                                )
                                .clickable {
                                    isCustomDuration = false
                                    selectedPresetMinutes = mins
                                    customHours = mins / 60
                                    customMinutes = mins % 60
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) colors.primary else colors.textPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Preset Chips Row 2
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(240 to "4h", 480 to "8h", 1440 to "24h", 4320 to "72h").forEach { (mins, label) ->
                        val isSelected = !isCustomDuration && selectedPresetMinutes == mins
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) colors.primary.copy(alpha = 0.3f)
                                    else colors.surfaceGlassLight.copy(alpha = 0.4f)
                                )
                                .clickable {
                                    isCustomDuration = false
                                    selectedPresetMinutes = mins
                                    customHours = mins / 60
                                    customMinutes = mins % 60
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) colors.primary else colors.textPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Custom Duration Toggle Button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isCustomDuration) colors.primary.copy(alpha = 0.3f)
                            else colors.surfaceGlassLight.copy(alpha = 0.4f)
                        )
                        .then(
                            if (isCustomDuration) {
                                Modifier.border(1.dp, colors.primary.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            } else {
                                Modifier
                            }
                        )
                        .clickable {
                            if (!isCustomDuration) {
                                customHours = selectedPresetMinutes / 60
                                customMinutes = selectedPresetMinutes % 60
                                isCustomDuration = true
                            }
                        }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = if (isCustomDuration) colors.primary else colors.textPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Custom",
                            fontSize = 12.sp,
                            fontWeight = if (isCustomDuration) FontWeight.Bold else FontWeight.Medium,
                            color = if (isCustomDuration) colors.primary else colors.textPrimary
                        )
                    }
                }

                // Dual Rolling Counters (Hours : Minutes)
                AnimatedVisibility(visible = isCustomDuration) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        GlassDivider()
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Scroll up or down to set custom duration",
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RollingCounterWheel(
                                value = customHours,
                                onValueChange = { newHours ->
                                    customHours = newHours
                                    if (newHours >= 72) {
                                        customMinutes = 0
                                    }
                                },
                                minValue = 0,
                                maxValue = 72,
                                digits = 2,
                                label = "HOURS"
                            )

                            Text(
                                text = ":",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textMuted,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 0.dp)
                                    .offset(y = (-10).dp)
                            )

                            val maxMinsForHour = if (customHours >= 72) 0 else 59
                            RollingCounterWheel(
                                value = customMinutes.coerceAtMost(maxMinsForHour),
                                onValueChange = { newMins ->
                                    customMinutes = newMins
                                },
                                minValue = 0,
                                maxValue = maxMinsForHour,
                                digits = 2,
                                label = "MINUTES"
                            )
                        }
                    }
                }
            }
        }

        // Error message if any
        if (errorMessage != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = errorMessage ?: "",
                color = colors.danger,
                fontSize = 12.sp
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Action Buttons
        if (isLocked) {
            GlassButton(
                text = if (isActionLoading) "Transmitting Unlock..." else "Unlock Sub Device Now",
                onClick = { showUnlockConfirmDialog = true },
                enabled = !isActionLoading,
                variant = GlassButtonVariant.Primary,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            GlassButton(
                text = if (isActionLoading) "Transmitting Lockdown..." else "Lock Sub Device Now",
                onClick = {
                    if (profile.pairedDeviceId.isNullOrBlank() || profile.authToken.isNullOrBlank() || profile.privateKey.isNullOrBlank()) {
                        Toast.makeText(context, "Dom credentials missing. Re-pair device.", Toast.LENGTH_SHORT).show()
                        return@GlassButton
                    }
                    if (effectiveDurationMinutes < 1) {
                        Toast.makeText(context, "Select at least 1 minute for lockdown.", Toast.LENGTH_SHORT).show()
                        return@GlassButton
                    }

                    isActionLoading = true
                    errorMessage = null

                    coroutineScope.launch {
                        val durationMs = effectiveDurationMinutes * 60_000L
                        val latestDetail = deviceDetail ?: DomApiClient.fetchDevice(
                            serverUrl = profile.serverUrl,
                            deviceId = profile.pairedDeviceId!!,
                            authToken = profile.authToken!!
                        ).getOrNull()?.also { deviceDetail = it }

                        val allowed = latestDetail?.allowedPackages?.takeIf { it.isNotEmpty() }
                            ?: listOf("com.android.phone", "com.google.android.dialer", "com.android.calculator2")
                        val blocked = latestDetail?.blockedPackages ?: emptyList()

                        val res = DomApiClient.sendLockCommand(
                            serverUrl = profile.serverUrl,
                            deviceId = profile.pairedDeviceId!!,
                            authToken = profile.authToken!!,
                            controllerPrivKey = profile.privateKey!!,
                            durationMs = durationMs,
                            mode = selectedMode,
                            allowedPackages = allowed,
                            blockedPackages = blocked
                        )
                        isActionLoading = false

                        res.onSuccess {
                            Toast.makeText(context, "Lockdown command successfully dispatched!", Toast.LENGTH_SHORT).show()
                            val exp = System.currentTimeMillis() + durationMs
                            deviceDetail = (deviceDetail ?: DomDeviceDetail(
                                deviceId = profile.pairedDeviceId!!,
                                deviceName = profile.pairedDeviceName ?: "Sub Device",
                                allowedPackages = allowed,
                                blockedPackages = blocked
                            )).copy(
                                isLocked = true,
                                lockExpiresAt = exp,
                                lockdownMode = selectedMode
                            )
                            coroutineScope.launch {
                                delay(1200)
                                refreshStatus()
                            }
                        }.onFailure {
                            errorMessage = "Lock command failed: ${it.message}"
                        }
                    }
                },
                enabled = !isActionLoading && effectiveDurationMinutes >= 1,
                variant = GlassButtonVariant.Danger,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    // Unlock Confirmation Dialog
    if (showUnlockConfirmDialog) {
        AlertDialog(
            onDismissRequest = { if (!isActionLoading) showUnlockConfirmDialog = false },
            title = {
                Text("Confirm Emergency Unlock", fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "Are you sure you want to end the lockdown on your partner's device early? An ECDSA-signed unlock command will be dispatched immediately.",
                    color = colors.textSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                GlassButton(
                    text = "Yes, Unlock",
                    onClick = {
                        showUnlockConfirmDialog = false
                        isActionLoading = true
                        coroutineScope.launch {
                            val res = DomApiClient.sendUnlockCommand(
                                serverUrl = profile.serverUrl,
                                deviceId = profile.pairedDeviceId!!,
                                authToken = profile.authToken!!,
                                controllerPrivKey = profile.privateKey!!
                            )
                            isActionLoading = false
                            res.onSuccess {
                                Toast.makeText(context, "Device successfully unlocked!", Toast.LENGTH_SHORT).show()
                                deviceDetail = deviceDetail?.copy(
                                    isLocked = false,
                                    lockExpiresAt = null
                                )
                                coroutineScope.launch {
                                    delay(1200)
                                    refreshStatus()
                                }
                            }.onFailure {
                                errorMessage = "Unlock failed: ${it.message}"
                            }
                        }
                    },
                    variant = GlassButtonVariant.Primary
                )
            },
            dismissButton = {
                GlassButton(
                    text = "Cancel",
                    onClick = { showUnlockConfirmDialog = false },
                    variant = GlassButtonVariant.Secondary
                )
            },
            containerColor = colors.surfaceGlassLight,
            shape = RoundedCornerShape(16.dp)
        )
    }
}
