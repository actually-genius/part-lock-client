package com.partlock.unified.dom.data

/**
 * Data models for the Dom (supervisor/controller) module in PartLock Unified.
 */

data class DeviceApp(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean = false,
    val category: String = "general",
    var isBlocked: Boolean = false
)

data class TamperAlert(
    val id: String,
    val timestamp: Long,
    val alertType: String,
    val details: String
)

data class PairingResult(
    val success: Boolean,
    val deviceId: String,
    val deviceName: String,
    val clientPublicKey: String,
    val authToken: String,
    val error: String? = null
)

data class DomDeviceDetail(
    val deviceId: String,
    val deviceName: String,
    val isLocked: Boolean = false,
    val lockExpiresAt: Long? = null,
    val lockdownMode: String = "APPS_LOCKDOWN",
    val totalApps: Int = 0,
    val blockedApps: Int = 0,
    val alertsCount: Int = 0,
    val lastSeen: Long = System.currentTimeMillis(),
    val allowedPackages: List<String> = emptyList(),
    val blockedPackages: List<String> = emptyList()
)
