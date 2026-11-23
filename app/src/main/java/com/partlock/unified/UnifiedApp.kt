package com.partlock.unified

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.profile.ProfileManager

class UnifiedApp : Application() {

    lateinit var profileManager: ProfileManager
        private set

    companion object {
        private const val TAG = "UnifiedApp"
        const val CHANNEL_ID_SERVICE = "partlock_service_channel"
        const val CHANNEL_ID_ALERTS = "partlock_alerts_channel"
    }

    override fun onCreate() {
        super.onCreate()

        // Explicitly load PartLock Rust native engine on app startup
        try {
            NativeLoader.loadLibrary("partlock")
            Log.i(TAG, "PartLock native engine loaded successfully on application startup")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to load PartLock native engine: ${e.message}", e)
        }

        profileManager = ProfileManager.getInstance(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID_SERVICE,
                "Focus Enforcement Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows ongoing focus enforcement and lockdown state"
            }

            val alertsChannel = NotificationChannel(
                CHANNEL_ID_ALERTS,
                "PartLock Alerts & Notifications",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shows high-priority tamper alerts and security guidance"
            }

            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(serviceChannel)
            manager?.createNotificationChannel(alertsChannel)
        }
    }
}
