package com.partlock.unified.sub

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.UnifiedApp
import com.partlock.unified.profile.ProfileRole
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.ui.components.AmbientBackdropGlow
import com.partlock.unified.ui.components.GlassBadge
import com.partlock.unified.ui.components.GlassButton
import com.partlock.unified.ui.components.GlassButtonVariant
import com.partlock.unified.ui.components.GlassCard
import com.partlock.unified.ui.components.LocalLumenGlassState
import com.partlock.unified.ui.theme.AppTheme
import com.partlock.unified.ui.theme.LiquidGlassTheme
import com.partlock.unified.ui.theme.PartLockTheme
import com.partlock.unified.utils.EmergencyHelper
import com.subhankar.lumenglass.compose.LumenSource
import com.subhankar.lumenglass.compose.rememberLumenGlassState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

class FocusLockActivity : ComponentActivity() {

    private lateinit var prefs: SubPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val profileManager = (application as UnifiedApp).profileManager
        val subProfile = profileManager.getAllProfiles().firstOrNull { it.role == ProfileRole.SUB && it.isPaired }
            ?: profileManager.getActiveProfile()

        val profileId = subProfile?.id ?: "default"
        prefs = SubPreferences(this, profileId)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        // Block hardware Back button while lock overlay is active
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (prefs.isFullLockdown()) {
                    // Back button completely blocked during Full Lockdown
                } else {
                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(homeIntent)
                }
            }
        })

        val initialTheme = AppTheme.fromString(subProfile?.selectedTheme ?: "DARK_PURPLE")

        setContent {
            PartLockTheme(selectedTheme = initialTheme) {
                val glassState = rememberLumenGlassState()

                CompositionLocalProvider(LocalLumenGlassState provides glassState) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // LumenSource records the ambient theme backdrop for AGSL toric refraction
                        LumenSource(state = glassState, modifier = Modifier.fillMaxSize()) {
                            AmbientBackdropGlow()
                        }

                        FocusLockScreen(
                            prefs = prefs,
                            onHomeClicked = {
                                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                                    addCategory(Intent.CATEGORY_HOME)
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                                startActivity(homeIntent)
                                finish()
                            },
                            onEmergencyClicked = {
                                EmergencyHelper.openEmergencyDialer(this@FocusLockActivity)
                            },
                            onLaunchAllowedApp = { pkg ->
                                val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                                if (launchIntent != null) {
                                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    startActivity(launchIntent)
                                    finish()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FocusLockScreen(
    prefs: SubPreferences,
    onHomeClicked: () -> Unit,
    onEmergencyClicked: () -> Unit,
    onLaunchAllowedApp: (String) -> Unit
) {
    val colors = LiquidGlassTheme.colors
    var remainingMillis by remember { mutableStateOf(prefs.expiresAt - System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            val rem = prefs.expiresAt - System.currentTimeMillis()
            remainingMillis = rem
            if (rem <= 0 || !prefs.isLocked) {
                // Automatic 3-day unlock or early release by Dom
                onHomeClicked()
                break
            }
            delay(1000)
        }
    }

    val hours = (remainingMillis / (1000 * 60 * 60)).coerceAtLeast(0)
    val minutes = ((remainingMillis / (1000 * 60)) % 60).coerceAtLeast(0)
    val seconds = ((remainingMillis / 1000) % 60).coerceAtLeast(0)

    val expiryDateStr = remember(prefs.expiresAt) {
        val sdf = SimpleDateFormat("EEE, MMM d @ h:mm a", Locale.getDefault())
        sdf.format(Date(prefs.expiresAt))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background.copy(alpha = 0.70f))
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 40.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header Shield Icon
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(90.dp)
                        .background(colors.accentSubtle, CircleShape)
                        .border(androidx.compose.foundation.BorderStroke(1.5.dp, colors.accentGlow), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "Shield",
                        tint = colors.primary,
                        modifier = Modifier.size(50.dp)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "Study Focus Active",
                    color = colors.textPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Distraction-free mode is enforced by your Dom supervisor.",
                    color = colors.textMuted,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                val isFull = prefs.isFullLockdown()
                GlassBadge(
                    text = if (isFull) "FULL LOCKDOWN" else "APPS LOCKDOWN",
                    accentColor = if (isFull) colors.error else colors.primary,
                    backgroundColor = if (isFull) colors.error.copy(alpha = 0.15f) else colors.primary.copy(alpha = 0.15f)
                )
            }

            // Countdown Timer Card
            GlassCard(
                glowEffect = true,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "REMAINING FOCUS TIME",
                        color = colors.textMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = String.format("%02d:%02d:%02d", hours, minutes, seconds),
                        color = colors.primary,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.ExtraBold
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    HorizontalDivider(color = colors.divider)

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "3-Day Auto Fail-Safe: $expiryDateStr",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Allowed Apps Quick Access (Only in Apps Lockdown mode)
            val isFull = prefs.isFullLockdown()
            val allowedApps = if (isFull) emptyList() else prefs.allowedPackages.toList()
            if (allowedApps.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = "Allowed Applications",
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(allowedApps) { pkg ->
                            val cleanName = pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                            GlassButton(
                                onClick = { onLaunchAllowedApp(pkg) },
                                variant = GlassButtonVariant.Outlined,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(cleanName, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // Bottom Actions: Home & Emergency Call
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isFull) {
                    GlassButton(
                        onClick = onHomeClicked,
                        variant = GlassButtonVariant.Secondary,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Return Home")
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                GlassButton(
                    onClick = onEmergencyClicked,
                    variant = GlassButtonVariant.Danger,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(imageVector = Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Emergency")
                }
            }
        }
    }
}
