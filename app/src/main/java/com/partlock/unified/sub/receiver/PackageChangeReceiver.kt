package com.partlock.unified.sub.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.partlock.unified.sub.sync.AutoSyncManager
import com.partlock.unified.utils.AppLogger

class PackageChangeReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "PackageChangeReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val packageName = intent.data?.schemeSpecificPart

        AppLogger.i(TAG, "Package broadcast received: action=$action, package=$packageName")

        when (action) {
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_REPLACED -> {
                AutoSyncManager.getInstance(context).onPackageChanged(packageName)
            }
        }
    }
}
