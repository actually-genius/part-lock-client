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
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = if (isLocked) Color(0xFFEF4444) else Color(0xFF10B981)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("PartLock Controller", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(
                                text = if (deviceId != null) "Target: $deviceId" else "No device paired",
                                fontSize = 11.sp,
                                color = if (deviceId != null) Color(0xFF10B981) else Color(0xFFF59E0B)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Server Settings",
                            tint = Color(0xFF94A3B8)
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
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (deviceId == null) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.LinkOff,
                            contentDescription = null,
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("No Partner Phone Paired", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Head over to the 'Pairing' tab to connect your partner's phone, or discover registered devices on the server.",
                            color = Color(0xFF94A3B8),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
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
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Discover Devices on Server")
                        }
                    }
                }
            } else {
                // Large Live Status Ring
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .background(
                                    if (isLocked) Color(0xFFEF4444).copy(alpha = 0.15f) else Color(0xFF10B981).copy(alpha = 0.15f),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = null,
                                tint = if (isLocked) Color(0xFFEF4444) else Color(0xFF10B981),
                                modifier = Modifier.size(56.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = if (isLocked) "PARTNER'S PHONE IS LOCKED" else "PHONE IS UNLOCKED",
                            color = if (isLocked) Color(0xFFEF4444) else Color(0xFF10B981),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        if (isLocked) {
                            Text(
                                text = String.format("%02d:%02d:%02d", hours, minutes, seconds),
                                color = Color(0xFF38BDF8),
                                fontSize = 38.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Expires on: $expiryDateStr",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp
                            )
                        } else {
                            Text(
                                text = "Ready to start a new study focus session.",
                                color = Color(0xFF94A3B8),
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                // 3-Day Automatic Fail-Safe Guarantee Card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "3-Day Auto Fail-Safe Guaranteed",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "If not manually unlocked within 72 hours, the phone automatically unblocks all apps so your partner is never stranded.",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                if (!isLocked) {
                    // Lock Configuration Card
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "Lock Duration",
                                color = Color.White,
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
                                            selectedContainerColor = Color(0xFF10B981),
                                            selectedLabelColor = Color.Black,
                                            containerColor = Color(0xFF0F172A),
                                            labelColor = Color(0xFFCBD5E1)
                                        )
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            OutlinedTextField(
                                value = reasonInput,
                                onValueChange = { reasonInput = it },
                                label = { Text("Session Goal / Message") },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color(0xFF334155),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            Button(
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
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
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
                    }
                } else {
                    // Unlock Card
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "Early Release Authorization",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "Only you as the controller can unlock the device before the 3-day deadline. Your ECC signature will be verified by the partner's phone.",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))

                            Button(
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
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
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
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("ECC Cryptographic Integrity", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Key Fingerprint: (ECC removed)",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                        )
                        Text(
                            text = "Algorithm: ECDSA P-256 (secp256r1) with SHA-256",
                            color = Color(0xFF64748B),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}
