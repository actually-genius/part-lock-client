package com.partlock.controller.ui.screens

import android.widget.Toast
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.controller.data.AccountManager
import com.partlock.controller.network.ControllerApiClient
import com.partlock.controller.ui.components.GlassButton
import com.partlock.controller.ui.components.GlassButtonVariant
import com.partlock.controller.ui.components.GlassCard
import com.partlock.controller.ui.theme.LiquidGlassTheme
import com.partlock.controller.utils.AppLogger

@Composable
fun PairingScreen(
    currentDeviceId: String?,
    accountManager: AccountManager,
    apiClient: ControllerApiClient,
    onPairingSuccess: (String) -> Unit,
    onDeviceUnpaired: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val activeAccount = accountManager.getActiveAccount()

    var pinInput by remember { mutableStateOf("") }
    var isPairing by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }
    var isDisconnecting by remember { mutableStateOf(false) }

    if (showDisconnectDialog && !currentDeviceId.isNullOrEmpty()) {
        AlertDialog(
            onDismissRequest = { if (!isDisconnecting) showDisconnectDialog = false },
            title = {
                Text("Unpair & Wipe Server Records?", color = colors.textPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "This will disconnect device $currentDeviceId and permanently purge all stored data, policies, and locks from the server.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                GlassButton(
                    onClick = {
                        isDisconnecting = true
                        apiClient.disconnectAndWipeDevice(currentDeviceId) { success, err ->
                            isDisconnecting = false
                            showDisconnectDialog = false
                            val cur = accountManager.getActiveAccount()
                            if (cur != null) {
                                val updated = cur.copy(
                                    pairedDeviceId = null,
                                    pairedDeviceName = null,
                                    clientPublicKey = null,
                                    authToken = null
                                )
                                accountManager.updateAccount(updated)
                            }
                            apiClient.updateActiveAccount(apiClient.serverUrl, null, null, cur?.controllerPublicKey, cur?.controllerPrivateKey)
                            apiClient.disconnectWebSocket()
                            Toast.makeText(context, "Unpaired and data wiped from server.", Toast.LENGTH_SHORT).show()
                            onDeviceUnpaired?.invoke()
                        }
                    },
                    enabled = !isDisconnecting,
                    variant = GlassButtonVariant.Danger
                ) {
                    Text(if (isDisconnecting) "Wiping..." else "Unpair & Wipe")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisconnectDialog = false },
                    enabled = !isDisconnecting
                ) {
                    Text("Cancel", color = colors.textMuted)
                }
            },
            containerColor = colors.surfaceGlassLight
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 6-Digit PIN Pairing Card (Zero Backdoor - Cryptographic Mutual Verification Only)
        GlassCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Default.QrCode,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "Pair with 6-Digit PIN",
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Ask your partner to tap 'Generate Pairing PIN' in their app and enter the 6 digits below.",
                    color = colors.textMuted,
                    fontSize = 13.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 6) pinInput = it },
                    placeholder = { Text("e.g. 849201", color = colors.textMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        letterSpacing = 6.sp,
                        color = colors.primary
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderGradientStart.copy(alpha = 0.35f),
                        focusedTextColor = colors.primary,
                        unfocusedTextColor = colors.primary
                    )
                )

                Spacer(modifier = Modifier.height(16.dp))

                GlassButton(
                    onClick = {
                        val currentUrl = (activeAccount?.serverUrl ?: apiClient.serverUrl).trim().trimEnd('/')
                        if (currentUrl.isBlank()) {
                            Toast.makeText(context, "Please configure Server URL in Settings first!", Toast.LENGTH_SHORT).show()
                            return@GlassButton
                        }
                        if (pinInput.trim().length != 6) {
                            Toast.makeText(context, "Enter a valid 6-digit PIN", Toast.LENGTH_SHORT).show()
                            return@GlassButton
                        }
                        if (apiClient.serverUrl != currentUrl) {
                            apiClient.updateServerUrl(currentUrl)
                            val cur = accountManager.getActiveAccount()
                            if (cur != null) {
                                accountManager.updateAccount(cur.copy(serverUrl = currentUrl))
                            }
                        }
                        isPairing = true
                        val curAccount = accountManager.getActiveAccount()
                        if (curAccount != null) {
                            apiClient.updateActiveAccount(
                                curAccount.serverUrl,
                                curAccount.authToken,
                                curAccount.clientPublicKey,
                                curAccount.controllerPublicKey,
                                curAccount.controllerPrivateKey
                            )
                        }
                        AppLogger.i("Pairing", "User initiated pairing confirmation with PIN: ${pinInput.trim()}")
                        apiClient.confirmPairing(pinInput.trim()) { success, result, errorMsg ->
                            isPairing = false
                            if (success && result != null) {
                                AppLogger.i("Pairing", "Pairing succeeded in UI: ${result.deviceName} (${result.deviceId})")
                                val cur = accountManager.getActiveAccount()
                                if (cur != null) {
                                    val updated = cur.copy(
                                        pairedDeviceId = result.deviceId,
                                        pairedDeviceName = result.deviceName,
                                        clientPublicKey = result.clientPublicKey,
                                        authToken = result.authToken
                                    )
                                    accountManager.updateAccount(updated)
                                    apiClient.updateActiveAccount(
                                        apiClient.serverUrl,
                                        result.authToken,
                                        result.clientPublicKey,
                                        cur.controllerPublicKey,
                                        cur.controllerPrivateKey
                                    )
                                }
                                Toast.makeText(context, "Paired successfully with ${result.deviceName}!", Toast.LENGTH_SHORT).show()
                                onPairingSuccess(result.deviceId)
                            } else {
                                AppLogger.e("Pairing", "Pairing failed: $errorMsg")
                                Toast.makeText(context, "Pairing error: ${errorMsg ?: "Verification failed"}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    enabled = !isPairing && pinInput.length == 6,
                    variant = GlassButtonVariant.Primary,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isPairing) "Verifying & Exchanging Keys..." else "Confirm Pairing & Exchange ECC Key")
                }
            }
        }

        // Cryptographic Fingerprint Card
        GlassCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = colors.warning, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Controller Identity (ECC P-256)", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                Spacer(modifier = Modifier.height(8.dp))
                val pubKey = activeAccount?.controllerPublicKey ?: ""
                val fingerprint = if (pubKey.length > 28) pubKey.take(14) + "..." + pubKey.takeLast(14) else if (pubKey.isNotEmpty()) pubKey else "Generating..."
                Text(
                    text = "Profile: ${activeAccount?.name ?: "Default"}\nPublic Key:\n$fingerprint",
                    color = colors.textMuted,
                    fontSize = 12.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(4.dp))
                val isLinked = !currentDeviceId.isNullOrEmpty()
                Text(
                    text = "Status: ${if (isLinked) "Linked with device $currentDeviceId" else "Awaiting pairing"}",
                    color = if (isLinked) colors.success else colors.warning,
                    fontSize = 12.sp
                )

                if (isLinked && !currentDeviceId.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    GlassButton(
                        onClick = { showDisconnectDialog = true },
                        variant = GlassButtonVariant.Danger,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.LinkOff, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unpair & Wipe Server Data")
                    }
                }
            }
        }
    }
}
