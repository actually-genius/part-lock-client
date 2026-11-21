package com.partlock.controller

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.delay
import com.partlock.controller.data.AccountManager
import com.partlock.controller.data.model.ControllerAccount
import com.partlock.controller.network.ControllerApiClient
import com.partlock.controller.network.DeviceApp
import com.partlock.controller.network.TamperAlert
import com.partlock.controller.ui.InAppLogViewerDialog
import com.partlock.controller.ui.screens.AlertsScreen
import com.partlock.controller.ui.screens.AppManagerScreen
import com.partlock.controller.ui.screens.FocusControlScreen
import com.partlock.controller.ui.screens.PairingScreen
import com.partlock.controller.utils.AppLogger

class MainActivity : ComponentActivity() {

    private lateinit var accountManager: AccountManager
    private lateinit var apiClient: ControllerApiClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accountManager = AccountManager(this)
        apiClient = ControllerApiClient(this)

        // Initialize session with active account credentials
        val activeAccount = accountManager.getActiveAccount()
        if (activeAccount != null) {
            AppLogger.i("Account", "Initializing active account: ${activeAccount.name} (${activeAccount.id})")
            apiClient.updateActiveAccount(
                activeAccount.serverUrl,
                activeAccount.authToken,
                activeAccount.clientPublicKey,
                activeAccount.controllerPublicKey,
                activeAccount.controllerPrivateKey
            )
        }

        setContent {
            ControllerAppUI(
                accountManager = accountManager,
                apiClient = apiClient,
                onShowTamperNotification = ::showTamperNotification
            )
        }
    }

    private fun showTamperNotification(alert: TamperAlert) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(this, ControllerApp.CHANNEL_ID_TAMPER)
            .setContentTitle("🚨 Partner Lock Tamper Alert!")
            .setContentText(alert.details)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        manager.notify((System.currentTimeMillis() % 10000).toInt(), notification)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControllerAppUI(
    accountManager: AccountManager,
    apiClient: ControllerApiClient,
    onShowTamperNotification: (TamperAlert) -> Unit
) {
    val context = LocalContext.current
    var accounts by remember { mutableStateOf(accountManager.getAccounts()) }
    var activeAccount by remember { mutableStateOf(accountManager.getActiveAccount()) }

    var selectedTab by remember { mutableStateOf(if (activeAccount?.pairedDeviceId == null) 3 else 0) }
    var deviceId by remember { mutableStateOf(activeAccount?.pairedDeviceId) }
    var isLocked by remember { mutableStateOf(false) }
    var lockedAt by remember { mutableStateOf(0L) }
    var expiresAt by remember { mutableStateOf(0L) }
    var apps by remember { mutableStateOf<List<DeviceApp>>(emptyList()) }
    var allowedPackages by remember { mutableStateOf<Set<String>>(emptySet()) }
    var blockedPackages by remember { mutableStateOf<Set<String>>(emptySet()) }
    var alerts by remember { mutableStateOf<List<TamperAlert>>(emptyList()) }

    var showAccountSheet by remember { mutableStateOf(false) }
    var showAddAccountDialog by remember { mutableStateOf(false) }
    var showServerSettingsDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }

    // Clean state reset and account switch lifecycle
    val switchActiveAccount: (ControllerAccount) -> Unit = { targetAccount ->
        // 1. WebSocket teardown
        apiClient.disconnectWebSocket(1000, "Account switch")

        // 2. Wipe in-memory UI state
        deviceId = targetAccount.pairedDeviceId
        isLocked = false
        lockedAt = 0L
        expiresAt = 0L
        apps = emptyList()
        allowedPackages = emptySet()
        blockedPackages = emptySet()
        alerts = emptyList()

        // 3. Rebind cryptographic keys
        // ECC keys removed

        // 4. Rebind API client session
        AppLogger.i("Account", "Switching account session to: ${targetAccount.name}")
        apiClient.updateActiveAccount(
            targetAccount.serverUrl,
            targetAccount.authToken,
            targetAccount.clientPublicKey,
            targetAccount.controllerPublicKey,
            targetAccount.controllerPrivateKey
        )

        // 5. Update AccountManager active pointer and local Compose state
        accountManager.switchAccount(targetAccount.id)
        activeAccount = targetAccount
        accounts = accountManager.getAccounts()

        // 6. Connect WebSocket and fetch fresh device state if paired
        if (!targetAccount.pairedDeviceId.isNullOrEmpty()) {
            apiClient.connectWebSocket(targetAccount.pairedDeviceId)
            apiClient.fetchDevice(targetAccount.pairedDeviceId) { dev ->
                if (dev != null) {
                    apiClient.onDeviceStateUpdated?.invoke(dev)
                }
            }
            if (selectedTab == 3) {
                selectedTab = 0
            }
        } else {
            selectedTab = 3
        }

        Toast.makeText(context, "Switched to: ${targetAccount.name}", Toast.LENGTH_SHORT).show()
    }

    // Set up API client incoming event listeners once
    LaunchedEffect(Unit) {
        if (!deviceId.isNullOrEmpty()) {
            apiClient.connectWebSocket(deviceId)
        }

        apiClient.onTamperAlertReceived = { alert ->
            alerts = listOf(alert) + alerts
            onShowTamperNotification(alert)
        }

        apiClient.onAppsReceived = { updatedApps ->
            apps = updatedApps
        }

        apiClient.onPolicyReceived = { allowed, blocked ->
            allowedPackages = allowed
            blockedPackages = blocked
        }

        apiClient.onLockStateReceived = { locked, lAt, expAt ->
            isLocked = locked
            lockedAt = lAt
            expiresAt = expAt
        }

        apiClient.onDeviceStateUpdated = { dev ->
            val lockObj = dev.optJSONObject("lockState")
            if (lockObj != null) {
                isLocked = lockObj.optBoolean("isLocked")
                lockedAt = lockObj.optLong("lockedAt")
                expiresAt = lockObj.optLong("expiresAt")
            }
            val policyObj = dev.optJSONObject("policy")
            if (policyObj != null) {
                val allowArr = policyObj.optJSONArray("allowedPackages")
                if (allowArr != null) {
                    val s = mutableSetOf<String>()
                    for (i in 0 until allowArr.length()) s.add(allowArr.getString(i))
                    allowedPackages = s
                }
                val blockArr = policyObj.optJSONArray("blockedPackages")
                if (blockArr != null) {
                    val s = mutableSetOf<String>()
                    for (i in 0 until blockArr.length()) s.add(blockArr.getString(i))
                    blockedPackages = s
                }
            }
            // Decrypt or parse apps if present in device object
            val appsList = apiClient.parseAppsPayload(dev)
            if (appsList.isNotEmpty()) {
                apps = appsList
            }
        }

        apiClient.onDeviceDisconnected = { unlinkedDeviceId ->
            AppLogger.w("UI", "Partner device $unlinkedDeviceId unlinked or wiped on server. Resetting controller state.")
            val cur = accountManager.getActiveAccount()
            if (cur != null && (cur.pairedDeviceId == unlinkedDeviceId || unlinkedDeviceId.isEmpty() || cur.pairedDeviceId == deviceId)) {
                val updated = cur.copy(
                    pairedDeviceId = null,
                    pairedDeviceName = null,
                    clientPublicKey = null,
                    authToken = null
                )
                accountManager.updateAccount(updated)
                activeAccount = updated
                accounts = accountManager.getAccounts()
                apiClient.updateActiveAccount(
                    updated.serverUrl,
                    null,
                    null,
                    updated.controllerPublicKey,
                    updated.controllerPrivateKey
                )
                apiClient.disconnectWebSocket()
                deviceId = null
                apps = emptyList()
                alerts = emptyList()
                isLocked = false
                selectedTab = 3
                Toast.makeText(context, "Partner device unlinked and server data wiped.", Toast.LENGTH_LONG).show()
            }
        }
    }

    // Polling fallback: strictly polls active device only; never queries unverified devices
    LaunchedEffect(activeAccount?.id, deviceId) {
        while (true) {
            val currentId = deviceId
            if (!currentId.isNullOrEmpty()) {
                apiClient.fetchDevice(currentId) { dev ->
                    if (dev != null) {
                        apiClient.onDeviceStateUpdated?.invoke(dev)
                    }
                }
            }
            delay(4000)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Surface(
                        onClick = { showAccountSheet = true },
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF1E293B),
                        border = BorderStroke(1.dp, Color(0xFF334155))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = activeAccount?.name ?: "No Account",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = Color.White,
                                    maxLines = 1
                                )
                                Text(
                                    text = parseHostFromUrl(activeAccount?.serverUrl ?: ""),
                                    fontSize = 11.sp,
                                    color = Color(0xFF94A3B8),
                                    maxLines = 1
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Switch Account",
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showLogsDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = "Live In-App Logs",
                            tint = Color(0xFF38BDF8)
                        )
                    }
                    IconButton(onClick = { showServerSettingsDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Server Settings",
                            tint = Color(0xFF94A3B8)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF0F172A),
                contentColor = Color.White
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Shield, contentDescription = "Control") },
                    label = { Text("Control") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF10B981),
                        selectedTextColor = Color(0xFF10B981),
                        unselectedIconColor = Color(0xFF64748B),
                        unselectedTextColor = Color(0xFF64748B),
                        indicatorColor = Color(0xFF10B981).copy(alpha = 0.15f)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Apps, contentDescription = "Apps") },
                    label = { Text("Apps") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF10B981),
                        selectedTextColor = Color(0xFF10B981),
                        unselectedIconColor = Color(0xFF64748B),
                        unselectedTextColor = Color(0xFF64748B),
                        indicatorColor = Color(0xFF10B981).copy(alpha = 0.15f)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (alerts.isNotEmpty()) {
                                    Badge(containerColor = Color(0xFFEF4444)) {
                                        Text("${alerts.size}", fontSize = 10.sp)
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = "Alerts")
                        }
                    },
                    label = { Text("Alerts") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFFEF4444),
                        selectedTextColor = Color(0xFFEF4444),
                        unselectedIconColor = Color(0xFF64748B),
                        unselectedTextColor = Color(0xFF64748B),
                        indicatorColor = Color(0xFFEF4444).copy(alpha = 0.15f)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Link, contentDescription = "Pairing") },
                    label = { Text("Pairing") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF10B981),
                        selectedTextColor = Color(0xFF10B981),
                        unselectedIconColor = Color(0xFF64748B),
                        unselectedTextColor = Color(0xFF64748B),
                        indicatorColor = Color(0xFF10B981).copy(alpha = 0.15f)
                    )
                )
            }
        },
        containerColor = Color(0xFF020617)
    ) { innerPadding ->
        Surface(
            modifier = Modifier.padding(innerPadding),
            color = Color(0xFF020617)
        ) {
            when (selectedTab) {
                0 -> FocusControlScreen(
                    deviceId = deviceId,
                    apiClient = apiClient,
                    isLocked = isLocked,
                    lockedAt = lockedAt,
                    expiresAt = expiresAt,
                    allowedPackages = allowedPackages.toList(),
                    blockedPackages = blockedPackages.toList(),
                    onLockStateChanged = { locked, lAt, expAt ->
                        isLocked = locked
                        lockedAt = lAt
                        expiresAt = expAt
                    },
                    onOpenSettings = { showServerSettingsDialog = true },
                    onDeviceSelected = { id ->
                        deviceId = id
                    }
                )
                1 -> AppManagerScreen(
                    deviceId = deviceId,
                    apiClient = apiClient,
                    apps = apps,
                    allowedPackages = allowedPackages,
                    blockedPackages = blockedPackages,
                    onPolicyUpdated = { allowed, blocked ->
                        allowedPackages = allowed
                        blockedPackages = blocked
                    }
                )
                2 -> AlertsScreen(
                    deviceId = deviceId,
                    apiClient = apiClient,
                    alerts = alerts,
                    onClearAlerts = { alerts = emptyList() }
                )
                3 -> PairingScreen(
                    currentDeviceId = deviceId,
                    accountManager = accountManager,
                    apiClient = apiClient,
                    onPairingSuccess = { newId ->
                        deviceId = newId
                        activeAccount = accountManager.getActiveAccount()
                        accounts = accountManager.getAccounts()
                        apiClient.connectWebSocket(newId)
                        selectedTab = 0
                    },
                    onDeviceUnpaired = {
                        deviceId = null
                        activeAccount = accountManager.getActiveAccount()
                        accounts = accountManager.getAccounts()
                        isLocked = false
                        apps = emptyList()
                        alerts = emptyList()
                    }
                )
            }
        }
    }

    if (showLogsDialog) {
        InAppLogViewerDialog(onDismiss = { showLogsDialog = false })
    }

    // Modal Bottom Sheet for Account Selection
    if (showAccountSheet) {
        AccountSelectionSheet(
            accounts = accounts,
            activeAccountId = activeAccount?.id,
            onAccountSelected = { target ->
                showAccountSheet = false
                if (target.id != activeAccount?.id) {
                    switchActiveAccount(target)
                }
            },
            onAddNewAccount = {
                showAccountSheet = false
                showAddAccountDialog = true
            },
            onDeleteAccount = { accountId ->
                accountManager.deleteAccount(accountId)
                accounts = accountManager.getAccounts()
                val newActive = accountManager.getActiveAccount()
                if (newActive != null && newActive.id != activeAccount?.id) {
                    switchActiveAccount(newActive)
                } else {
                    activeAccount = newActive
                }
            },
            onDismiss = { showAccountSheet = false }
        )
    }

    // Dialog to Add a New Controller Account Profile
    if (showAddAccountDialog) {
        AddAccountDialog(
            defaultServerUrl = activeAccount?.serverUrl ?: "",
            onDismiss = { showAddAccountDialog = false },
            onCreateAccount = { name, url ->
                showAddAccountDialog = false
                val created = accountManager.createAccount(name, url)
                switchActiveAccount(created)
            }
        )
    }

    // Server Settings Dialog for Current Active Account
    if (showServerSettingsDialog) {
        ServerSettingsDialog(
            currentUrl = activeAccount?.serverUrl ?: apiClient.serverUrl,
            apiClient = apiClient,
            onDismiss = { showServerSettingsDialog = false },
            onSave = { newUrl ->
                val trimmed = newUrl.trim().trimEnd('/')
                apiClient.updateAccountSession(trimmed, activeAccount?.authToken)
                val cur = accountManager.getActiveAccount()
                if (cur != null) {
                    val updated = cur.copy(serverUrl = trimmed)
                    accountManager.updateAccount(updated)
                    activeAccount = updated
                    accounts = accountManager.getAccounts()
                }
                showServerSettingsDialog = false
                Toast.makeText(context, "Server updated for active account", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

/**
 * Account Selection Bottom Sheet displaying account list, radio selection, and Add Account action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSelectionSheet(
    accounts: List<ControllerAccount>,
    activeAccountId: String?,
    onAccountSelected: (ControllerAccount) -> Unit,
    onAddNewAccount: () -> Unit,
    onDeleteAccount: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0F172A),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color(0xFF64748B)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Controller Accounts",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${accounts.size} profiles",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
            }
            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                items(accounts) { account ->
                    val isSelected = account.id == activeAccountId
                    AccountItemCard(
                        account = account,
                        isSelected = isSelected,
                        canDelete = accounts.size > 1 && !isSelected,
                        onSelect = { onAccountSelected(account) },
                        onDelete = { onDeleteAccount(account.id) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedButton(
                onClick = onAddNewAccount,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF10B981)),
                border = BorderStroke(1.dp, Color(0xFF10B981)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Add New Account", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Account Item Card for account switcher list.
 */
@Composable
fun AccountItemCard(
    account: ControllerAccount,
    isSelected: Boolean,
    canDelete: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) Color(0xFF10B981).copy(alpha = 0.15f) else Color(0xFF1E293B)
        ),
        border = if (isSelected) BorderStroke(1.dp, Color(0xFF10B981)) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onSelect,
                colors = RadioButtonDefaults.colors(
                    selectedColor = Color(0xFF10B981),
                    unselectedColor = Color(0xFF64748B)
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = account.name,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = account.serverUrl,
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                if (!account.pairedDeviceId.isNullOrEmpty()) {
                    Text(
                        text = "Paired: ${account.pairedDeviceName ?: account.pairedDeviceId}",
                        color = Color(0xFF10B981),
                        fontSize = 11.sp
                    )
                } else {
                    Text(
                        text = "Not paired",
                        color = Color(0xFFF59E0B),
                        fontSize = 11.sp
                    )
                }
            }
            if (canDelete) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete Account",
                        tint = Color(0xFFEF4444)
                    )
                }
            }
        }
    }
}

/**
 * Dialog for adding a new Controller Account.
 */
@Composable
fun AddAccountDialog(
    defaultServerUrl: String,
    onDismiss: () -> Unit,
    onCreateAccount: (name: String, serverUrl: String) -> Unit
) {
    var accountName by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf(defaultServerUrl) }
    var nameError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E293B),
        title = {
            Text("Add New Account", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Each account gets an isolated P-256 ECC keypair and separate device pairing credentials.",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = accountName,
                    onValueChange = {
                        accountName = it
                        nameError = false
                    },
                    label = { Text("Account Name (e.g. Work Phone)") },
                    isError = nameError,
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF10B981),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("http(s)://example.com", color = Color(0xFF64748B)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF10B981),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (accountName.isBlank()) {
                        nameError = true
                        return@Button
                    }
                    onCreateAccount(accountName.trim(), serverUrl.trim().trimEnd('/'))
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
            ) {
                Text("Create Account")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color(0xFF94A3B8))
            }
        }
    )
}

/**
 * Server Settings Dialog.
 */
@Composable
fun ServerSettingsDialog(
    currentUrl: String,
    apiClient: ControllerApiClient,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var urlInput by remember { mutableStateOf(currentUrl) }
    var pingStatus by remember { mutableStateOf<String?>(null) }
    var isPingSuccess by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E293B),
        title = {
            Text("Server Address Settings", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Set the backend IP or domain for the active account.",
                    color = Color(0xFF94A3B8),
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("http(s)://example.com", color = Color(0xFF64748B)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF10B981),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )

                if (pingStatus != null) {
                    Text(
                        text = pingStatus!!,
                        color = if (isPingSuccess) Color(0xFF10B981) else Color(0xFFEF4444),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = {
                        isTesting = true
                        pingStatus = "Testing connection..."
                        apiClient.testConnection(urlInput) { success, latency ->
                            isTesting = false
                            isPingSuccess = success
                            pingStatus = if (success) "Online (${latency}ms)" else "Unreachable"
                        }
                    },
                    enabled = !isTesting && urlInput.isNotBlank(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(if (isTesting) "Pinging..." else "Test Connection", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(urlInput) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
            ) {
                Text("Save & Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color(0xFF94A3B8))
            }
        }
    )
}

/**
 * Utility function to parse hostname and port from a URL string.
 */
private fun parseHostFromUrl(urlString: String): String {
    return try {
        val uri = Uri.parse(urlString)
        val host = uri.host ?: urlString.removePrefix("http://").removePrefix("https://").substringBefore("/")
        val port = if (uri.port != -1) ":${uri.port}" else ""
        if (host.isNotEmpty()) "$host$port" else urlString
    } catch (e: Exception) {
        urlString
    }
}
