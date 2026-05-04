package com.familycontrol.child

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = context.getSharedPreferences("family_guard", Context.MODE_PRIVATE)
            if (prefs.getBoolean("connected", false)) {
                context.startForegroundService(Intent(context, MonitoringService::class.java))
            }
        }
    }
}