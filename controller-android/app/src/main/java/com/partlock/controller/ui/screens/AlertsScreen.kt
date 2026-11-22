package com.partlock.controller.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.controller.network.ControllerApiClient
import com.partlock.controller.network.TamperAlert
import com.partlock.controller.ui.components.GlassCard
import com.partlock.controller.ui.components.GlassTopBar
import com.partlock.controller.ui.theme.LiquidGlassTheme
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(
    deviceId: String?,
    apiClient: ControllerApiClient,
    alerts: List<TamperAlert>,
    onClearAlerts: () -> Unit
) {
    val colors = LiquidGlassTheme.colors

    Scaffold(
        topBar = {
            GlassTopBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = colors.danger
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Tamper & Bypass Feed", fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    }
                },
                actions = {
                    if (alerts.isNotEmpty() && deviceId != null) {
                        IconButton(onClick = {
                            apiClient.acknowledgeAlerts(deviceId)
                            onClearAlerts()
                        }) {
                            Icon(Icons.Default.Check, contentDescription = "Clear Alerts", tint = colors.success)
                        }
                    }
                }
            )
        },
        containerColor = colors.backdrop
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            if (alerts.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(70.dp)
                                .background(colors.success.copy(alpha = 0.15f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Security,
                                contentDescription = null,
                                tint = colors.success,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text("All Secure — No Tamper Events", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "You will be alerted instantly if your partner attempts to bypass the lock or revoke permissions.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 24.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(alerts) { alert ->
                        val timeStr = SimpleDateFormat("h:mm:ss a, MMM d", Locale.getDefault())
                            .format(Date(alert.timestamp))

                        GlassCard(
                            glowEffect = true,
                            contentPadding = 16.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .background(colors.danger.copy(alpha = 0.2f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = colors.danger,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = formatAlertTitle(alert.alertType),
                                            color = colors.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        )
                                        Text(
                                            text = timeStr,
                                            color = colors.textTertiary,
                                            fontSize = 11.sp
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    Text(
                                        text = alert.details,
                                        color = colors.textSecondary,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatAlertTitle(alertType: String): String {
    return when (alertType) {
        "OVERLAY_PERMISSION_REVOKED" -> "🚨 Overlay Revoked"
        "SETTINGS_TAMPER" -> "⚠️ Settings Opened"
        "APP_FORCE_CLOSE_ATTEMPT" -> "🚨 Force Close Attempt"
        "INVALID_SIGNATURE_ATTEMPT" -> "🛑 Invalid Signature"
        else -> "⚠️ Security Event: $alertType"
    }
}
