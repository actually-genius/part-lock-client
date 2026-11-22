package com.partlock.client.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.partlock.client.sync.AutoSyncManager
import com.partlock.client.utils.AppLogger

class PackageChangeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val data = intent.data
        val packageName = data?.schemeSpecificPart ?: data?.encodedSchemeSpecificPart
        AppLogger.i("PackageChangeReceiver", "Package event received: action=$action, package=$packageName")

        when (action) {
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_REPLACED -> {
                AutoSyncManager.getInstance(context).onPackageChanged(packageName)
            }
        }
    }
}
