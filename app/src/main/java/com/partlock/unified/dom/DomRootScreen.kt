package com.partlock.unified.dom

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.dom.data.DomDeviceDetail
import com.partlock.unified.dom.network.DomApiClient
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.ui.components.*
import com.partlock.unified.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.launch

enum class DomSubScreen {
    DASHBOARD,
    PAIRING,
    FOCUS_CONTROL,
    APP_MANAGER,
    ALERTS
}

/**
 * Dom Root Screen
 * Primary dashboard and supervision viewport for Dom profiles in PartLock Unified.
 */
@Composable
fun DomRootScreen(
    profile: Profile,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val profileManager = remember { ProfileManager.getInstance(context) }
    val coroutineScope = rememberCoroutineScope()

    var currentScreen by remember { mutableStateOf(DomSubScreen.DASHBOARD) }
    var deviceDetail by remember { mutableStateOf<DomDeviceDetail?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var showUnpairDialog by remember { mutableStateOf(false) }

    // Intercept back button to dismiss dialog or return to dashboard
    BackHandler(enabled = showUnpairDialog) {
        showUnpairDialog = false
    }

    BackHandler(enabled = !showUnpairDialog && currentScreen != DomSubScreen.DASHBOARD) {
        currentScreen = DomSubScreen.DASHBOARD
    }

    fun refreshDeviceStatus() {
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
            res.onSuccess {
                deviceDetail = it
            }
        }
    }

    LaunchedEffect(profile.id, profile.isPaired, currentScreen) {
        if (profile.isPaired && currentScreen == DomSubScreen.DASHBOARD) {
            refreshDeviceStatus()
        }
    }

    AnimatedContent(
        targetState = currentScreen,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "DomSubScreenTransition"
    ) { screen ->
        when (screen) {
            DomSubScreen.PAIRING -> {
                DomPairingScreen(
                    profile = profile,
                    profileManager = profileManager,
                    onBack = { currentScreen = DomSubScreen.DASHBOARD },
                    onPairingSuccess = {
                        currentScreen = DomSubScreen.DASHBOARD
                        refreshDeviceStatus()
                    }
                )
            }
            DomSubScreen.FOCUS_CONTROL -> {
                DomFocusControlScreen(
                    profile = profile,
                    onBack = { currentScreen = DomSubScreen.DASHBOARD }
                )
            }
            DomSubScreen.APP_MANAGER -> {
                DomAppManagerScreen(
                    profile = profile,
                    onBack = { currentScreen = DomSubScreen.DASHBOARD }
                )
            }
            DomSubScreen.ALERTS -> {
                DomAlertsScreen(
                    profile = profile,
                    onBack = { currentScreen = DomSubScreen.DASHBOARD }
                )
            }
            DomSubScreen.DASHBOARD -> {
                DomDashboardView(
                    profile = profile,
                    deviceDetail = deviceDetail,
                    isLoading = isLoading,
                    onRefresh = { refreshDeviceStatus() },
                    onNavigate = { currentScreen = it },
                    onOpenSettings = onOpenSettings,
                    onRequestUnpair = { showUnpairDialog = true }
                )
            }
        }
    }

    // Unpair confirmation dialog
    if (showUnpairDialog) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            title = {
                Text("Unpair Sub Device?", fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "Disconnecting will remove the partner device and clear cryptographic session tokens. Once unpaired, this profile's role can also be freely switched in Settings.",
                    color = colors.textSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                GlassButton(
                    text = "Disconnect & Unpair",
                    onClick = {
                        showUnpairDialog = false
                        profile.isPaired = false
                        profile.pairedDeviceId = null
                        profile.pairedDeviceName = null
                        profile.authToken = null
                        profile.partnerPublicKey = null
                        profileManager.updateProfile(profile)
                        deviceDetail = null
                        Toast.makeText(context, "Device unpaired successfully.", Toast.LENGTH_SHORT).show()
                    },
                    variant = GlassButtonVariant.Danger
                )
            },
            dismissButton = {
                GlassButton(
                    text = "Cancel",
                    onClick = { showUnpairDialog = false },
                    variant = GlassButtonVariant.Secondary
                )
            },
            containerColor = colors.surfaceGlassLight,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun DomDashboardView(
    profile: Profile,
    deviceDetail: DomDeviceDetail?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onNavigate: (DomSubScreen) -> Unit,
    onOpenSettings: () -> Unit,
    onRequestUnpair: () -> Unit
) {
    val colors = LiquidGlassTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Profile Info Header
        GlassCard(modifier = Modifier.fillMaxWidth(), glowEffect = true) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.SupervisorAccount,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = profile.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = colors.textPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            GlassBadge(text = "DOM", accentColor = colors.primary)
                        }
                        Text(
                            text = if (profile.isPaired) "Supervising: ${profile.pairedDeviceName ?: profile.pairedDeviceId}" else "Unpaired",
                            fontSize = 12.sp,
                            color = colors.textMuted
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (profile.isPaired) {
                        GlassIconButton(
                            onClick = onRefresh,
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh",
                            enabled = !isLoading
                        )
                    }
                    GlassIconButton(
                        onClick = onOpenSettings,
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings"
                    )
                }
            }
        }

        // If Unpaired: Prominent Pairing CTA
        if (!profile.isPaired) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                glowEffect = true
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.LinkOff,
                        contentDescription = null,
                        tint = colors.primaryVariant,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No Partner Sub Connected",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Pair with your partner's Android device in 'Sub' mode to issue remote locks, configure restricted apps, and receive live security alerts.",
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    GlassButton(
                        text = "Pair Partner Sub Device",
                        onClick = { onNavigate(DomSubScreen.PAIRING) },
                        variant = GlassButtonVariant.Primary,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            // Paired: Partner Device Status Card
            val isLocked = deviceDetail?.isLocked ?: false

            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (isLocked) colors.danger.copy(alpha = 0.5f) else null,
                glowEffect = isLocked
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = profile.pairedDeviceName ?: "Partner Sub",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "ID: ${profile.pairedDeviceId?.take(16) ?: ""}...",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }

                        GlassBadge(
                            text = if (isLocked) "LOCKDOWN ACTIVE" else "ONLINE / UNLOCKED",
                            accentColor = if (isLocked) colors.danger else colors.primaryVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    GlassDivider()
                    Spacer(modifier = Modifier.height(14.dp))

                    // Stats row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${deviceDetail?.totalApps ?: "--"}",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary
                            )
                            Text(text = "Total Apps", fontSize = 11.sp, color = colors.textMuted)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${deviceDetail?.blockedApps ?: "--"}",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.danger
                            )
                            Text(text = "Restricted", fontSize = 11.sp, color = colors.textMuted)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${deviceDetail?.alertsCount ?: 0}",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = if ((deviceDetail?.alertsCount ?: 0) > 0) colors.warning else colors.primaryVariant
                            )
                            Text(text = "Tamper Alerts", fontSize = 11.sp, color = colors.textMuted)
                        }
                    }
                }
            }

            // Navigation Grid Cards
            Text(
                text = "Supervision Actions",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )

            // Focus Control Card
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(DomSubScreen.FOCUS_CONTROL) },
                contentPadding = 14.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.VpnLock,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Remote Focus Control",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Issue signed lock commands or trigger emergency unlock.",
                            fontSize = 12.sp,
                            color = colors.textMuted
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted
                    )
                }
            }

            // App Inventory Card
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(DomSubScreen.APP_MANAGER) },
                contentPadding = 14.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Apps,
                        contentDescription = null,
                        tint = colors.accentGlow,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "App Inventory & Rules",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Inspect installed apps and customize blocked lists.",
                            fontSize = 12.sp,
                            color = colors.textMuted
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted
                    )
                }
            }

            // Alerts Card
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(DomSubScreen.ALERTS) },
                contentPadding = 14.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = colors.warning,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tamper & Security Alerts",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Review uninstallation attempts and security violations.",
                            fontSize = 12.sp,
                            color = colors.textMuted
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted
                    )
                }
            }

            // Unpair Option
            Spacer(modifier = Modifier.height(8.dp))
            GlassButton(
                text = "Disconnect & Unpair Partner Sub",
                onClick = onRequestUnpair,
                variant = GlassButtonVariant.Outlined,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
