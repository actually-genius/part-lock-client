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
import com.partlock.controller.sync.ControllerSyncManager
import com.partlock.controller.ui.components.GlassButton
import com.partlock.controller.ui.components.GlassButtonVariant
import com.partlock.controller.ui.components.GlassCard
import com.partlock.controller.ui.components.GlassTopBar
import com.partlock.controller.ui.screens.AlertsScreen
import com.partlock.controller.ui.screens.AppManagerScreen
import com.partlock.controller.ui.screens.FocusControlScreen
import com.partlock.controller.ui.screens.PairingScreen
import com.partlock.controller.ui.settings.SettingsScreen
import com.partlock.controller.ui.theme.AppTheme
import com.partlock.controller.ui.theme.LiquidGlassTheme
import com.partlock.controller.ui.theme.PartLockTheme
import com.partlock.controller.utils.AppLogger

class MainActivity : ComponentActivity() {

    private lateinit var accountManager: AccountManager
    private lateinit var apiClient: ControllerApiClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accountManager = AccountManager(this)
        apiClient = ControllerApiClient(this)
        ControllerSyncManager.initialize(application, apiClient, accountManager)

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
            PartLockTheme(selectedTheme = AppTheme.fromString(accountManager.selectedTheme)) {
                ControllerAppUI(
                    accountManager = accountManager,
                    apiClient = apiClient,
                    onShowTamperNotification = ::showTamperNotification
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ControllerSyncManager.getInstance(this).onForegroundResume()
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
    val colors = LiquidGlassTheme.colors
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
    var showSettingsScreen by remember { mutableStateOf(false) }

    if (showSettingsScreen) {
        SettingsScreen(
            accountManager = accountManager,
            apiClient = apiClient,
            activeAccount = activeAccount,
            onBack = {
                showSettingsScreen = false
                activeAccount = accountManager.getActiveAccount()
                accounts = accountManager.getAccounts()
            },
            onForceRefresh = {
                val curId = deviceId
                if (!curId.isNullOrEmpty()) {
                    apiClient.fetchDevice(curId) { dev ->
                        if (dev != null) apiClient.onDeviceStateUpdated?.invoke(dev)
                    }
                }
            }
        )
        return
    }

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
            GlassTopBar(
                title = {
                    Surface(
                        onClick = { showAccountSheet = true },
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceGlassLight,
                        border = colors.glassBorderStroke
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = activeAccount?.name ?: "No Account",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = colors.textPrimary,
                                    maxLines = 1
                                )
                                Text(
                                    text = parseHostFromUrl(activeAccount?.serverUrl ?: ""),
                                    fontSize = 11.sp,
                                    color = colors.textMuted,
                                    maxLines = 1
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Switch Account",
                                tint = colors.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showSettingsScreen = true }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = colors.primary
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = colors.surfaceGlass.copy(alpha = 0.95f),
                contentColor = colors.textPrimary
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Shield, contentDescription = "Control") },
                    label = { Text("Control") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.primary,
                        selectedTextColor = colors.primary,
                        unselectedIconColor = colors.textMuted,
                        unselectedTextColor = colors.textMuted,
                        indicatorColor = colors.accentSubtle
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Apps, contentDescription = "Apps") },
                    label = { Text("Apps") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.primary,
                        selectedTextColor = colors.primary,
                        unselectedIconColor = colors.textMuted,
                        unselectedTextColor = colors.textMuted,
                        indicatorColor = colors.accentSubtle
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (alerts.isNotEmpty()) {
                                    Badge(containerColor = colors.error) {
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
                        selectedIconColor = colors.error,
                        selectedTextColor = colors.error,
                        unselectedIconColor = colors.textMuted,
                        unselectedTextColor = colors.textMuted,
                        indicatorColor = colors.error.copy(alpha = 0.15f)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Link, contentDescription = "Pairing") },
                    label = { Text("Pairing") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.primary,
                        selectedTextColor = colors.primary,
                        unselectedIconColor = colors.textMuted,
                        unselectedTextColor = colors.textMuted,
                        indicatorColor = colors.accentSubtle
                    )
                )
            }
        },
        containerColor = colors.background
    ) { innerPadding ->
        Surface(
            modifier = Modifier.padding(innerPadding),
            color = colors.background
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
                    onOpenSettings = { showSettingsScreen = true },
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
    val colors = LiquidGlassTheme.colors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceGlassLight,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.textMuted) }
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
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${accounts.size} profiles",
                    color = colors.textMuted,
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

            GlassButton(
                onClick = onAddNewAccount,
                variant = GlassButtonVariant.Outlined,
                modifier = Modifier.fillMaxWidth(),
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
    val colors = LiquidGlassTheme.colors

    GlassCard(
        onClick = onSelect,
        glowEffect = isSelected,
        shape = RoundedCornerShape(12.dp),
        contentPadding = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onSelect,
                colors = RadioButtonDefaults.colors(
                    selectedColor = colors.primary,
                    unselectedColor = colors.textMuted
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = account.name,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = account.serverUrl,
                    color = colors.textMuted,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                if (!account.pairedDeviceId.isNullOrEmpty()) {
                    Text(
                        text = "Paired: ${account.pairedDeviceName ?: account.pairedDeviceId}",
                        color = colors.success,
                        fontSize = 11.sp
                    )
                } else {
                    Text(
                        text = "Not paired",
                        color = colors.warning,
                        fontSize = 11.sp
                    )
                }
            }
            if (canDelete) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete Account",
                        tint = colors.error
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
    val colors = LiquidGlassTheme.colors
    var accountName by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf(defaultServerUrl) }
    var nameError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceGlassLight,
        title = {
            Text("Add New Account", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Each account gets an isolated P-256 ECC keypair and separate device pairing credentials.",
                    color = colors.textMuted,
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
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderGradientStart.copy(alpha = 0.35f),
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedLabelColor = colors.primary,
                        unfocusedLabelColor = colors.textMuted
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("http(s)://example.com", color = colors.textMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderGradientStart.copy(alpha = 0.35f),
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedLabelColor = colors.primary,
                        unfocusedLabelColor = colors.textMuted
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            GlassButton(
                onClick = {
                    if (accountName.isBlank()) {
                        nameError = true
                        return@GlassButton
                    }
                    onCreateAccount(accountName.trim(), serverUrl.trim().trimEnd('/'))
                },
                variant = GlassButtonVariant.Primary
            ) {
                Text("Create Account")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.textMuted)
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
