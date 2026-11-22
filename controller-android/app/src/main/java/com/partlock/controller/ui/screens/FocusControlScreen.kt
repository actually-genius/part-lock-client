package com.partlock.controller.ui.screens

import android.widget.Toast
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.controller.network.ControllerApiClient
import com.partlock.controller.ui.components.GlassButton
import com.partlock.controller.ui.components.GlassButtonVariant
import com.partlock.controller.ui.components.GlassCard
import com.partlock.controller.ui.components.GlassTopBar
import com.partlock.controller.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusControlScreen(
    deviceId: String?,
    apiClient: ControllerApiClient,
    isLocked: Boolean,
    lockedAt: Long,
    expiresAt: Long,
    allowedPackages: List<String>,
    blockedPackages: List<String>,
    onLockStateChanged: (Boolean, Long, Long) -> Unit,
    onOpenSettings: () -> Unit = {},
    onDeviceSelected: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    var selectedDurationHours by remember { mutableStateOf(4.0) }
    var reasonInput by remember { mutableStateOf("Study Focus Session") }
    var isOperating by remember { mutableStateOf(false) }

    val durations = listOf(1.0, 2.0, 4.0, 8.0, 24.0, 72.0)

    var remainingMillis by remember(expiresAt) {
        mutableStateOf(if (isLocked) expiresAt - System.currentTimeMillis() else 0L)
    }

    LaunchedEffect(isLocked, expiresAt) {
        while (isLocked && expiresAt > 0) {
            val rem = expiresAt - System.currentTimeMillis()
            remainingMillis = rem.coerceAtLeast(0L)
            if (rem <= 0) break
            delay(1000)
        }
    }

    val hours = (remainingMillis / (1000 * 60 * 60)).coerceAtLeast(0)
    val minutes = ((remainingMillis / (1000 * 60)) % 60).coerceAtLeast(0)
    val seconds = ((remainingMillis / 1000) % 60).coerceAtLeast(0)

    val expiryDateStr = remember(expiresAt) {
        if (expiresAt > 0) {
            SimpleDateFormat("EEE, MMM d @ h:mm a", Locale.getDefault()).format(Date(expiresAt))
        } else "N/A"
    }

    Scaffold(
        topBar = {
            GlassTopBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = if (isLocked) colors.danger else colors.success
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("PartLock Controller", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = colors.textPrimary)
                            Text(
                                text = if (deviceId != null) "Target: $deviceId" else "No device paired",
                                fontSize = 11.sp,
                                color = if (deviceId != null) colors.success else colors.warning
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = colors.textSecondary
                        )
                    }
                }
            )
        },
        containerColor = colors.backdrop
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (deviceId == null) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = 20.dp
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.LinkOff,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("No Partner Phone Paired", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Head over to the 'Pairing' tab to connect your partner's phone, or discover registered devices on the server.",
                            color = colors.textSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        GlassButton(
                            onClick = {
                                apiClient.getDevices { list ->
                                    if (list.isNotEmpty()) {
                                        val first = list[0].optString("deviceId")
                                        if (first.isNotEmpty()) {
                                            onDeviceSelected(first)
                                            Toast.makeText(context, "Connected to $first!", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        Toast.makeText(context, "No devices found on server. Generate PIN on partner phone first.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            variant = GlassButtonVariant.Primary,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Discover Devices on Server")
                        }
                    }
                }
            } else {
                // Large Live Status Ring
                GlassCard(
                    shape = RoundedCornerShape(24.dp),
                    glowEffect = isLocked,
                    contentPadding = 24.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .background(
                                    if (isLocked) colors.danger.copy(alpha = 0.15f) else colors.success.copy(alpha = 0.15f),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = null,
                                tint = if (isLocked) colors.danger else colors.success,
                                modifier = Modifier.size(56.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = if (isLocked) "PARTNER'S PHONE IS LOCKED" else "PHONE IS UNLOCKED",
                            color = if (isLocked) colors.danger else colors.success,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        if (isLocked) {
                            Text(
                                text = String.format("%02d:%02d:%02d", hours, minutes, seconds),
                                color = colors.primary,
                                fontSize = 38.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Expires on: $expiryDateStr",
                                color = colors.textSecondary,
                                fontSize = 13.sp
                            )
                        } else {
                            Text(
                                text = "Ready to start a new study focus session.",
                                color = colors.textSecondary,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                // 3-Day Automatic Fail-Safe Guarantee Card
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = 16.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "3-Day Auto Fail-Safe Guaranteed",
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "If not manually unlocked within 72 hours, the phone automatically unblocks all apps so your partner is never stranded.",
                                color = colors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                if (!isLocked) {
                    // Lock Configuration Card
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = 16.dp
                    ) {
                        Text(
                            "Lock Duration",
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            durations.forEach { d ->
                                val isSelected = selectedDurationHours == d
                                val label = if (d >= 24) "${(d/24).toInt()}d" else "${d.toInt()}h"
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedDurationHours = d },
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.primary,
                                        selectedLabelColor = Color.White,
                                        containerColor = colors.surfaceGlass,
                                        labelColor = colors.textSecondary
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        OutlinedTextField(
                            value = reasonInput,
                            onValueChange = { reasonInput = it },
                            label = { Text("Session Goal / Message", color = colors.textSecondary) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = colors.borderGlass,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary
                            )
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        GlassButton(
                            onClick = {
                                isOperating = true
                                apiClient.sendLockCommand(
                                    deviceId = deviceId,
                                    durationHours = selectedDurationHours,
                                    reason = reasonInput,
                                    allowedPackages = allowedPackages,
                                    blockedPackages = blockedPackages
                                ) { success, err ->
                                    isOperating = false
                                    if (success) {
                                        val now = System.currentTimeMillis()
                                        val exp = now + (selectedDurationHours * 3600 * 1000).toLong()
                                        onLockStateChanged(true, now, exp)
                                        apiClient.fetchDevice(deviceId) { dev ->
                                            if (dev != null) apiClient.onDeviceStateUpdated?.invoke(dev)
                                        }
                                        Toast.makeText(context, "Lock sent to partner!", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Lock failed: $err", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            enabled = !isOperating,
                            variant = GlassButtonVariant.Danger,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isOperating) "Locking..." else "Lock Phone",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    // Unlock Card
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = 16.dp
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "Early Release Authorization",
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "Only you as the controller can unlock the device before the 3-day deadline. Your ECC signature will be verified by the partner's phone.",
                                color = colors.textSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))

                            GlassButton(
                                onClick = {
                                    isOperating = true
                                    apiClient.sendUnlockCommand(deviceId) { success, err ->
                                        isOperating = false
                                        if (success) {
                                            onLockStateChanged(false, 0L, 0L)
                                            apiClient.fetchDevice(deviceId) { dev ->
                                                if (dev != null) apiClient.onDeviceStateUpdated?.invoke(dev)
                                            }
                                            Toast.makeText(context, "Unlock confirmed!", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "Unlock failed: $err", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                },
                                enabled = !isOperating,
                                variant = GlassButtonVariant.Primary,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.LockOpen, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isOperating) "Unlocking..." else "Unlock Phone",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Security Cryptography Info
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = 16.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = colors.warning, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("ECC Cryptographic Integrity", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Key Fingerprint: (ECC active)",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    )
                    Text(
                        text = "Algorithm: ECDSA P-256 (secp256r1) with SHA-256",
                        color = colors.textTertiary,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
