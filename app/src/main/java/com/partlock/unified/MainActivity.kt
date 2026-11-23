package com.partlock.unified

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.SupervisorAccount
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.dom.DomRootScreen
import com.partlock.unified.onboarding.OnboardingWizard
import com.partlock.unified.onboarding.PermissionChecker
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import com.partlock.unified.sub.service.FocusEnforcementService
import com.partlock.unified.sub.SubRootScreen
import com.partlock.unified.ui.components.AmbientBackdropGlow
import com.partlock.unified.ui.components.GlassCard
import com.partlock.unified.ui.components.LocalLumenGlassState
import com.partlock.unified.ui.settings.UnifiedSettingsScreen
import com.partlock.unified.ui.theme.AppTheme
import com.partlock.unified.ui.theme.PartLockTheme
import com.subhankar.lumenglass.compose.LumenSource
import com.subhankar.lumenglass.compose.rememberLumenGlassState

class MainActivity : ComponentActivity() {

    private lateinit var profileManager: ProfileManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profileManager = (application as UnifiedApp).profileManager

        // Ensure background enforcement service is running if any paired Sub profile exists
        if (profileManager.getAllProfiles().any { it.role == ProfileRole.SUB && it.isPaired }) {
            FocusEnforcementService.start(this)
        }

        setContent {
            val profilesState = remember { mutableStateOf(profileManager.getAllProfiles()) }
            val activeProfileState = remember { mutableStateOf(profileManager.getActiveProfile()) }
            var isAddingProfile by remember { mutableStateOf(false) }
            var showSettings by remember { mutableStateOf(false) }

            // Handle back button to close Settings screen if open
            BackHandler(enabled = showSettings) {
                showSettings = false
                activeProfileState.value = profileManager.getActiveProfile()
                profilesState.value = profileManager.getAllProfiles()
            }

            // Handle back button to cancel adding a profile if other profiles exist
            BackHandler(enabled = isAddingProfile && profilesState.value.isNotEmpty()) {
                isAddingProfile = false
            }

            val initialTheme = AppTheme.fromString(activeProfileState.value?.selectedTheme ?: "DARK_PURPLE")

            PartLockTheme(selectedTheme = initialTheme) {
                val glassState = rememberLumenGlassState()

                CompositionLocalProvider(LocalLumenGlassState provides glassState) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Ambient backdrop rendered into LumenSource for AGSL toric refraction
                        LumenSource(state = glassState, modifier = Modifier.fillMaxSize()) {
                            AmbientBackdropGlow()
                        }

                        val permissionChecker = remember { PermissionChecker(this@MainActivity) }

                        if (profilesState.value.isEmpty() || isAddingProfile) {
                            OnboardingWizard(
                                profileManager = profileManager,
                                permissionChecker = permissionChecker,
                                onComplete = { newProfile ->
                                    profilesState.value = profileManager.getAllProfiles()
                                    activeProfileState.value = newProfile
                                    isAddingProfile = false
                                },
                                onCancel = if (profilesState.value.isNotEmpty()) {
                                    { isAddingProfile = false }
                                } else null
                            )
                        } else if (showSettings && activeProfileState.value != null) {
                            UnifiedSettingsScreen(
                                profile = activeProfileState.value!!,
                                onBack = {
                                    showSettings = false
                                    activeProfileState.value = profileManager.getActiveProfile()
                                    profilesState.value = profileManager.getAllProfiles()
                                },
                                onProfileDeleted = {
                                    showSettings = false
                                    activeProfileState.value = profileManager.getActiveProfile()
                                    profilesState.value = profileManager.getAllProfiles()
                                }
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                // Top Profile Bar
                                TopProfileBar(
                                    profiles = profilesState.value,
                                    activeProfile = activeProfileState.value,
                                    onSelectProfile = { p ->
                                        profileManager.setActiveProfileId(p.id)
                                        activeProfileState.value = p
                                    },
                                    onAddProfile = { isAddingProfile = true }
                                )

                                // Active Profile Viewport
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    when (activeProfileState.value?.role) {
                                        ProfileRole.DOM -> {
                                            DomRootScreen(
                                                profile = activeProfileState.value!!,
                                                onOpenSettings = { showSettings = true }
                                            )
                                        }
                                        ProfileRole.SUB -> {
                                            SubRootScreen(
                                                profile = activeProfileState.value!!,
                                                onOpenSettings = { showSettings = true }
                                            )
                                        }
                                        null -> {
                                            Text("No active profile selected", color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TopProfileBar(
    profiles: List<Profile>,
    activeProfile: Profile?,
    onSelectProfile: (Profile) -> Unit,
    onAddProfile: () -> Unit
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        glowEffect = false
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                profiles.forEach { profile ->
                    val isActive = profile.id == activeProfile?.id
                    val roleBadgeColor = if (profile.role == ProfileRole.DOM) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color(0xFF00E676)
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isActive) roleBadgeColor.copy(alpha = 0.25f)
                                else Color.White.copy(alpha = 0.06f)
                            )
                            .clickable { onSelectProfile(profile) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (profile.role == ProfileRole.DOM) {
                                    Icons.Default.SupervisorAccount
                                } else {
                                    Icons.Default.VpnLock
                                },
                                contentDescription = null,
                                tint = roleBadgeColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = profile.name,
                                fontSize = 12.sp,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                color = if (isActive) Color.White else Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }

            // Add Profile "+" Button
            IconButton(
                onClick = onAddProfile,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add Profile",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun DomPlaceholderView(
    activeProfile: Profile,
    onOpenSettings: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), glowEffect = true) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Default.SupervisorAccount,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "${activeProfile.name} (Dom)",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = if (activeProfile.isPaired) "Paired to: ${activeProfile.pairedDeviceName ?: activeProfile.pairedDeviceId}" else "Status: Ready to pair Sub devices",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )
            Text(
                text = "Dom control deck active. Use settings to manage supervisor keys, audit alerts, and dispatch focus commands.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f)
            )
        }
    }
}
