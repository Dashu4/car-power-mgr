package com.dashu.carpowermgr

import android.content.Context
import android.content.SharedPreferences

object PowerPrefs {
    private const val PREF_NAME = "carpower_prefs"

    const val SLEEP_MEDIA_NONE = 0
    const val SLEEP_MEDIA_ANIMATION = 1
    const val SLEEP_MEDIA_VIDEO = 2
    const val SLEEP_MEDIA_AUDIO = 3

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isAutoPowerSleep(ctx: Context): Boolean = prefs(ctx).getBoolean("auto_power_sleep", true)
    fun setAutoPowerSleep(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("auto_power_sleep", v).apply()

    fun isKeepScreenOnUsb(ctx: Context): Boolean = prefs(ctx).getBoolean("keep_screen_on_usb", true)
    fun setKeepScreenOnUsb(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("keep_screen_on_usb", v).apply()

    fun isWakeOnButton(ctx: Context): Boolean = prefs(ctx).getBoolean("wake_on_button", true)
    fun setWakeOnButton(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("wake_on_button", v).apply()

    fun isCpuBoost(ctx: Context): Boolean = prefs(ctx).getBoolean("cpu_boost", true)
    fun setCpuBoost(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("cpu_boost", v).apply()

    fun isToggleRadios(ctx: Context): Boolean = prefs(ctx).getBoolean("toggle_radios", true)
    fun setToggleRadios(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("toggle_radios", v).apply()

    fun isFreezeAndDoze(ctx: Context): Boolean = prefs(ctx).getBoolean("freeze_and_doze", true)
    fun setFreezeAndDoze(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("freeze_and_doze", v).apply()

    fun isAutoPauseMusic(ctx: Context): Boolean = prefs(ctx).getBoolean("auto_pause_music", true)
    fun setAutoPauseMusic(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("auto_pause_music", v).apply()

    fun isMusicWasPlaying(ctx: Context): Boolean = prefs(ctx).getBoolean("music_was_playing", false)
    fun setMusicWasPlaying(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("music_was_playing", v).apply()

    fun isLowBattShutdown(ctx: Context): Boolean = prefs(ctx).getBoolean("low_batt_shutdown", true)
    fun setLowBattShutdown(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("low_batt_shutdown", v).apply()

    fun getLowBattThreshold(ctx: Context): Int = prefs(ctx).getInt("low_batt_threshold", 15)
    fun setLowBattThreshold(ctx: Context, v: Int) = prefs(ctx).edit().putInt("low_batt_threshold", v).apply()

    fun isSleeping(ctx: Context): Boolean = prefs(ctx).getBoolean("is_sleeping", false)
    fun setSleeping(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("is_sleeping", v).apply()

    fun getSleepMediaMode(ctx: Context): Int = prefs(ctx).getInt("sleep_media_mode", SLEEP_MEDIA_ANIMATION)
    fun setSleepMediaMode(ctx: Context, mode: Int) = prefs(ctx).edit().putInt("sleep_media_mode", mode).apply()

    fun getSleepMediaUri(ctx: Context): String? = prefs(ctx).getString("sleep_media_uri", null)
    fun setSleepMediaUri(ctx: Context, uri: String?) = prefs(ctx).edit().putString("sleep_media_uri", uri).apply()

    fun getSleepMediaName(ctx: Context): String = prefs(ctx).getString("sleep_media_name", "No file selected") ?: "No file selected"
    fun setSleepMediaName(ctx: Context, name: String) = prefs(ctx).edit().putString("sleep_media_name", name).apply()

    fun getSleepAnimDurationSec(ctx: Context): Int = prefs(ctx).getInt("sleep_anim_duration_sec", 5)
    fun setSleepAnimDurationSec(ctx: Context, sec: Int) = prefs(ctx).edit().putInt("sleep_anim_duration_sec", sec).apply()

    fun getKeepAlivePackages(ctx: Context): Set<String> =
        prefs(ctx).getStringSet("keep_alive_pkgs", emptySet()) ?: emptySet()

    fun setKeepAlive(ctx: Context, pkg: String, keepAlive: Boolean) {
        val current = HashSet(getKeepAlivePackages(ctx))
        if (keepAlive) current.add(pkg) else current.remove(pkg)
        prefs(ctx).edit().putStringSet("keep_alive_pkgs", current).apply()
    }
}
