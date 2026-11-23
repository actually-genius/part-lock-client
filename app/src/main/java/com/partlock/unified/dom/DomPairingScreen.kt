package com.partlock.unified.dom

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.dom.network.DomApiClient
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.ui.components.*
import com.partlock.unified.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.launch

/**
 * Dom Pairing Screen
 * Pairs the supervisor Dom profile with a partner Sub device via a 6-digit code.
 */
@Composable
fun DomPairingScreen(
    profile: Profile,
    profileManager: ProfileManager,
    onBack: () -> Unit,
    onPairingSuccess: () -> Unit
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val coroutineScope = rememberCoroutineScope()

    var pairingCode by remember { mutableStateOf("") }
    var deviceAlias by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var keyPairReady by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        onBack()
    }

    LaunchedEffect(profile.id) {
        DomApiClient.ensureKeyPair(profile)
        profileManager.updateProfile(profile)
        keyPairReady = !profile.publicKey.isNullOrBlank() && !profile.privateKey.isNullOrBlank()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Header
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
            Column {
                Text(
                    text = "Pair Sub Device",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = "Profile: ${profile.name} (Dom)",
                    fontSize = 12.sp,
                    color = colors.textMuted
                )
            }
        }

        // Instructions Card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            glowEffect = true
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Link,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Enter 6-Digit Pairing PIN",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = colors.textPrimary
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Open the PartLock app on your partner's device in 'Sub' mode. Tap 'Generate Pairing PIN' and enter the 6-digit code below.",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    lineHeight = 18.sp
                )

                Spacer(modifier = Modifier.height(14.dp))
                GlassDivider()
                Spacer(modifier = Modifier.height(14.dp))

                // Server URL indicator
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Server Endpoint:",
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                    GlassBadge(
                        text = profile.serverUrl.ifBlank { "Not Set" },
                        accentColor = if (profile.serverUrl.isNotBlank()) colors.primary else colors.danger
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Input Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Pairing Code",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = pairingCode,
                    onValueChange = { input ->
                        if (input.length <= 8) {
                            pairingCode = input.uppercase().filter { it.isLetterOrDigit() }
                            errorMessage = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            "e.g. 849201",
                            color = colors.textMuted,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 4.sp
                        )
                    },
                    colors = GlassTextFieldDefaults.colors(),
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        letterSpacing = 6.sp,
                        textAlign = TextAlign.Center
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        capitalization = KeyboardCapitalization.Characters
                    )
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Device Alias (Optional)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = deviceAlias,
                    onValueChange = { deviceAlias = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("e.g. Partner's Pixel 8", color = colors.textMuted) },
                    colors = GlassTextFieldDefaults.colors(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Security Status Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "ECDSA P-256 Keypair:",
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                    GlassBadge(
                        text = if (keyPairReady) "Ready" else "Generating...",
                        accentColor = if (keyPairReady) colors.primaryVariant else colors.warning
                    )
                }
            }
        }

        // Error Banner
        if (errorMessage != null) {
            Spacer(modifier = Modifier.height(12.dp))
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                backgroundColor = colors.danger.copy(alpha = 0.12f),
                borderColor = colors.danger.copy(alpha = 0.5f)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = colors.danger,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = errorMessage ?: "",
                        fontSize = 12.sp,
                        color = colors.danger
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Confirm Button
        GlassButton(
            text = if (isLoading) "Pairing Sub Device..." else "Confirm & Pair Partner",
            onClick = {
                if (pairingCode.isBlank()) {
                    errorMessage = "Please enter a valid pairing code."
                    return@GlassButton
                }
                if (profile.serverUrl.isBlank()) {
                    errorMessage = "Server URL is not configured. Update it in Settings first."
                    return@GlassButton
                }

                isLoading = true
                errorMessage = null

                coroutineScope.launch {
                    val result = DomApiClient.confirmPairing(
                        serverUrl = profile.serverUrl,
                        pairingCode = pairingCode,
                        profile = profile
                    )

                    isLoading = false

                    result.onSuccess { pairRes ->
                        profile.isPaired = true
                        profile.pairedDeviceId = pairRes.deviceId
                        profile.pairedDeviceName = if (deviceAlias.isNotBlank()) deviceAlias else pairRes.deviceName
                        profile.partnerPublicKey = pairRes.clientPublicKey
                        profile.authToken = pairRes.authToken

                        profileManager.updateProfile(profile)
                        Toast.makeText(context, "Successfully paired with ${profile.pairedDeviceName}!", Toast.LENGTH_LONG).show()
                        onPairingSuccess()
                    }.onFailure { err ->
                        errorMessage = err.message ?: "Pairing failed. Please verify the code and server connection."
                    }
                }
            },
            enabled = !isLoading && pairingCode.isNotBlank() && keyPairReady,
            variant = GlassButtonVariant.Primary,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
