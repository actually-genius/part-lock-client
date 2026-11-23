package com.partlock.unified.onboarding

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import com.partlock.unified.ui.components.GlassButton
import com.partlock.unified.ui.components.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun OnboardingWizard(
    profileManager: ProfileManager,
    permissionChecker: PermissionChecker,
    onComplete: (Profile) -> Unit,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null
) {
    var currentStep by remember { mutableStateOf(1) } // 1: Role, 2: Permissions, 3: Server
    var selectedRole by remember { mutableStateOf<ProfileRole?>(null) }
    var profileName by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf("https://") }
    var permissionIndex by remember { mutableStateOf(0) }
    var pingStatus by remember { mutableStateOf<String?>(null) }
    var isPinging by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    // Real-time permission refresh when user returns from system settings
    var refreshTrigger by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissions = remember(selectedRole, refreshTrigger) {
        selectedRole?.let { permissionChecker.getPermissionsForRole(it) } ?: emptyList()
    }

    // Intercept back button to navigate back one step in the wizard
    val canGoBackInWizard = currentStep > 1 || (currentStep == 1 && onCancel != null)
    BackHandler(enabled = canGoBackInWizard) {
        when {
            currentStep == 3 -> {
                currentStep = 2
                permissionIndex = (permissions.size - 1).coerceAtLeast(0)
            }
            currentStep == 2 -> {
                if (permissionIndex > 0) {
                    permissionIndex--
                } else {
                    currentStep = 1
                }
            }
            currentStep == 1 -> {
                onCancel?.invoke()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(scrollState),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "PartLock Setup",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
        )

        Text(
            text = "Configure your profile, permissions, and network",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 16.dp)
        )

        StepIndicator(currentStep = currentStep, modifier = Modifier.padding(bottom = 24.dp))

        AnimatedContent(
            targetState = currentStep,
            transitionSpec = {
                fadeIn() + slideInHorizontally() togetherWith fadeOut() + slideOutHorizontally()
            },
            label = "onboardingSteps"
        ) { step ->
            when (step) {
                1 -> StepRoleSelection(
                    selectedRole = selectedRole,
                    profileName = profileName,
                    onRoleSelected = {
                        selectedRole = it
                        if (profileName.isBlank()) {
                            profileName = if (it == ProfileRole.DOM) "Dom Profile" else "Sub Device"
                        }
                    },
                    onNameChanged = { profileName = it },
                    onNext = {
                        if (selectedRole != null && profileName.isNotBlank()) {
                            permissionIndex = 0
                            currentStep = 2
                        }
                    },
                    onCancel = onCancel
                )

                2 -> StepPermissionGate(
                    permissions = permissions,
                    currentIndex = permissionIndex,
                    onGrantPermission = { item ->
                        try {
                            context.startActivity(item.intentAction())
                        } catch (_: Exception) {
                            try {
                                val fallback = android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:${context.packageName}")
                                ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                                context.startActivity(fallback)
                            } catch (_: Exception) {}
                        }
                    },
                    onNext = {
                        if (permissionIndex < permissions.size - 1) {
                            permissionIndex++
                        } else {
                            currentStep = 3
                        }
                    },
                    onBack = {
                        if (permissionIndex > 0) {
                            permissionIndex--
                        } else {
                            currentStep = 1
                        }
                    }
                )

                3 -> StepServerSetup(
                    serverUrl = serverUrl,
                    pingStatus = pingStatus,
                    isPinging = isPinging,
                    onUrlChanged = {
                        serverUrl = it
                        pingStatus = null
                    },
                    onTestConnection = {
                        coroutineScope.launch {
                            isPinging = true
                            pingStatus = testConnection(serverUrl)
                            isPinging = false
                        }
                    },
                    onFinish = {
                        val role = selectedRole ?: ProfileRole.SUB
                        val cleanUrl = serverUrl.trim().trimEnd('/')
                        val finalUrl = if (cleanUrl.isNotBlank() && !cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
                            "http://$cleanUrl"
                        } else {
                            cleanUrl
                        }
                        val newProfile = Profile(
                            name = profileName.ifBlank { if (role == ProfileRole.DOM) "Dom Profile" else "Sub Device" },
                            role = role,
                            serverUrl = finalUrl
                        )
                        profileManager.addProfile(newProfile)
                        onComplete(newProfile)
                    },
                    onBack = { currentStep = 2 }
                )
            }
        }
    }
}

@Composable
private fun StepRoleSelection(
    selectedRole: ProfileRole?,
    profileName: String,
    onRoleSelected: (ProfileRole) -> Unit,
    onNameChanged: (String) -> Unit,
    onNext: () -> Unit,
    onCancel: (() -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Step 1: Choose Profile Role",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Text(
            text = "Select whether this profile will supervise other devices (Dom) or enforce focus lockdown on this device (Sub).",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 16.dp)
        )

        // Dom Card
        RoleCard(
            title = "Dom (Controller)",
            subtitle = "Supervisor & Controller",
            description = "Issue signed lock/unlock commands, manage application blacklists, monitor device status, and receive real-time tamper alerts.",
            isSelected = selectedRole == ProfileRole.DOM,
            badgeColor = MaterialTheme.colorScheme.primary,
            onClick = { onRoleSelected(ProfileRole.DOM) }
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Sub Card
        RoleCard(
            title = "Sub (Client)",
            subtitle = "Focus Lockdown Device",
            description = "Enforces strict focus lockouts, application blocking overlay, 72-hour failsafe auto-unlock, and inventory auto-sync.",
            isSelected = selectedRole == ProfileRole.SUB,
            badgeColor = Color(0xFF00E676),
            onClick = { onRoleSelected(ProfileRole.SUB) }
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Profile Name Input
        OutlinedTextField(
            value = profileName,
            onValueChange = onNameChanged,
            label = { Text("Profile Name") },
            placeholder = { Text("e.g., Work Dom, My Phone Sub") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            )
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Role switch constraint note
        GlassCard(glowEffect = false) {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Role Constraint: You can switch this profile's role later in Settings only if it is not actively paired to another device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (onCancel != null) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White.copy(alpha = 0.8f)),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f))
                ) {
                    Text("Cancel")
                }
            }
            GlassButton(
                onClick = onNext,
                enabled = selectedRole != null && profileName.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text("Next: Permissions")
            }
        }
    }
}

@Composable
private fun RoleCard(
    title: String,
    subtitle: String,
    description: String,
    isSelected: Boolean,
    badgeColor: Color,
    onClick: () -> Unit
) {
    val borderColor = if (isSelected) badgeColor else Color.White.copy(alpha = 0.15f)
    val bgColor = if (isSelected) badgeColor.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.04f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(if (isSelected) 2.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = badgeColor)
                }
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .border(2.dp, if (isSelected) badgeColor else Color.White.copy(alpha = 0.4f), CircleShape)
                        .background(if (isSelected) badgeColor else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = description, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
        }
    }
}

@Composable
private fun StepPermissionGate(
    permissions: List<PermissionItem>,
    currentIndex: Int,
    onGrantPermission: (PermissionItem) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit
) {
    if (permissions.isEmpty()) {
        Text("No permissions required for this profile.", color = Color.White)
        return
    }

    val currentPermission = permissions.getOrNull(currentIndex) ?: permissions.first()
    val isGranted = currentPermission.isGranted

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Step 2: Permissions (${currentIndex + 1} of ${permissions.size})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            // Status chip
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isGranted) Color(0xFF00E676).copy(alpha = 0.2f) else Color(0xFFFF5252).copy(alpha = 0.2f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (isGranted) "Granted" else "Required",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isGranted) Color(0xFF00E676) else Color(0xFFFF5252)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Permission Card
        GlassCard(glowEffect = isGranted) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.Security,
                        contentDescription = null,
                        tint = if (isGranted) Color(0xFF00E676) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = currentPermission.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Why this is required:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = currentPermission.rationale,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                )

                Text(
                    text = "How to grant:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = currentPermission.instructions,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
                )

                if (!isGranted) {
                    Button(
                        onClick = { onGrantPermission(currentPermission) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Grant Permission in Settings")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF00E676))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Permission Granted Successfully",
                            color = Color(0xFF00E676),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Next / Back buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.weight(1f)
            ) {
                Text("Back")
            }

            Spacer(modifier = Modifier.width(16.dp))

            GlassButton(
                onClick = onNext,
                enabled = isGranted, // LOCKED until current permission is granted!
                modifier = Modifier.weight(1f)
            ) {
                Text(if (currentIndex < permissions.size - 1) "Next Permission" else "Next: Server Setup")
            }
        }
    }
}

@Composable
private fun StepServerSetup(
    serverUrl: String,
    pingStatus: String?,
    isPinging: Boolean,
    onUrlChanged: (String) -> Unit,
    onTestConnection: () -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Step 3: Server Address",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Text(
            text = "Enter the PartLock coordinator server address. Test the connection before proceeding.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 16.dp)
        )

        OutlinedTextField(
            value = serverUrl,
            onValueChange = onUrlChanged,
            label = { Text("Server URL") },
            placeholder = { Text("https://example.com:8443") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            )
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Test connection button
        Button(
            onClick = onTestConnection,
            enabled = !isPinging && serverUrl.isNotBlank() && serverUrl.startsWith("http"),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.15f))
        ) {
            if (isPinging) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Testing Connection...")
            } else {
                Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Test Connection")
            }
        }

        // Ping result badge
        if (pingStatus != null) {
            Spacer(modifier = Modifier.height(12.dp))
            val isSuccess = pingStatus.startsWith("PASS") || pingStatus.contains("Connected") || pingStatus.contains("ms")
            val chipBg = if (isSuccess) Color(0xFF00E676).copy(alpha = 0.15f) else Color(0xFFFF5252).copy(alpha = 0.15f)
            val chipColor = if (isSuccess) Color(0xFF00E676) else Color(0xFFFF5252)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(chipBg)
                    .border(1.dp, chipColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isSuccess) Icons.Default.CheckCircle else Icons.Default.Error,
                        contentDescription = null,
                        tint = chipColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = pingStatus, color = chipColor, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.weight(1f)
            ) {
                Text("Back")
            }

            Spacer(modifier = Modifier.width(16.dp))

            GlassButton(
                onClick = onFinish,
                enabled = serverUrl.isNotBlank() && serverUrl.startsWith("http"),
                modifier = Modifier.weight(1f)
            ) {
                Text("Finish & Activate")
            }
        }
    }
}

private suspend fun testConnection(rawUrl: String): String = withContext(Dispatchers.IO) {
    try {
        val clean = rawUrl.trim().trimEnd('/')
        if (clean.isBlank()) return@withContext "FAIL: Empty server URL"
        val formatted = if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            "http://$clean"
        } else {
            clean
        }
        val start = System.currentTimeMillis()
        val endpoint = if (formatted.endsWith("/api/health")) formatted else "$formatted/api/health"
        val url = URL(endpoint)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
            requestMethod = "GET"
            instanceFollowRedirects = true
        }
        val code = conn.responseCode
        val latency = System.currentTimeMillis() - start
        conn.disconnect()
        if (code in 200..399) {
            "PASS: Connected successfully (${latency}ms)"
        } else {
            "WARN: Server returned HTTP $code (${latency}ms)"
        }
    } catch (e: Exception) {
        "FAIL: ${e.message ?: "Connection error"}"
    }
}
