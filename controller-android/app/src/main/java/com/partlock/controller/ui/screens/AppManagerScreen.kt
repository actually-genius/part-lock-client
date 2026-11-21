package com.partlock.controller.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.controller.network.ControllerApiClient
import com.partlock.controller.network.DeviceApp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppManagerScreen(
    deviceId: String?,
    apiClient: ControllerApiClient,
    apps: List<DeviceApp>,
    allowedPackages: Set<String>,
    blockedPackages: Set<String>,
    onPolicyUpdated: (Set<String>, Set<String>) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    
    // Stable set for user edits that won't be wiped by recompositions
    var currentBlocked by remember { mutableStateOf(blockedPackages.toMutableSet()) }
    var isSubmitting by remember { mutableStateOf(false) }

    // Synchronize initial state when blockedPackages arrives from server
    LaunchedEffect(blockedPackages) {
        if (blockedPackages.isNotEmpty() || currentBlocked.isEmpty()) {
            currentBlocked = blockedPackages.toMutableSet()
        }
    }

    val categories = listOf("All", "Social", "Games", "Entertainment", "Productivity", "Communication", "Other")

    val filteredApps = remember(apps, searchQuery, selectedCategory, currentBlocked) {
        apps.filter { app ->
            val matchesSearch = app.label.contains(searchQuery, ignoreCase = true) ||
                    app.packageName.contains(searchQuery, ignoreCase = true)
            val matchesCategory = selectedCategory == "All" || app.category.equals(selectedCategory, ignoreCase = true)
            matchesSearch && matchesCategory
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Partner App Controls", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text(
                            text = if (deviceId != null) "Managing: $deviceId (${apps.size} installed)" else "No device paired",
                            fontSize = 12.sp,
                            color = if (deviceId != null) Color(0xFF10B981) else Color(0xFFF59E0B)
                        )
                    }
                },
                actions = {
                    if (deviceId != null) {
                        IconButton(
                            onClick = {
                                apiClient.fetchDevice(deviceId) { dev ->
                                    if (dev != null) {
                                        apiClient.onDeviceStateUpdated?.invoke(dev)
                                        Toast.makeText(context, "Refreshed apps from server!", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Apps", tint = Color(0xFF10B981))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            Surface(
                color = Color(0xFF0F172A),
                tonalElevation = 8.dp,
                shadowElevation = 16.dp
            ) {
                if (deviceId != null && apps.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "${currentBlocked.size} apps blocked",
                                color = Color(0xFFEF4444),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "${apps.size - currentBlocked.size} apps allowed",
                                color = Color(0xFF10B981),
                                fontSize = 12.sp
                            )
                        }

                        Button(
                            onClick = {
                                isSubmitting = true
                                val allowed = apps.map { it.packageName }.filter { !currentBlocked.contains(it) }
                                apiClient.sendPolicyUpdate(deviceId, allowed, currentBlocked.toList()) { success, err ->
                                    isSubmitting = false
                                    if (success) {
                                        Toast.makeText(context, "Policy signed with ECC & deployed!", Toast.LENGTH_SHORT).show()
                                        onPolicyUpdated(allowed.toSet(), currentBlocked.toSet())
                                    } else {
                                        Toast.makeText(context, "Failed: $err", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            enabled = !isSubmitting,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isSubmitting) "Signing..." else "Sign & Apply Policy")
                        }
                    }
                } else if (deviceId == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "⚠️ Pair with your partner's phone in the Pairing tab to apply app rules.",
                            color = Color(0xFFF59E0B),
                            fontSize = 13.sp
                        )
                    }
                }
            }
        },
        containerColor = Color(0xFF020617)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search partner's apps...", color = Color(0xFF64748B)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFF94A3B8)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear", tint = Color(0xFF94A3B8))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF10B981),
                    unfocusedBorderColor = Color(0xFF334155),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Category Filter Pills
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { cat ->
                    val isSelected = selectedCategory == cat
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF10B981),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF1E293B),
                            labelColor = Color(0xFF94A3B8)
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Presets row: "Study Mode", "Strict: Block All", "Allow All"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val newBlocked = currentBlocked.toMutableSet()
                        apps.forEach { app ->
                            if (app.category in listOf("Social", "Games", "Entertainment") ||
                                app.packageName.contains("imo", ignoreCase = true) ||
                                app.packageName.contains("soroush", ignoreCase = true) ||
                                app.packageName.contains("mmdt", ignoreCase = true) ||
                                app.label.contains("imo", ignoreCase = true) ||
                                app.label.contains("سروش", ignoreCase = true)) {
                                newBlocked.add(app.packageName)
                            }
                        }
                        currentBlocked = newBlocked
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF59E0B)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Study Preset", fontSize = 11.sp)
                }

                OutlinedButton(
                    onClick = {
                        val essentialPkgs = setOf(
                            "com.android.phone",
                            "com.google.android.dialer",
                            "com.sec.android.app.popupcalculator",
                            "com.miui.calculator",
                            "com.android.calculator2",
                            "com.samsung.android.calendar",
                            "com.xiaomi.calendar",
                            "com.sec.android.app.clockpackage",
                            "com.android.deskclock"
                        )
                        val newBlocked = apps.map { it.packageName }.filter { !essentialPkgs.contains(it) }.toMutableSet()
                        currentBlocked = newBlocked
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                    modifier = Modifier.weight(1.1f)
                ) {
                    Text("Strict: Block All", fontSize = 11.sp)
                }

                OutlinedButton(
                    onClick = {
                        currentBlocked = mutableSetOf()
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8)),
                    modifier = Modifier.weight(0.9f)
                ) {
                    Text("Allow All", fontSize = 11.sp)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // App List
            if (apps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.PhoneAndroid,
                            contentDescription = null,
                            tint = Color(0xFF475569),
                            modifier = Modifier.size(60.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No apps synced yet",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap 'Scan & Sync Installed Apps' on your partner's phone.",
                            color = Color(0xFF94A3B8),
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 100.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isBlocked = currentBlocked.contains(app.packageName)

                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isBlocked) Color(0xFF1E1E2E) else Color(0xFF1E293B)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    // Letter Avatar
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .background(
                                                if (isBlocked) Color(0xFFEF4444).copy(alpha = 0.2f) else Color(0xFF10B981).copy(alpha = 0.2f),
                                                CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = app.label.take(1).uppercase(),
                                            color = if (isBlocked) Color(0xFFEF4444) else Color(0xFF10B981),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column {
                                        Text(
                                            text = app.label,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = app.category,
                                                color = Color(0xFF94A3B8),
                                                fontSize = 12.sp
                                            )
                                            if (app.isSystemApp) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "• System",
                                                    color = Color(0xFF64748B),
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                    }
                                }

                                // Toggle Switch
                                Column(horizontalAlignment = Alignment.End) {
                                    Switch(
                                        checked = !isBlocked,
                                        onCheckedChange = { allowed ->
                                            val updated = currentBlocked.toMutableSet()
                                            if (allowed) {
                                                updated.remove(app.packageName)
                                            } else {
                                                updated.add(app.packageName)
                                            }
                                            currentBlocked = updated
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color(0xFF10B981),
                                            checkedTrackColor = Color(0xFF10B981).copy(alpha = 0.4f),
                                            uncheckedThumbColor = Color(0xFFEF4444),
                                            uncheckedTrackColor = Color(0xFFEF4444).copy(alpha = 0.3f)
                                        )
                                    )
                                    Text(
                                        text = if (isBlocked) "BLOCKED" else "ALLOWED",
                                        color = if (isBlocked) Color(0xFFEF4444) else Color(0xFF10B981),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
