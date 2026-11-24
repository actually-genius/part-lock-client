package com.partlock.unified.dom

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.partlock.unified.dom.data.DeviceApp
import com.partlock.unified.dom.network.DomApiClient
import com.partlock.unified.dom.utils.DomIconLoader
import com.partlock.unified.profile.Profile
import com.partlock.unified.ui.components.*
import com.partlock.unified.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.launch

/**
 * Dom Partner App Manager Screen
 * Allows supervisor Dom to inspect apps installed on the partner's Sub device and toggle restriction policies.
 */
@Composable
fun DomAppManagerScreen(
    profile: Profile,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val coroutineScope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<DeviceApp>>(emptyList()) }
    var initialBlockedPackages by remember { mutableStateOf<Set<String>>(emptySet()) }
    var currentBlockedPackages by remember { mutableStateOf<Set<String>>(emptySet()) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("ALL") }
    var isLoading by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = searchQuery.isNotEmpty()) {
        searchQuery = ""
    }

    BackHandler(enabled = searchQuery.isEmpty()) {
        onBack()
    }

    fun loadApps() {
        if (!profile.isPaired || profile.pairedDeviceId.isNullOrBlank() || profile.authToken.isNullOrBlank()) {
            return
        }

        isLoading = true
        errorMessage = null

        coroutineScope.launch {
            // Fetch current device policy from server so we know the true list of blocked packages
            val devRes = DomApiClient.fetchDevice(
                serverUrl = profile.serverUrl,
                deviceId = profile.pairedDeviceId!!,
                authToken = profile.authToken!!
            )
            val serverBlocked = devRes.getOrNull()?.blockedPackages?.toSet() ?: emptySet()

            val res = DomApiClient.fetchAppInventory(
                serverUrl = profile.serverUrl,
                deviceId = profile.pairedDeviceId!!,
                authToken = profile.authToken!!
            )

            isLoading = false
            res.onSuccess { appList ->
                initialBlockedPackages = serverBlocked
                currentBlockedPackages = serverBlocked
                apps = appList.map { it.copy(isBlocked = serverBlocked.contains(it.packageName)) }

                // Trigger icon pre-fetch if enabled
                if (profile.displayAppIcons) {
                    DomIconLoader.fetchDeviceIcons(
                        serverUrl = profile.serverUrl,
                        deviceId = profile.pairedDeviceId!!,
                        authToken = profile.authToken,
                        displayAppIcons = true
                    )
                }
            }.onFailure { err ->
                val msg = err.message ?: "Unknown error"
                errorMessage = if (msg.contains("No app inventory", ignoreCase = true)) {
                    "No apps uploaded yet by Sub device. Tap 'Scan & Sync Installed Apps' on the Sub device to sync."
                } else {
                    "Failed to load apps: $msg"
                }
            }
        }
    }

    LaunchedEffect(profile.id) {
        loadApps()
    }

    val filteredApps = remember(apps, searchQuery, selectedFilter, currentBlockedPackages) {
        apps.filter { app ->
            val matchesSearch = searchQuery.isBlank() ||
                    app.label.contains(searchQuery, ignoreCase = true) ||
                    app.packageName.contains(searchQuery, ignoreCase = true)

            val isBlocked = currentBlockedPackages.contains(app.packageName)

            val matchesFilter = when (selectedFilter) {
                "BLOCKED" -> isBlocked
                "ALLOWED" -> !isBlocked
                "SOCIAL" -> app.category.equals("social", ignoreCase = true)
                "GAMES" -> app.category.contains("game", ignoreCase = true)
                "SYSTEM" -> app.isSystemApp
                else -> true
            }

            matchesSearch && matchesFilter
        }
    }

    val hasPendingChanges = remember(initialBlockedPackages, currentBlockedPackages) {
        initialBlockedPackages != currentBlockedPackages
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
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
                    text = "Partner App Inventory",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = "${apps.size} installed apps • ${currentBlockedPackages.size} restricted",
                    fontSize = 12.sp,
                    color = colors.textMuted
                )
            }
            GlassIconButton(
                onClick = { loadApps() },
                imageVector = Icons.Default.Refresh,
                contentDescription = "Refresh",
                enabled = !isLoading
            )
        }

        // Search Input
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search apps or packages...", color = colors.textMuted) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = colors.textMuted)
            },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear", tint = colors.textMuted)
                    }
                }
            },
            colors = GlassTextFieldDefaults.colors(),
            singleLine = true,
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Filter Pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("ALL" to "All", "BLOCKED" to "Restricted", "ALLOWED" to "Allowed", "SOCIAL" to "Social").forEach { (key, label) ->
                val isSelected = selectedFilter == key
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) colors.primary.copy(alpha = 0.3f)
                            else colors.surfaceGlassLight.copy(alpha = 0.4f)
                        )
                        .clickable { selectedFilter = key }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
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

        Spacer(modifier = Modifier.height(12.dp))

        // App List
        Box(modifier = Modifier.weight(1f)) {
            if (isLoading && apps.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
            } else if (filteredApps.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "No apps matching '$searchQuery'" else "No apps found",
                        color = colors.textMuted,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isBlocked = currentBlockedPackages.contains(app.packageName)

                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = 12.dp,
                            borderColor = if (isBlocked) colors.danger.copy(alpha = 0.4f) else null
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DomIconLoader.AppIconView(
                                    packageName = app.packageName,
                                    label = app.label,
                                    category = app.category,
                                    deviceId = profile.pairedDeviceId,
                                    displayAppIcons = profile.displayAppIcons
                                )

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = colors.textPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = app.packageName,
                                        fontSize = 11.sp,
                                        color = colors.textMuted,
                                        maxLines = 1
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        GlassBadge(
                                            text = app.category.uppercase(),
                                            accentColor = colors.accentGlow
                                        )
                                        if (app.isSystemApp) {
                                            GlassBadge(
                                                text = "SYSTEM",
                                                accentColor = Color(0xFF90A4AE)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                // Block / Unblock Toggle Button
                                GlassButton(
                                    text = if (isBlocked) "Blocked" else "Allow",
                                    onClick = {
                                        currentBlockedPackages = if (isBlocked) {
                                            currentBlockedPackages - app.packageName
                                        } else {
                                            currentBlockedPackages + app.packageName
                                        }
                                        apps = apps.map {
                                            if (it.packageName == app.packageName) it.copy(isBlocked = !isBlocked) else it
                                        }
                                    },
                                    variant = if (isBlocked) GlassButtonVariant.Danger else GlassButtonVariant.Secondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky Bottom Save Changes Bar
        if (hasPendingChanges) {
            Spacer(modifier = Modifier.height(12.dp))
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                glowEffect = true,
                contentPadding = 12.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Unsaved Policy Changes",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Modified ${Math.abs(currentBlockedPackages.size - initialBlockedPackages.size)} app rules",
                            fontSize = 11.sp,
                            color = colors.accentGlow
                        )
                    }

                    GlassButton(
                        text = if (isSaving) "Pushing..." else "Push Policy to Sub",
                        onClick = {
                            if (profile.pairedDeviceId.isNullOrBlank() || profile.authToken.isNullOrBlank() || profile.privateKey.isNullOrBlank()) {
                                Toast.makeText(context, "Credentials missing", Toast.LENGTH_SHORT).show()
                                return@GlassButton
                            }

                            isSaving = true
                            coroutineScope.launch {
                                val allPkgs = apps.map { it.packageName }
                                val blockedList = currentBlockedPackages.toList()
                                val allowedList = allPkgs.filter { !currentBlockedPackages.contains(it) }

                                val res = DomApiClient.updatePolicy(
                                    serverUrl = profile.serverUrl,
                                    deviceId = profile.pairedDeviceId!!,
                                    authToken = profile.authToken!!,
                                    controllerPrivKey = profile.privateKey!!,
                                    allowedPackages = allowedList,
                                    blockedPackages = blockedList
                                )

                                isSaving = false
                                res.onSuccess {
                                    initialBlockedPackages = currentBlockedPackages
                                    apps = apps.map { it.copy(isBlocked = currentBlockedPackages.contains(it.packageName)) }
                                    Toast.makeText(context, "App restriction policy updated on Sub!", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, "Policy update failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        enabled = !isSaving,
                        variant = GlassButtonVariant.Primary
                    )
                }
            }
        }
    }
}
