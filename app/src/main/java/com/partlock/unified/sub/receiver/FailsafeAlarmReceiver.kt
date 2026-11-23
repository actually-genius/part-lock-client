package com.partlock.unified.sub.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.utils.AppLogger

class FailsafeAlarmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "FailsafeAlarmReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val targetProfileId = intent.getStringExtra("profile_id")
        AppLogger.i(TAG, "3-Day Fail-Safe alarm fired for profile: $targetProfileId")

        val profileManager = ProfileManager.getInstance(context)
        val profilesToUnlock = if (!targetProfileId.isNullOrEmpty()) {
            profileManager.getAllProfiles().filter { it.id == targetProfileId }
        } else {
            profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB }
        }

        for (profile in profilesToUnlock) {
            val subPrefs = SubPreferences(context, profile.id)
            if (subPrefs.isLocked) {
                AppLogger.i(TAG, "Unlocking Sub profile: ${profile.name} (${profile.id}) via 3-day fail-safe trigger")
                subPrefs.setUnlocked()
            }
        }
    }
}
