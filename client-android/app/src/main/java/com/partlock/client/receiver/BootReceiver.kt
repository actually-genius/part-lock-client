package com.partlock.client.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.partlock.client.data.PreferencesManager
import com.partlock.client.service.FocusEnforcementService

class BootReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_WATCHDOG_PING = "com.partlock.client.ACTION_WATCHDOG_PING"
        const val ACTION_RESTART_SERVICE = "com.partlock.client.RESTART_SERVICE"
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        Log.i(TAG, "Lifecycle / Boot event received: $action")

        try {
            val prefs = PreferencesManager(context)
            if (prefs.isPaired || prefs.isLocked) {
                Log.i(TAG, "Device is paired/locked. Automatically starting FocusEnforcementService...")
                FocusEnforcementService.start(context)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking preferences on boot event: ${e.message}")
        }

        // Reschedule watchdog alarm to maintain persistence
        scheduleWatchdog(context)
    }

    private fun scheduleWatchdog(context: Context) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, BootReceiver::class.java).apply {
                action = ACTION_WATCHDOG_PING
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                1003,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val triggerAt = System.currentTimeMillis() + 15 * 60 * 1000 // every 15 minutes
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule watchdog: ${e.message}")
        }
    }
}
