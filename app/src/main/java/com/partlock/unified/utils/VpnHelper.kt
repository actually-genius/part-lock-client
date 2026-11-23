package com.partlock.unified.utils

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.partlock.unified.UnifiedApp
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole

/**
 * Manages VPN detection, status reporting, and platform-compliant VPN disconnection
 * behavior when lockdown is activated.
 *
 * Android Security Architecture Note:
 * On standard Android (without Device Owner / Knox MDM / root), third-party applications
 * cannot programmatically terminate or disconnect another application's VpnService.
 * This class accurately detects active VPN tunnels and launches the system VPN settings
 * with clear user guidance, while strictly avoiding false claims of programmatic disconnection.
 */
object VpnHelper {

    private const val TAG = "VpnHelper"
    private const val NOTIFICATION_ID_VPN_DISCONNECT = 1005

    // Track when system VPN settings was launched to avoid false tamper alerts
    @Volatile
    private var lastVpnSettingsLaunchTimestamp = 0L

    sealed class VpnActionResult {
        object DisabledInSettings : VpnActionResult() {
            override fun toString(): String = "Disable VPN on Lockdown setting is OFF"
        }
        object NoActiveVpn : VpnActionResult() {
            override fun toString(): String = "No active VPN connection detected"
        }
        data class Disconnected(val detail: String) : VpnActionResult() {
            override fun toString(): String = "VPN disconnected: $detail"
        }
        data class PlatformRestricted(val message: String, val settingsLaunched: Boolean) : VpnActionResult() {
            override fun toString(): String = "Platform restricted: $message (settingsLaunched=$settingsLaunched)"
        }
        data class Error(val error: String) : VpnActionResult() {
            override fun toString(): String = "VPN handling error: $error"
        }
    }

    /**
     * Checks if any network interface currently has an active VPN transport.
     */
    fun isVpnActive(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val activeNetwork = cm.activeNetwork
                if (activeNetwork != null) {
                    val caps = cm.getNetworkCapabilities(activeNetwork)
                    if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                        return true
                    }
                }
                // Check all active network interfaces in case of multi-network routing
                @Suppress("DEPRECATION")
                cm.allNetworks.any { network ->
                    cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                }
            } else {
                @Suppress("DEPRECATION")
                val networks = cm.allNetworks
                networks.any { network ->
                    @Suppress("DEPRECATION")
                    cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error checking VPN status: ${e.message}")
            false
        }
    }

    /**
     * Returns a human-readable status description for UI display and logs.
     */
    fun getVpnStatusDescription(context: Context): String {
        return if (isVpnActive(context)) {
            "Active (Third-Party Tunnel)"
        } else {
            "Disconnected / Inactive"
        }
    }

    /**
     * Handles VPN behavior upon lockdown activation according to active Sub profile preferences
     * and platform security boundaries.
     */
    fun handleVpnOnLockdown(context: Context, disableVpnRequired: Boolean? = null): VpnActionResult {
        val shouldDisable = disableVpnRequired ?: run {
            val profiles = ProfileManager.getInstance(context).getAllProfiles()
            profiles.any { it.role == ProfileRole.SUB && it.isPaired && it.disableVpnOnLockdown }
        }

        if (!shouldDisable) {
            AppLogger.i(TAG, "Lockdown activated: 'Disable VPN on Lockdown' is disabled. Taking no VPN action.")
            return VpnActionResult.DisabledInSettings
        }

        val vpnActive = isVpnActive(context)
        if (!vpnActive) {
            AppLogger.i(TAG, "Lockdown activated: 'Disable VPN on Lockdown' is enabled, but no active VPN detected.")
            return VpnActionResult.NoActiveVpn
        }

        AppLogger.w(TAG, "Lockdown activated with active VPN! Android platform security restricts programmatic " +
                "disconnection of third-party VPNs. Directing user to System VPN Settings with clear guidance.")

        // Show prominent high-priority notification with direct intent to VPN settings
        showVpnGuidanceNotification(context)

        // Launch system VPN settings
        val settingsLaunched = openVpnSettings(context)

        return VpnActionResult.PlatformRestricted(
            message = "Active VPN detected. Direct third-party VPN disconnection is restricted by Android platform security. " +
                    "Launched system VPN settings and posted guidance notification for user disconnection.",
            settingsLaunched = settingsLaunched
        )
    }

    /**
     * Launches the system VPN settings screen.
     */
    fun openVpnSettings(context: Context): Boolean {
        lastVpnSettingsLaunchTimestamp = System.currentTimeMillis()
        val intents = listOf(
            Intent(Settings.ACTION_VPN_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("android.net.vpn.SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )

        for (intent in intents) {
            try {
                context.startActivity(intent)
                AppLogger.i(TAG, "Successfully launched VPN settings with intent: ${intent.action}")
                return true
            } catch (_: Exception) {
                // Try next fallback intent
            }
        }

        AppLogger.e(TAG, "Failed to launch any system VPN settings intent")
        return false
    }

    /**
     * Checks if the user was recently directed to system settings to disconnect VPN.
     * Used by FocusEnforcementService to avoid triggering false positive tamper alerts.
     */
    fun isVpnSettingsLaunchExpected(): Boolean {
        val elapsed = System.currentTimeMillis() - lastVpnSettingsLaunchTimestamp
        return elapsed in 0..60_000 // 60-second window
    }

    /**
     * Displays a notification instructing the user to disconnect their VPN.
     */
    private fun showVpnGuidanceNotification(context: Context) {
        try {
            val vpnIntent = Intent(Settings.ACTION_VPN_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID_VPN_DISCONNECT,
                vpnIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, UnifiedApp.CHANNEL_ID_ALERTS)
                .setContentTitle("Disable VPN for Study Lockdown")
                .setContentText("Tap to open VPN Settings and disconnect your active VPN.")
                .setStyle(NotificationCompat.BigTextStyle().bigText(
                    "PartLock 'Disable VPN on Lockdown' is active. Android platform security requires you to " +
                            "turn off third-party VPNs in System Settings. Tap here to disconnect."
                ))
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.notify(NOTIFICATION_ID_VPN_DISCONNECT, notification)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to show VPN guidance notification: ${e.message}")
        }
    }
}
