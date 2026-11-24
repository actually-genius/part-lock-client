package com.partlock.unified.ui.settings

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.bridge.NativeUnifiedBridge
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.sub.sync.AutoSyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import com.partlock.unified.ui.components.GlassButton
import com.partlock.unified.ui.components.GlassButtonVariant
import com.partlock.unified.ui.components.GlassCard
import com.partlock.unified.ui.components.GlassDivider
import com.partlock.unified.ui.components.GlassTextFieldDefaults
import com.partlock.unified.ui.components.GlassTopBar
import com.partlock.unified.ui.components.ThemeSelector
import com.partlock.unified.ui.theme.AppTheme
import com.partlock.unified.ui.theme.LiquidGlassTheme
import com.partlock.unified.ui.theme.ThemePreferences
import com.partlock.unified.utils.AppLogger
import com.partlock.unified.utils.VpnHelper
import java.text.SimpleDateFormat
import java.util.*

enum class UnifiedSettingsSection(val title: String, val icon: ImageVector) {
    APPEARANCE("Appearance", Icons.Default.Palette),
    SYNC("Sync", Icons.Default.Sync),
    ICONS("Icons", Icons.Default.Apps),
    LOCKDOWN("Lockdown", Icons.Default.Lock),
    NETWORK("Network", Icons.Default.Wifi),
    DIAGNOSTICS("Diagnostics", Icons.Default.BugReport),
    PROFILE_ROLE("Profile & Role", Icons.Default.AccountCircle)
}

@Composable
fun UnifiedSettingsScreen(
    profile: Profile,
    onBack: () -> Unit,
    onProfileDeleted: () -> Unit
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val themeController = LiquidGlassTheme.controller
    val themePreferences = remember { ThemePreferences(context) }
    var currentTheme by remember { mutableStateOf(themePreferences.getTheme()) }

    val profileManager = remember { ProfileManager.getInstance(context) }
    val subPrefs = remember(profile.id) { SubPreferences(context, profile.id) }

    var selectedSection by remember { mutableStateOf(UnifiedSettingsSection.APPEARANCE) }

    // Sync state
    var autoSyncEnabled by remember { mutableStateOf(profile.autoSyncEnabled) }
    var isManualSyncing by remember { mutableStateOf(false) }
    var manualSyncResult by remember { mutableStateOf<String?>(null) }

    // Icons state
    var uploadAppIcons by remember { mutableStateOf(profile.uploadAppIcons) }
    var displayAppIcons by remember { mutableStateOf(profile.displayAppIcons) }

    // Lockdown state
    var lockdownMode by remember { mutableStateOf(profile.lockdownMode) }
    var disableVpnOnLockdown by remember { mutableStateOf(profile.disableVpnOnLockdown) }
    var isDeviceLocked by remember(profile.id) { mutableStateOf(subPrefs.isLocked) }

    DisposableEffect(subPrefs) {
        isDeviceLocked = subPrefs.isLocked
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            isDeviceLocked = subPrefs.isLocked
        }
        subPrefs.registerChangeListener(listener)
        onDispose {
            subPrefs.unregisterChangeListener(listener)
        }
    }

    // Network & VPN state
    var serverInput by remember { mutableStateOf(profile.serverUrl) }
    var pingStatus by remember { mutableStateOf<String?>(null) }
    var isPingSuccess by remember { mutableStateOf(false) }
    var isPinging by remember { mutableStateOf(false) }
    var isVpnActive by remember { mutableStateOf(VpnHelper.isVpnActive(context)) }

    // Profile & Role state
    var profileNameInput by remember { mutableStateOf(profile.name) }
    var currentRole by remember { mutableStateOf(profile.role) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()

    // Intercept back button to dismiss dialog or return to dashboard
    BackHandler(enabled = showDeleteConfirmDialog) {
        showDeleteConfirmDialog = false
    }

    BackHandler(enabled = !showDeleteConfirmDialog) {
        onBack()
    }

    LaunchedEffect(Unit) {
        isVpnActive = VpnHelper.isVpnActive(context)
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = {
                Text("Delete Profile '${profile.name}'?", fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "This will remove this profile and all its configured credentials. If it is paired, unpair first.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                GlassButton(
                    onClick = {
                        if (subPrefs.isLocked) {
                            Toast.makeText(context, "Cannot delete profile during active lockdown!", Toast.LENGTH_SHORT).show()
                            showDeleteConfirmDialog = false
                            return@GlassButton
                        }
                        profileManager.deleteProfile(profile.id)
                        showDeleteConfirmDialog = false
                        onProfileDeleted()
                    },
                    variant = GlassButtonVariant.Danger
                ) {
                    Text("Delete Profile")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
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
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            "${profile.name} Settings",
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.primary
                        )
                    }
                }
            )
        },
        containerColor = Color.Transparent
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 7-tab Liquid Glass Tab Bar
            UnifiedSettingsTabBar(
                selectedSection = selectedSection,
                onSectionSelected = { selectedSection = it }
            )

            // Animated Page Views
            AnimatedContent(
                targetState = selectedSection,
                transitionSpec = {
                    if (targetState.ordinal > initialState.ordinal) {
                        slideInHorizontally { width -> width / 3 } + fadeIn() togetherWith
                            slideOutHorizontally { width -> -width / 3 } + fadeOut()
                    } else {
                        slideInHorizontally { width -> -width / 3 } + fadeIn() togetherWith
                            slideOutHorizontally { width -> width / 3 } + fadeOut()
                    }.using(SizeTransform(clip = false))
                },
                label = "UnifiedSettingsSectionTransition",
                modifier = Modifier.weight(1f)
            ) { section ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    when (section) {
                        UnifiedSettingsSection.APPEARANCE -> {
                            AppearanceSection(
                                currentTheme = currentTheme,
                                onThemeSelected = { newTheme ->
                                    currentTheme = newTheme
                                    profile.selectedTheme = newTheme.id
                                    profileManager.updateProfile(profile)
                                    themePreferences.setTheme(newTheme)
                                    themeController.setTheme(newTheme)
                                    AppLogger.i("Settings", "Theme changed to: ${newTheme.displayName}")
                                }
                            )
                        }
                        UnifiedSettingsSection.SYNC -> {
                            SyncSection(
                                autoSyncEnabled = autoSyncEnabled,
                                onAutoSyncChange = { checked ->
                                    autoSyncEnabled = checked
                                    profile.autoSyncEnabled = checked
                                    profileManager.updateProfile(profile)
                                },
                                lastSyncTimestamp = subPrefs.lastSyncTimestamp,
                                manualSyncResult = manualSyncResult,
                                isManualSyncing = isManualSyncing,
                                onManualSync = {
                                    isManualSyncing = true
                                    manualSyncResult = "Syncing with server..."
                                    AutoSyncManager.getInstance(context).triggerManualSync(profile.id) { success, count ->
                                        isManualSyncing = false
                                        manualSyncResult = if (success) "Successfully synced $count apps" else "Sync failed"
                                    }
                                }
                            )
                        }
                        UnifiedSettingsSection.ICONS -> {
                            IconsSection(
                                isSub = profile.role == ProfileRole.SUB,
                                uploadAppIcons = uploadAppIcons,
                                onUploadIconsChange = { checked ->
                                    uploadAppIcons = checked
                                    profile.uploadAppIcons = checked
                                    profileManager.updateProfile(profile)
                                },
                                displayAppIcons = displayAppIcons,
                                onDisplayIconsChange = { checked ->
                                    displayAppIcons = checked
                                    profile.displayAppIcons = checked
                                    profileManager.updateProfile(profile)
                                }
                            )
                        }
                        UnifiedSettingsSection.LOCKDOWN -> {
                            LockdownSection(
                                isSub = profile.role == ProfileRole.SUB,
                                lockdownMode = lockdownMode,
                                isDeviceLocked = isDeviceLocked,
                                onModeChange = { newMode ->
                                    if (subPrefs.setLockdownModeSafely(newMode)) {
                                        lockdownMode = newMode
                                        profile.lockdownMode = newMode
                                        profileManager.updateProfile(profile)
                                        val label = if (newMode == SubPreferences.LOCKDOWN_MODE_FULL) "Full Lockdown" else "Apps Lockdown"
                                        Toast.makeText(context, "Lockdown mode: $label", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                disableVpnOnLockdown = disableVpnOnLockdown,
                                onDisableVpnChange = { checked ->
                                    disableVpnOnLockdown = checked
                                    profile.disableVpnOnLockdown = checked
                                    profileManager.updateProfile(profile)
                                }
                            )
                        }
                        UnifiedSettingsSection.NETWORK -> {
                            NetworkSection(
                                serverInput = serverInput,
                                onServerInputChange = { serverInput = it },
                                isDeviceLocked = isDeviceLocked,
                                isPinging = isPinging,
                                pingStatus = pingStatus,
                                isPingSuccess = isPingSuccess,
                                onPing = {
                                    val clean = serverInput.trim().trimEnd('/')
                                    if (clean.isBlank()) {
                                        pingStatus = "Please enter server URL"
                                        isPingSuccess = false
                                        return@NetworkSection
                                    }
                                    val targetUrl = if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
                                        "http://$clean"
                                    } else {
                                        clean
                                    }
                                    isPinging = true
                                    pingStatus = "Pinging..."

                                    coroutineScope.launch(Dispatchers.IO) {
                                        var latencyMs: Long = -1L
                                        var errorMsg: String? = null

                                        // 1. Try Native Rust engine if loaded
                                        if (NativeLoader.isNativeLoaded) {
                                            try {
                                                latencyMs = if (profile.role == ProfileRole.DOM) {
                                                    NativeUnifiedBridge.nativeDomTestConnection(targetUrl)
                                                } else {
                                                    NativeUnifiedBridge.nativeSubTestConnection(targetUrl)
                                                }
                                            } catch (e: Throwable) {
                                                latencyMs = -1L
                                                errorMsg = e.message
                                            }
                                        }

                                        // 2. Fallback to direct HTTP health check
                                        if (latencyMs < 0) {
                                            try {
                                                val pingEndpoint = if (targetUrl.endsWith("/api/health")) targetUrl else "$targetUrl/api/health"
                                                val urlObj = URL(pingEndpoint)
                                                val conn = (urlObj.openConnection() as HttpURLConnection).apply {
                                                    connectTimeout = 4000
                                                    readTimeout = 4000
                                                    requestMethod = "GET"
                                                    instanceFollowRedirects = true
                                                }
                                                val start = System.currentTimeMillis()
                                                conn.connect()
                                                val code = conn.responseCode
                                                val elapsed = System.currentTimeMillis() - start
                                                conn.disconnect()
                                                if (code in 200..299) {
                                                    latencyMs = elapsed
                                                } else {
                                                    errorMsg = "HTTP $code"
                                                }
                                            } catch (e: Exception) {
                                                errorMsg = e.message ?: "Unreachable"
                                            }
                                        }

                                        withContext(Dispatchers.Main) {
                                            isPinging = false
                                            if (latencyMs >= 0) {
                                                isPingSuccess = true
                                                val engineTag = if (NativeLoader.isNativeLoaded) "" else " (HTTP)"
                                                pingStatus = "Online (${latencyMs}ms)$engineTag"
                                            } else {
                                                isPingSuccess = false
                                                pingStatus = if (!errorMsg.isNullOrBlank()) "Unreachable ($errorMsg)" else "Unreachable"
                                            }
                                        }
                                    }
                                },
                                onSave = {
                                    if (isDeviceLocked) {
                                        Toast.makeText(context, "Cannot change server URL during active lockdown!", Toast.LENGTH_SHORT).show()
                                        return@NetworkSection
                                    }
                                    val clean = serverInput.trim().trimEnd('/')
                                    val formatted = if (clean.isNotBlank() && !clean.startsWith("http://") && !clean.startsWith("https://")) {
                                        "http://$clean"
                                    } else {
                                        clean
                                    }
                                    serverInput = formatted
                                    profile.serverUrl = formatted
                                    profileManager.updateProfile(profile)
                                    pingStatus = "Saved & Applied"
                                    isPingSuccess = true
                                    Toast.makeText(context, "Server URL updated!", Toast.LENGTH_SHORT).show()
                                },
                                isVpnActive = isVpnActive,
                                onOpenVpnSettings = {
                                    VpnHelper.openVpnSettings(context)
                                    isVpnActive = VpnHelper.isVpnActive(context)
                                }
                            )
                        }
                        UnifiedSettingsSection.DIAGNOSTICS -> {
                            DiagnosticsSection(
                                profileId = profile.id,
                                deviceId = subPrefs.deviceId,
                                isPaired = profile.isPaired,
                                role = profile.role.name
                            )
                        }
                        UnifiedSettingsSection.PROFILE_ROLE -> {
                            ProfileRoleSection(
                                profile = profile,
                                profileNameInput = profileNameInput,
                                onProfileNameChange = { profileNameInput = it },
                                onSaveProfileName = {
                                    if (profileNameInput.isNotBlank()) {
                                        profile.name = profileNameInput.trim()
                                        profileManager.updateProfile(profile)
                                        Toast.makeText(context, "Profile name saved", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                currentRole = currentRole,
                                canChangeRole = profile.canChangeRole(),
                                onSwitchRole = { newRole ->
                                    if (profileManager.switchRole(profile.id, newRole)) {
                                        currentRole = newRole
                                        profile.role = newRole
                                        Toast.makeText(context, "Switched role to ${newRole.name}", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Cannot change role while paired to a device!", Toast.LENGTH_LONG).show()
                                    }
                                },
                                onDeleteProfile = { showDeleteConfirmDialog = true }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun UnifiedSettingsTabBar(
    selectedSection: UnifiedSettingsSection,
    onSectionSelected: (UnifiedSettingsSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(UnifiedSettingsSection.entries.toTypedArray()) { section ->
            val isSelected = selectedSection == section
            val interactionSource = remember { MutableInteractionSource() }

            val pillShape = RoundedCornerShape(20.dp)
            val pillBorder = if (isSelected) {
                BorderStroke(
                    1.5.dp,
                    Brush.linearGradient(
                        listOf(
                            colors.primary,
                            colors.primaryVariant.copy(alpha = 0.8f)
                        )
                    )
                )
            } else {
                BorderStroke(1.dp, colors.borderGradientStart.copy(alpha = 0.25f))
            }

            val pillBackground = if (isSelected) {
                colors.primary.copy(alpha = 0.22f)
            } else {
                colors.surfaceGlass.copy(alpha = 0.50f)
            }

            Box(
                modifier = Modifier
                    .clip(pillShape)
                    .background(pillBackground)
                    .border(pillBorder, pillShape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = colors.primaryVariant),
                        onClick = { onSectionSelected(section) }
                    )
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = section.icon,
                        contentDescription = null,
                        tint = if (isSelected) colors.primary else colors.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = section.title,
                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

// ==========================================
// 1. APPEARANCE
// ==========================================
@Composable
private fun AppearanceSection(currentTheme: AppTheme, onThemeSelected: (AppTheme) -> Unit) {
    val colors = LiquidGlassTheme.colors
    SectionHeader("Appearance & Accent Theme", Icons.Default.Palette)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text("Interface Accent Theme", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("Choose a Liquid Glass accent theme. Dark Purple is the default.", color = colors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp))
        ThemeSelector(selectedTheme = currentTheme, onThemeSelected = onThemeSelected)
    }
}

// ==========================================
// 2. SYNC
// ==========================================
@Composable
private fun SyncSection(
    autoSyncEnabled: Boolean,
    onAutoSyncChange: (Boolean) -> Unit,
    lastSyncTimestamp: Long,
    manualSyncResult: String?,
    isManualSyncing: Boolean,
    onManualSync: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    SectionHeader("Inventory Sync", Icons.Default.Sync)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Automatic App Sync", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("Syncs launchable apps automatically upon changes.", color = colors.textSecondary, fontSize = 12.sp)
            }
            Switch(
                checked = autoSyncEnabled,
                onCheckedChange = onAutoSyncChange,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = colors.primary)
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        GlassDivider()
        Spacer(modifier = Modifier.height(12.dp))

        val lastSyncStr = if (lastSyncTimestamp > 0) SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(lastSyncTimestamp)) else "Never"
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Last Inventory Sync", color = colors.textSecondary, fontSize = 13.sp)
            Text(lastSyncStr, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }

        if (manualSyncResult != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(manualSyncResult, color = colors.accentGlow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(modifier = Modifier.height(14.dp))
        GlassButton(onClick = onManualSync, enabled = !isManualSyncing, variant = GlassButtonVariant.Secondary, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (isManualSyncing) "Syncing..." else "Manual Sync Fallback", fontSize = 13.sp)
        }
    }
}

// ==========================================
// 3. ICONS
// ==========================================
@Composable
private fun IconsSection(
    isSub: Boolean,
    uploadAppIcons: Boolean,
    onUploadIconsChange: (Boolean) -> Unit,
    displayAppIcons: Boolean,
    onDisplayIconsChange: (Boolean) -> Unit
) {
    val colors = LiquidGlassTheme.colors
    SectionHeader("Application Icons", Icons.Default.Apps)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        if (isSub) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Upload App Icons", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Extracts and transmits PNG icons to the Dom supervisor.", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = uploadAppIcons, onCheckedChange = onUploadIconsChange)
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Display App Icons", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Renders visual application icons in the Dom inspection deck.", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = displayAppIcons, onCheckedChange = onDisplayIconsChange)
            }
        }
    }
}

// ==========================================
// 4. LOCKDOWN
// ==========================================
@Composable
private fun LockdownSection(
    isSub: Boolean,
    lockdownMode: String,
    isDeviceLocked: Boolean,
    onModeChange: (String) -> Unit,
    disableVpnOnLockdown: Boolean,
    onDisableVpnChange: (Boolean) -> Unit
) {
    val colors = LiquidGlassTheme.colors
    SectionHeader("Lockdown & Policy Rules", Icons.Default.Lock)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text("Lockdown Enforcement Mode", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("Select how strictly PartLock locks down when a focus session starts.", color = colors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp))

        if (isDeviceLocked) {
            Box(modifier = Modifier.fillMaxWidth().background(colors.warning.copy(alpha = 0.15f), RoundedCornerShape(8.dp)).padding(10.dp)) {
                Text("Lockdown is active! Enforcement mode cannot be changed during a session.", color = colors.warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(enabled = !isDeviceLocked) { onModeChange(SubPreferences.LOCKDOWN_MODE_APPS) }.padding(vertical = 6.dp)) {
            RadioButton(selected = lockdownMode == SubPreferences.LOCKDOWN_MODE_APPS, onClick = { onModeChange(SubPreferences.LOCKDOWN_MODE_APPS) }, enabled = !isDeviceLocked)
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text("Apps Lockdown", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Blocks blacklisted apps. Management screen remains accessible.", color = colors.textSecondary, fontSize = 12.sp)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(enabled = !isDeviceLocked) { onModeChange(SubPreferences.LOCKDOWN_MODE_FULL) }.padding(vertical = 6.dp)) {
            RadioButton(selected = lockdownMode == SubPreferences.LOCKDOWN_MODE_FULL, onClick = { onModeChange(SubPreferences.LOCKDOWN_MODE_FULL) }, enabled = !isDeviceLocked)
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text("Full Lockdown", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Blocks blacklisted apps AND management screens with full lockout.", color = colors.textSecondary, fontSize = 12.sp)
            }
        }

        if (isSub) {
            Spacer(modifier = Modifier.height(12.dp))
            GlassDivider()
            Spacer(modifier = Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Disable VPN on Lockdown", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Prompts system VPN settings to disconnect active VPNs upon lockdown.", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = disableVpnOnLockdown, onCheckedChange = onDisableVpnChange)
            }
        }
    }
}

// ==========================================
// 5. NETWORK
// ==========================================
@Composable
private fun NetworkSection(
    serverInput: String,
    onServerInputChange: (String) -> Unit,
    isDeviceLocked: Boolean,
    isPinging: Boolean,
    pingStatus: String?,
    isPingSuccess: Boolean,
    onPing: () -> Unit,
    onSave: () -> Unit,
    isVpnActive: Boolean,
    onOpenVpnSettings: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    SectionHeader("Network & Server Endpoint", Icons.Default.Wifi)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text("Relay Server URL", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("Authoritative relay endpoint for peer communication.", color = colors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp))

        OutlinedTextField(
            value = serverInput,
            onValueChange = onServerInputChange,
            label = { Text("Server URL") },
            placeholder = { Text("http://192.168.1.50:3001", color = colors.textMuted) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = !isDeviceLocked,
            colors = GlassTextFieldDefaults.colors()
        )

        if (pingStatus != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(pingStatus, color = if (isPingSuccess) colors.success else colors.error, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(onClick = onPing, enabled = !isPinging && serverInput.isNotBlank(), variant = GlassButtonVariant.Outlined, modifier = Modifier.weight(1f)) {
                Text(if (isPinging) "Pinging..." else "Ping Server", fontSize = 13.sp)
            }
            GlassButton(onClick = onSave, enabled = !isDeviceLocked && serverInput.isNotBlank(), variant = GlassButtonVariant.Primary, modifier = Modifier.weight(1f)) {
                Text("Save & Apply", fontSize = 13.sp)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        GlassDivider()
        Spacer(modifier = Modifier.height(14.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Current VPN Status", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(if (isVpnActive) "VPN active" else "No active VPN", color = if (isVpnActive) colors.warning else colors.textSecondary, fontSize = 12.sp)
            }
            GlassButton(onClick = onOpenVpnSettings, variant = GlassButtonVariant.Secondary) {
                Text("VPN Settings", fontSize = 12.sp)
            }
        }
    }
}

// ==========================================
// 6. DIAGNOSTICS
// ==========================================
@Composable
private fun DiagnosticsSection(profileId: String, deviceId: String, isPaired: Boolean, role: String) {
    val colors = LiquidGlassTheme.colors
    SectionHeader("Diagnostics & Identity", Icons.Default.BugReport)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text("Profile Identity & Diagnostics", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Profile Role", color = colors.textMuted, fontSize = 12.sp)
            Text(role, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Profile ID", color = colors.textMuted, fontSize = 12.sp)
            Text(profileId.take(12) + "...", color = colors.textSecondary, fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Device ID", color = colors.textMuted, fontSize = 12.sp)
            Text(deviceId, color = colors.textSecondary, fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Pairing Status", color = colors.textMuted, fontSize = 12.sp)
            Text(if (isPaired) "Paired" else "Unpaired", color = if (isPaired) colors.success else colors.warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Native Engine", color = colors.textMuted, fontSize = 12.sp)
            Text(if (NativeLoader.isNativeLoaded) "Active (Rust FFI)" else "Offline", color = if (NativeLoader.isNativeLoaded) colors.success else colors.error, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ==========================================
// 7. PROFILE & ROLE (Strict Constraint Enforced)
// ==========================================
@Composable
private fun ProfileRoleSection(
    profile: Profile,
    profileNameInput: String,
    onProfileNameChange: (String) -> Unit,
    onSaveProfileName: () -> Unit,
    currentRole: ProfileRole,
    canChangeRole: Boolean,
    onSwitchRole: (ProfileRole) -> Unit,
    onDeleteProfile: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    SectionHeader("Profile Identity & Role Switching", Icons.Default.AccountCircle)

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text("Profile Name", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = profileNameInput,
                onValueChange = onProfileNameChange,
                label = { Text("Name") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                colors = GlassTextFieldDefaults.colors()
            )
            GlassButton(onClick = onSaveProfileName, variant = GlassButtonVariant.Primary) {
                Text("Save")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        GlassDivider()
        Spacer(modifier = Modifier.height(16.dp))

        Text("Profile Role Selection", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("Choose whether this profile acts as Dom (Supervisor) or Sub (Supervised Client).", color = colors.textSecondary, fontSize = 12.sp)

        Spacer(modifier = Modifier.height(10.dp))

        if (!canChangeRole) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.warning.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = colors.warning, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Role is locked while profile is paired to a device. Unpair or disconnect this profile to switch role.",
                        color = colors.warning,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        // Dom Role Option
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = canChangeRole) { onSwitchRole(ProfileRole.DOM) }
                .padding(vertical = 6.dp)
        ) {
            RadioButton(
                selected = currentRole == ProfileRole.DOM,
                onClick = { onSwitchRole(ProfileRole.DOM) },
                enabled = canChangeRole
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text("Dom (Supervisor)", color = if (canChangeRole) colors.textPrimary else colors.textMuted, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Audits devices, inspects apps, and issues cryptographically signed lock commands.", color = colors.textMuted, fontSize = 12.sp)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Sub Role Option
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = canChangeRole) { onSwitchRole(ProfileRole.SUB) }
                .padding(vertical = 6.dp)
        ) {
            RadioButton(
                selected = currentRole == ProfileRole.SUB,
                onClick = { onSwitchRole(ProfileRole.SUB) },
                enabled = canChangeRole
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text("Sub (Supervised Client)", color = if (canChangeRole) colors.textPrimary else colors.textMuted, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Enforces distraction-free overlay lockdown, 72h fail-safe, and inventory sync.", color = colors.textMuted, fontSize = 12.sp)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        GlassDivider()
        Spacer(modifier = Modifier.height(14.dp))

        GlassButton(
            onClick = onDeleteProfile,
            variant = GlassButtonVariant.Danger,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Delete This Profile", fontSize = 13.sp)
        }
    }
}

@Composable
private fun SectionHeader(title: String, icon: ImageVector) {
    val colors = LiquidGlassTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
        Icon(imageVector = icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = title, color = colors.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}
