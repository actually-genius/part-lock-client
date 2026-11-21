package com.partlock.client.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.partlock.client.data.PreferencesManager

class FailsafeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i("FailsafeAlarmReceiver", "3-Day Fail-Safe Alarm fired! Deactivating focus lock.")
        val prefs = PreferencesManager(context)
        prefs.setUnlocked()
    }
}
