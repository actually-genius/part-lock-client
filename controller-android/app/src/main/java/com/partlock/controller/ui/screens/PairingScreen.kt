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
import com.partlock.controller.ui.InAppLogViewerDialog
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
    val activeAccount = accountManager.getActiveAccount()

    var pinInput by remember { mutableStateOf("") }
    var serverUrlInput by remember(activeAccount?.id) {
        mutableStateOf(activeAccount?.serverUrl ?: apiClient.serverUrl)
    }
    var isPairing by remember { mutableStateOf(false) }
    var pingStatus by remember { mutableStateOf<String?>(null) }
    var isPingSuccess by remember { mutableStateOf(false) }
    var isTestingConnection by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }
    var isDisconnecting by remember { mutableStateOf(false) }

    if (showLogsDialog) {
        InAppLogViewerDialog(onDismiss = { showLogsDialog = false })
    }

    if (showDisconnectDialog && !currentDeviceId.isNullOrEmpty()) {
        AlertDialog(
            onDismissRequest = { if (!isDisconnecting) showDisconnectDialog = false },
            title = {
                Text("Unpair & Wipe Server Records?", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "This will disconnect device $currentDeviceId and permanently purge all stored data, policies, and locks from the server.",
                    color = Color(0xFFCBD5E1)
                )
            },
            confirmButton = {
                Button(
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                ) {
                    Text(if (isDisconnecting) "Wiping..." else "Unpair & Wipe")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisconnectDialog = false },
                    enabled = !isDisconnecting
                ) {
                    Text("Cancel", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Server URL Configuration Card for Active Account
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Server Address (${activeAccount?.name ?: "Active Account"})",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (pingStatus != null) {
                        Text(
                            text = pingStatus!!,
                            color = if (isPingSuccess) Color(0xFF10B981) else Color(0xFFEF4444),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Set backend address (e.g. http://192.168.1.50:3001 or cloud server).",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = serverUrlInput,
                    onValueChange = { serverUrlInput = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("http(s)://example.com", color = Color(0xFF64748B)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF10B981),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            isTestingConnection = true
                            pingStatus = "Pinging..."
                            apiClient.testConnection(serverUrlInput) { success, latency ->
                                isTestingConnection = false
                                isPingSuccess = success
                                pingStatus = if (success) "Online (${latency}ms)" else "Unreachable"
                            }
                        },
                        enabled = !isTestingConnection && serverUrlInput.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isTestingConnection) "Pinging..." else "Test Connection", fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            val trimmedUrl = serverUrlInput.trim().trimEnd('/')
                            apiClient.updateActiveAccount(trimmedUrl, activeAccount?.authToken, activeAccount?.clientPublicKey)
                            val cur = accountManager.getActiveAccount()
                            if (cur != null) {
                                val updated = cur.copy(serverUrl = trimmedUrl)
                                accountManager.updateAccount(updated)
                            }
                            pingStatus = "Saved"
                            isPingSuccess = true
                            Toast.makeText(context, "Server address updated for ${cur?.name ?: "account"}!", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save & Apply", fontSize = 12.sp)
                    }
                }
            }
        }

        // 6-Digit PIN Pairing Card (Zero Backdoor - Cryptographic Mutual Verification Only)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Default.QrCode,
                    contentDescription = null,
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "Pair with 6-Digit PIN",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Ask your partner to tap 'Generate Pairing PIN' in their app and enter the 6 digits below.",
                    color = Color(0xFF94A3B8),
                    fontSize = 13.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 6) pinInput = it },
                    placeholder = { Text("e.g. 849201", color = Color(0xFF64748B)) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        letterSpacing = 6.sp,
                        color = Color(0xFF10B981)
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF10B981),
                        unfocusedBorderColor = Color(0xFF334155)
                    )
                )

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        val currentUrl = (serverUrlInput.ifBlank { apiClient.serverUrl }).trim().trimEnd('/')
                        if (currentUrl.isBlank()) {
                            Toast.makeText(context, "Please configure Server URL first!", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (pinInput.trim().length != 6) {
                            Toast.makeText(context, "Enter a valid 6-digit PIN", Toast.LENGTH_SHORT).show()
                            return@Button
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
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isPairing) "Verifying & Exchanging Keys..." else "Confirm Pairing & Exchange ECC Key")
                }
            }
        }

        // Cryptographic Fingerprint Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Controller Identity (ECC P-256)", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                Spacer(modifier = Modifier.height(8.dp))
                val pubKey = activeAccount?.controllerPublicKey ?: ""
                val fingerprint = if (pubKey.length > 28) pubKey.take(14) + "..." + pubKey.takeLast(14) else if (pubKey.isNotEmpty()) pubKey else "Generating..."
                Text(
                    text = "Profile: ${activeAccount?.name ?: "Default"}\nPublic Key:\n$fingerprint",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(4.dp))
                val isLinked = !currentDeviceId.isNullOrEmpty()
                Text(
                    text = "Status: ${if (isLinked) "Linked with device $currentDeviceId" else "Awaiting pairing"}",
                    color = if (isLinked) Color(0xFF10B981) else Color(0xFFF59E0B),
                    fontSize = 12.sp
                )

                if (isLinked && !currentDeviceId.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { showDisconnectDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.LinkOff, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unpair & Wipe Server Data")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = { showLogsDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("View Live In-App Logs (Logcat)")
                }
            }
        }
    }
}
