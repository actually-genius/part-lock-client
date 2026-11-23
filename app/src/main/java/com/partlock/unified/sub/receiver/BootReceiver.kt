package com.partlock.unified.sub.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.sub.service.FocusEnforcementService
import com.partlock.unified.utils.AppLogger

class BootReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_RESTART_SERVICE = "com.partlock.unified.sub.ACTION_RESTART_SERVICE"
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        AppLogger.i(TAG, "Received broadcast action: $action")

        val profileManager = ProfileManager.getInstance(context)
        if (profileManager.hasActiveSubService()) {
            AppLogger.i(TAG, "Active Sub profile detected. Launching FocusEnforcementService...")
            FocusEnforcementService.start(context)
        } else {
            AppLogger.d(TAG, "No active Sub profiles requiring background enforcement service.")
        }
    }
}
