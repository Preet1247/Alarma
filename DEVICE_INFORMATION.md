# Device information

**Not yet collected from your devices.** No phone was reachable from the build environment (no
adb / Remote Control connection). Run `scripts\collect-baseline.ps1` with the phone connected
by USB and copy the values from the generated `baseline-*.txt` into the right-hand column.

| Item | Expected / assumed | Your device (fill in) | How collected |
|---|---|---|---|
| Phone model | Samsung Galaxy S24 Ultra (SM-S928B, device `e3q`) | | `getprop ro.product.model`, `ro.product.device` |
| Android version | 15 or 16 | | `getprop ro.build.version.release` / `.sdk` |
| One UI version | 7 or 8 | | `getprop ro.build.version.oneui` (e.g. 80000 = 8.0) |
| Build | | | `getprop ro.build.display.id` |
| Samsung Clock version | 12.x or newer | | `dumpsys package com.sec.android.app.clockpackage` |
| `READ_ALARM` protection level | probably `signature|privileged` on current One UI (normal in Clock 12.1.15.12) | | `dumpsys package permissions com.sec.android.app.clockpackage.permission.READ_ALARM` |
| Provider readable by adb shell | unknown | | `content query --uri content://com.samsung.sec.android.clockpackage/alarm` |
| Companion granted `READ_ALARM` | unknown | | `dumpsys package app.alarma.sync` |
| Detection mode in use | next alarm only, unless the line above is granted | | Alarma Sync status screen |
| Gadgetbridge (Alarma) version | 2026.11.1-alarma | | `dumpsys package nodomain.freeyourgadget.gadgetbridge.alarma` |
| Official Gadgetbridge installed | | | same, base package |
| Band model / firmware | Xiaomi Smart Band 11 Global (M2616B1?), firmware 4.100.x | | Gadgetbridge device card → device info |
| Band Bluetooth name | "Xiaomi Smart Band 11 XXXX" or "Xiaomi Smart Band11 XXXX" | | baseline: bonded devices |
| Band MAC | | (keep private) | Gadgetbridge device info |
| Band alarm slots (`maxAlarms`) | 10 on Band 10 | | Alarma Sync status "Band alarm slots" |
| Alarm protocol variant that works | `band10` (default) or `legacy` | | test P1 |
| Pairing status in Gadgetbridge | connected, auth key set | | Gadgetbridge main screen |
| Battery optimisation | both apps *Unrestricted* | | baseline: standby buckets / allow-list |
| Mi Fitness installed | should not be connected to the band | | Apps list |
