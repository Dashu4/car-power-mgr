package com.dashu.carpowermgr

import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.FileReader
import java.io.InputStreamReader
import java.util.concurrent.Executors

object PowerController {
    private const val TAG = "CarPowerCtrl"
    const val ACTION_STATE_CHANGED = "com.dashu.carpowermgr.STATE_CHANGED"
    const val ACTION_CANCEL_SLEEP_MEDIA = "com.dashu.carpowermgr.CANCEL_SLEEP_MEDIA"

    private val fastExecutor = Executors.newSingleThreadExecutor()
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private val protectedPackages = setOf(
        "com.dashu.carpowermgr",
        "com.topjohnwu.magisk"
    )

    private class RootShell(private val name: String) {
        private val lock = Any()
        private var proc: Process? = null
        private var out: DataOutputStream? = null
        private var input: BufferedReader? = null

        private fun ensureOpenLocked(): Boolean {
            try {
                val p = proc
                if (p != null) {
                    try {
                        p.exitValue()
                    } catch (_: IllegalThreadStateException) {
                        return true
                    }
                }
                val newProc = Runtime.getRuntime().exec("su")
                proc = newProc
                out = DataOutputStream(newProc.outputStream)
                input = BufferedReader(InputStreamReader(newProc.inputStream))
                return true
            } catch (t: Throwable) {
                Log.e(TAG, "[$name] Failed to open su", t)
                proc = null
                out = null
                input = null
                return false
            }
        }

        fun run(commands: List<String>): String {
            if (commands.isEmpty()) return ""
            synchronized(lock) {
                for (attempt in 0..1) {
                    if (!ensureOpenLocked()) return ""
                    try {
                        val os = out!!
                        val br = input!!
                        val marker = "__CP_${name}_${System.nanoTime()}__"
                        for (cmd in commands) {
                            os.writeBytes(cmd + "\n")
                        }
                        os.writeBytes("echo $marker\n")
                        os.flush()

                        val sb = StringBuilder()
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            if (line == marker) break
                            sb.append(line).append('\n')
                        }
                        return sb.toString().trim()
                    } catch (t: Throwable) {
                        Log.w(TAG, "[$name] su error (attempt $attempt)", t)
                        try { proc?.destroy() } catch (_: Throwable) {}
                        proc = null
                        out = null
                        input = null
                    }
                }
                return ""
            }
        }
    }

    private val fastShell = RootShell("fast")
    private val bgShell = RootShell("bg")

    @Volatile private var lastWakeMs = 0L
    @Volatile private var lastSleepMs = 0L

    fun runRoot(commands: List<String>): String = bgShell.run(commands)

    fun readCpuGovernor(): String {
        return try {
            val f = File("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor")
            if (f.exists()) FileReader(f).use { BufferedReader(it).readLine()?.trim() ?: "?" } else "?"
        } catch (_: Throwable) {
            "?"
        }
    }

    private fun setGlobalIntFast(ctx: Context, key: String, value: Int) {
        try {
            if (Settings.Global.putInt(ctx.contentResolver, key, value)) return
        } catch (_: Throwable) {}
        bgExecutor.execute {
            bgShell.run(listOf("settings put global $key $value"))
        }
    }

    fun applyStayOnWhilePluggedIn(ctx: Context) {
        val value = if (PowerPrefs.isKeepScreenOnUsb(ctx)) 3 else 0
        setGlobalIntFast(ctx.applicationContext, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, value)
    }

    private fun setRadiosEnabled(ctx: Context, enable: Boolean) {
        try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.isWifiEnabled = enable
        } catch (_: Throwable) {}
        try {
            val bt = BluetoothAdapter.getDefaultAdapter()
            if (enable) bt?.enable() else bt?.disable()
        } catch (_: Throwable) {}
    }

    private fun dispatchMediaKey(am: AudioManager, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun pauseMusicIfPlaying(ctx: Context) {
        if (!PowerPrefs.isAutoPauseMusic(ctx)) return
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val active = am.isMusicActive
            PowerPrefs.setMusicWasPlaying(ctx, active)
            if (active) {
                Log.i(TAG, "Pausing active media playback before sleep")
                dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to pause music", t)
        }
    }

    private fun resumeMusicIfPaused(ctx: Context) {
        if (!PowerPrefs.isAutoPauseMusic(ctx) || !PowerPrefs.isMusicWasPlaying(ctx)) return
        PowerPrefs.setMusicWasPlaying(ctx, false)
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            Log.i(TAG, "Resuming media playback after wake")
            dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to resume music", t)
        }
    }

    fun wakeUp(ctx: Context, reason: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastWakeMs < 1500L) return
        lastWakeMs = now
        val appCtx = ctx.applicationContext
        fastExecutor.execute {
            Log.i(TAG, "wakeUp triggered: $reason")
            PowerPrefs.setSleeping(appCtx, false)
            appCtx.sendBroadcast(Intent(ACTION_CANCEL_SLEEP_MEDIA))

            // 1. Instant wake lock if screen is off
            try {
                val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isInteractive) {
                    @Suppress("DEPRECATION")
                    val wl = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "carpower:wake"
                    )
                    wl.acquire(3000L)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "WakeLock failed", t)
            }

            // 2. Instant CPU boost + Doze unforce/disable (<50ms via dedicated fastShell)
            val gov = if (PowerPrefs.isCpuBoost(appCtx)) "performance" else "interactive"
            fastShell.run(
                listOf(
                    "for f in /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor; do echo $gov > \"\$f\" 2>/dev/null; done",
                    "dumpsys deviceidle unforce",
                    "dumpsys deviceidle disable"
                )
            )

            // 3. Instant Java-level settings & radio restore (<10ms)
            setGlobalIntFast(appCtx, "low_power", 0)
            applyStayOnWhilePluggedIn(appCtx)
            if (PowerPrefs.isToggleRadios(appCtx)) {
                setRadiosEnabled(appCtx, true)
            }

            appCtx.sendBroadcast(Intent(ACTION_STATE_CHANGED))

            // 4. Non-blocking background unfreeze of 3rd-party apps
            bgExecutor.execute {
                bgShell.run(
                    listOf(
                        "for p in \$(pm list packages -3 | cut -d: -f2); do " +
                            "cmd appops set \"\$p\" RUN_IN_BACKGROUND allow >/dev/null 2>&1; " +
                            "am set-inactive \"\$p\" false >/dev/null 2>&1; " +
                            "done"
                    )
                )
                try { Thread.sleep(350L) } catch (_: Throwable) {}
                resumeMusicIfPaused(appCtx)
            }
        }
    }

    fun goToSleep(ctx: Context, reason: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastSleepMs < 1500L) return
        lastSleepMs = now
        val appCtx = ctx.applicationContext
        pauseMusicIfPlaying(appCtx)
        val mode = PowerPrefs.getSleepMediaMode(appCtx)
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (mode != PowerPrefs.SLEEP_MEDIA_NONE && pm.isInteractive) {
            Log.i(TAG, "Starting SleepMediaActivity (mode=$mode) before sleep: $reason")
            // Drop CPU from performance to interactive immediately to avoid voltage sag on USB unplug
            fastExecutor.execute {
                fastShell.run(listOf("for f in /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor; do echo interactive > \"\$f\" 2>/dev/null; done"))
            }
            val intent = Intent(appCtx, SleepMediaActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(SleepMediaActivity.EXTRA_PREVIEW, false)
                putExtra(SleepMediaActivity.EXTRA_REASON, reason)
            }
            appCtx.startActivity(intent)
        } else {
            performDeepSleepNow(appCtx, reason)
        }
    }

    fun performDeepSleepNow(ctx: Context, reason: String) {
        val appCtx = ctx.applicationContext
        fastExecutor.execute {
            Log.i(TAG, "performDeepSleepNow triggered: $reason")
            PowerPrefs.setSleeping(appCtx, true)

            // 1. Fast Java-level radio & battery saver
            setGlobalIntFast(appCtx, "low_power", 1)
            if (PowerPrefs.isToggleRadios(appCtx)) {
                setRadiosEnabled(appCtx, false)
            }

            // 2. Immediately drop CPU to powersave & turn screen off FIRST
            val fastCmds = ArrayList<String>()
            fastCmds.add("for f in /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor; do echo powersave > \"\$f\" 2>/dev/null; done")
            try {
                val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
                if (pm.isInteractive) {
                    fastCmds.add("input keyevent 26")
                }
            } catch (_: Throwable) {}
            if (PowerPrefs.isFreezeAndDoze(appCtx)) {
                fastCmds.add("dumpsys deviceidle whitelist +${appCtx.packageName}")
                fastCmds.add("dumpsys deviceidle enable")
                fastCmds.add("dumpsys deviceidle force-idle")
            }
            fastShell.run(fastCmds)
            appCtx.sendBroadcast(Intent(ACTION_STATE_CHANGED))

            // 3. Freeze non-whitelisted 3rd-party apps in background after screen is off
            if (PowerPrefs.isFreezeAndDoze(appCtx)) {
                val keepAlive = PowerPrefs.getKeepAlivePackages(appCtx) + protectedPackages
                val userPkgs = getUserInstalledPackages(appCtx)
                bgExecutor.execute {
                    val cmds = ArrayList<String>()
                    for (pkg in userPkgs) {
                        if (pkg in keepAlive) continue
                        cmds.add("am set-inactive $pkg true >/dev/null 2>&1")
                        cmds.add("cmd appops set $pkg RUN_IN_BACKGROUND ignore >/dev/null 2>&1")
                        cmds.add("am force-stop $pkg >/dev/null 2>&1")
                    }
                    bgShell.run(cmds)
                }
            }
        }
    }

    fun shutdownNow() {
        fastExecutor.execute {
            Log.w(TAG, "Low battery during sleep -> shutting down")
            fastShell.run(listOf("svc power shutdown", "reboot -p"))
        }
    }

    fun getUserInstalledPackages(ctx: Context): List<String> {
        val pm = ctx.packageManager
        return pm.getInstalledApplications(0)
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName !in protectedPackages }
            .map { it.packageName }
    }

    fun getRunningPackages(ctx: Context): Set<String> {
        val out = HashSet<String>()
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            @Suppress("DEPRECATION")
            val procs = am.runningAppProcesses ?: emptyList()
            for (p in procs) {
                p.pkgList?.forEach { out.add(it) }
            }
        } catch (_: Throwable) {}
        try {
            val res = bgShell.run(listOf("ps | awk '{print \$9}' | grep '\\.'"))
            res.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.contains(":") }.forEach { out.add(it) }
        } catch (_: Throwable) {}
        return out
    }
}
