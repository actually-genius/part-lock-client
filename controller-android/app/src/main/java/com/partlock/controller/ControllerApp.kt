package com.partlock.controller

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class ControllerApp : Application() {

    companion object {
        const val CHANNEL_ID_TAMPER = "controller_tamper_channel"
        lateinit var instance: ControllerApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            val tamperChannel = NotificationChannel(
                CHANNEL_ID_TAMPER,
                "Partner Bypass & Tamper Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifies immediately if partner attempts to bypass focus lock"
                enableVibration(true)
            }

            manager?.createNotificationChannel(tamperChannel)
        }
    }
}
