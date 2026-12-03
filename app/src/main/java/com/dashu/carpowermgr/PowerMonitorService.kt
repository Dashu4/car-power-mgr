package com.dashu.carpowermgr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

class PowerMonitorService : Service() {
    companion object {
        private const val TAG = "CarPowerSvc"
        private const val CHANNEL_ID = "carpower_monitor"
        private const val NOTIF_ID = 101
        const val ACTION_UPDATE_SCREEN_LOCK = "com.dashu.carpowermgr.UPDATE_SCREEN_LOCK"

        fun start(ctx: Context) {
            val i = Intent(ctx, PowerMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(i)
            } else {
                ctx.startService(i)
            }
        }
    }

    private var shutdownTriggered = false
    private var usbScreenWakeLock: PowerManager.WakeLock? = null

    private fun updateUsbScreenWakeLock(isPluggedIn: Boolean) {
        val shouldHold = isPluggedIn && PowerPrefs.isKeepScreenOnUsb(this)
        try {
            if (shouldHold) {
                if (usbScreenWakeLock?.isHeld != true) {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    @Suppress("DEPRECATION")
                    usbScreenWakeLock = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE,
                        "carpower:usb_screen_on"
                    ).apply { acquire() }
                }
            } else {
                if (usbScreenWakeLock?.isHeld == true) {
                    usbScreenWakeLock?.release()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "usbScreenWakeLock update failed", t)
        }
    }

    private fun isCurrentlyPluggedIn(): Boolean {
        val batt = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = batt?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0
    }

    private val eventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    shutdownTriggered = false
                    updateUsbScreenWakeLock(true)
                    if (PowerPrefs.isAutoPowerSleep(context)) {
                        PowerController.wakeUp(context, "USB power connected")
                    }
                    updateNotification()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    updateUsbScreenWakeLock(false)
                    if (SystemClock.elapsedRealtime() < 20_000L) {
                        Log.i(TAG, "Ignoring power disconnect right after boot")
                        return
                    }
                    if (PowerPrefs.isAutoPowerSleep(context)) {
                        PowerController.goToSleep(context, "USB power disconnected")
                    }
                    updateNotification()
                }
                ACTION_UPDATE_SCREEN_LOCK -> {
                    updateUsbScreenWakeLock(isCurrentlyPluggedIn())
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (PowerPrefs.isWakeOnButton(context) && PowerPrefs.isSleeping(context)) {
                        PowerController.wakeUp(context, "Power button / screen on")
                    }
                    updateNotification()
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    if (level >= 0 && scale > 0) {
                        val pct = (level * 100) / scale
                        val isCharging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING
                        if (!isCharging &&
                            PowerPrefs.isSleeping(context) &&
                            PowerPrefs.isLowBattShutdown(context) &&
                            pct <= PowerPrefs.getLowBattThreshold(context) &&
                            !shutdownTriggered
                        ) {
                            shutdownTriggered = true
                            PowerController.shutdownNow()
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIF_ID, buildNotification())
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(ACTION_UPDATE_SCREEN_LOCK)
        }
        registerReceiver(eventReceiver, filter)
        PowerController.runRoot(
            listOf(
                "dumpsys deviceidle whitelist +$packageName",
                "pm grant $packageName android.permission.WRITE_SECURE_SETTINGS"
            )
        )
        PowerController.applyStayOnWhilePluggedIn(this)
        updateUsbScreenWakeLock(isCurrentlyPluggedIn())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        updateNotification()
        return START_STICKY
    }

    override fun onDestroy() {
        updateUsbScreenWakeLock(false)
        try {
            unregisterReceiver(eventReceiver)
        } catch (_: Throwable) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(CHANNEL_ID, "CarPower Monitor", NotificationManager.IMPORTANCE_MIN)
            nm.createNotificationChannel(ch)
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT
        )
        val state = if (PowerPrefs.isSleeping(this)) "Deep Sleep (Battery Save)" else "Awake (Boost)"
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this).setPriority(Notification.PRIORITY_MIN)
        }
        return builder
            .setContentTitle("CarPower")
            .setContentText("State: $state")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}
