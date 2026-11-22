package com.partlock.client

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.partlock.client.sync.AutoSyncManager

class PartLockApp : Application() {

    companion object {
        const val CHANNEL_ID_ENFORCER = "partlock_enforcer_channel"
        const val CHANNEL_ID_ALERTS = "partlock_alerts_channel"
        const val CHANNEL_ID_LOCK_OVERLAY = "partlock_lock_overlay_channel"
        lateinit var instance: PartLockApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        createNotificationChannels()
        AutoSyncManager.initialize(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            val enforcerChannel = NotificationChannel(
                CHANNEL_ID_ENFORCER,
                "Study Focus Enforcement",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows active study lock status"
            }

            val alertsChannel = NotificationChannel(
                CHANNEL_ID_ALERTS,
                "Security & Tamper Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifies on lock events and security triggers"
            }

            val lockOverlayChannel = NotificationChannel(
                CHANNEL_ID_LOCK_OVERLAY,
                "Study Focus Fullscreen Lock",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Brings up lock screen when forbidden apps are accessed"
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            manager?.createNotificationChannel(enforcerChannel)
            manager?.createNotificationChannel(alertsChannel)
            manager?.createNotificationChannel(lockOverlayChannel)
        }
    }
}
