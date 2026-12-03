package com.dashu.carpowermgr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PowerMonitorService.start(context)
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_POWER_CONNECTED -> {
                if (PowerPrefs.isAutoPowerSleep(context)) {
                    PowerController.wakeUp(context, intent.action ?: "boot")
                }
            }
            Intent.ACTION_POWER_DISCONNECTED -> {
                if (PowerPrefs.isAutoPowerSleep(context)) {
                    PowerController.goToSleep(context, "USB power disconnected")
                }
            }
        }
    }
}
