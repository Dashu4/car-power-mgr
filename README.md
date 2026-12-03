# CarPower (`com.dashu.carpowermgr`)

A modern, root-enabled **Android 7.0+ (API 24+)** power event manager designed for car-headunit tablets (tested on Alcatel OT-8063 / LineageOS 14.1 with Magisk root).

## Features
- **Auto Sleep / Wake on USB Power:** Automatically enters deep sleep when car ignition / USB power disconnects and wakes rapidly when power returns.
- **Wake on Power Button:** Restores CPU boost, radios, and background state when the screen turns on.
- **Instant CPU Boost (`performance` / `powersave`):** Persistent root shell switches CPU governors immediately without spawning per-command `su` processes.
- **Force Doze & App Freezer:** Enables deep Doze (`force-idle`), Battery Saver, and stops non-whitelisted 3rd-party apps during sleep.
- **Apps (Keep Alive) Tab:** Inspect running/installed user apps and toggle **Keep** so selected apps (e.g. VLC, navigation) stay exempt from sleep freezing.
- **Low-Battery Auto Shutdown:** Configurable battery threshold (5%–50%, default **15%**) to safely power off the tablet if battery drops too low while sleeping.
- **Sleep Media / Animation:** Play a built-in full-screen car-sleep countdown animation, custom video, or custom audio when sleep triggers (display turns off at `duration - 2s` or when media finishes).
- **Keep Display On (USB Power):** Prevents screen dimming/sleep while USB/car power is connected.
- **Auto Pause / Resume Music:** Pauses active media playback (e.g. VLC) before sleep and resumes from the same spot on wake.
- **Silent Background Service:** Runs quietly with `PRIORITY_MIN` notification and `excludeFromRecents` sleep overlay.

## Requirements
- Android 7.0+ (API 24+)
- Root access (Magisk `su`)

## Building
```bash
./gradlew assembleDebug
```
Prebuilt APK is available on the [Releases](https://github.com/Dashu4/car-power-mgr/releases) page.

## Credits
- **Original Inspiration & Concept:** `crue` (`es <es@interlogic.com.ua>`) — [powereventmgr](https://bitbucket.org/crue/powereventmgr/src/master/)
- **CarPower (Android 7+ Kotlin rewrite & car-tablet features):** [Dashu4](https://github.com/Dashu4)
